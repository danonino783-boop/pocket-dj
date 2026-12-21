package io.pocketdj.app.spotify

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spotify.protocol.client.CallResult
import com.spotify.protocol.types.Image
import com.spotify.protocol.types.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import io.pocketdj.app.BuildConfig
import io.pocketdj.app.spotify.web.SpotifyWebApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val TAG = "SpotifyServiceImpl"

@Singleton
class SpotifyServiceImpl @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val webApiClient: SpotifyWebApiClient,
) : SpotifyService {

    // 複数スレッドから参照されるため Volatile で可視性を保証する
    @Volatile private var appRemote: SpotifyAppRemote? = null
    @Volatile private var lastKnownIsPlaying: Boolean = false
    override val isPlaying: Boolean get() = lastKnownIsPlaying

    // extraBufferCapacity でコールバックスレッドからの tryEmit がコレクター遅延時にも成功するようにする
    private val _trackFlow = MutableSharedFlow<TrackInfo>(replay = 1, extraBufferCapacity = 16)
    override val trackFlow: Flow<TrackInfo> = _trackFlow.asSharedFlow()

    private val _connectionLostFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override val connectionLostFlow: SharedFlow<Unit> = _connectionLostFlow.asSharedFlow()

    private val _playerStateFlow = MutableSharedFlow<SpotifyPlayerState>(replay = 1, extraBufferCapacity = 64)
    override val playerStateFlow: Flow<SpotifyPlayerState> = _playerStateFlow.asSharedFlow()

    private val _albumArtFlow = MutableSharedFlow<Bitmap>(replay = 1, extraBufferCapacity = 8)
    override val albumArtFlow: Flow<Bitmap> = _albumArtFlow.asSharedFlow()

    private var lastKnownTrack: TrackInfo? = null
    private var lastTrackUri: String? = null

    override suspend fun connect() {
        if (appRemote?.isConnected == true) {
            Log.d(TAG, "既に接続済み: connect() スキップ")
            return
        }
        connectInternal()
    }

    private suspend fun connectInternal() = withTimeout(30_000) {
        suspendCancellableCoroutine { cont ->
            val clientId = BuildConfig.SPOTIFY_CLIENT_ID.trim()
            Log.d(TAG, "SpotifyAppRemote.connect() 呼び出し (clientId=${clientId.take(8)}...)")
            val params = ConnectionParams.Builder(clientId)
                .setRedirectUri(REDIRECT_URI)
                .showAuthView(false)
                .build()

            SpotifyAppRemote.connect(context, params, object : Connector.ConnectionListener {
                override fun onConnected(remote: SpotifyAppRemote) {
                    Log.i(TAG, "onConnected: Spotify App Remote 接続成功")
                    Handler(Looper.getMainLooper()).post {
                        Toast.makeText(context, "AppRemote conectado OK", Toast.LENGTH_LONG).show()
                    }
                    appRemote = remote
                    subscribeToPlayerState(remote)
                    if (cont.isActive) cont.resume(Unit)
                }

                override fun onFailure(error: Throwable) {
                    Log.e(TAG, "onFailure: ${error.javaClass.simpleName} - ${error.message}")
                    Handler(Looper.getMainLooper()).post {
                        Toast.makeText(
                            context,
                            "AppRemote error: ${error.javaClass.simpleName}: ${error.message}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    if (cont.isActive) {
                        cont.resumeWithException(error)
                    } else {
                        // 接続確立後に切断された場合（SpotifyConnectionTerminatedException 等）
                        appRemote = null
                        _connectionLostFlow.tryEmit(Unit)
                    }
                }
            })

            cont.invokeOnCancellation {
                SpotifyAppRemote.disconnect(appRemote)
                appRemote = null
            }
        }
    }

    private fun subscribeToPlayerState(remote: SpotifyAppRemote) {
        val subscription = remote.playerApi.subscribeToPlayerState()
        subscription.setErrorCallback { error ->
            Log.e(TAG, "playerState購読エラー: Spotify App Remote 切断を検知", error)
            appRemote = null
            _connectionLostFlow.tryEmit(Unit)
        }
        subscription.setEventCallback { state ->
            val track = state.track

            // trackFlow emit より先に更新し、PlaybackController が isPlaying を正確に参照できるようにする
            lastKnownIsPlaying = !state.isPaused
            _playerStateFlow.tryEmit(
                SpotifyPlayerState(
                    isPlaying = !state.isPaused,
                    positionMs = state.playbackPosition,
                    durationMs = track?.duration ?: 0L,
                    isShuffling = state.playbackOptions.isShuffling,
                    repeatMode = state.playbackOptions.repeatMode,
                    playlistName = "",
                )
            )

            if (track != null && track.uri != lastTrackUri) {
                lastTrackUri = track.uri
                val info = track.toTrackInfo()
                lastKnownTrack = info
                _trackFlow.tryEmit(info)

                remote.imagesApi.getImage(track.imageUri, Image.Dimension.LARGE)
                    .setResultCallback { bitmap -> _albumArtFlow.tryEmit(bitmap) }
                    .setErrorCallback { Log.w(TAG, "albumArt fetch failed: ${it.message}") }
            }
        }
    }

    override suspend fun disconnect() {
        SpotifyAppRemote.disconnect(appRemote)
        appRemote = null
        lastKnownTrack = null
        // lastTrackUri はリセットしない: 再接続時に同一トラックが重複 emit されるのを防ぐ。
        // 再接続後に subscribeToPlayerState が現在曲を受け取っても、同じ URI であれば trackFlow に
        // 流れないため、PlaybackController が不要な onTrackEnded を実行しない。
    }

    // Spotify App Remote の playerApi 呼び出しは Binder IPC を含むため
    // Dispatchers.IO で実行してメインスレッドをブロックしない
    override suspend fun pause() {
        withContext(Dispatchers.IO) { appRemote?.playerApi?.pause()?.await() }
    }

    override suspend fun resume() {
        withContext(Dispatchers.IO) { appRemote?.playerApi?.resume()?.await() }
        // コールバックが Doze Mode で遅延した場合に次曲の isPlaying チェックがスキップされないよう楽観的に更新
        lastKnownIsPlaying = true
    }

    override suspend fun skipNext() {
        withContext(Dispatchers.IO) { appRemote?.playerApi?.skipNext()?.await() }
    }

    override suspend fun skipPrevious() {
        withContext(Dispatchers.IO) { appRemote?.playerApi?.skipPrevious()?.await() }
    }

    override suspend fun setShuffle(enabled: Boolean) {
        withContext(Dispatchers.IO) { appRemote?.playerApi?.setShuffle(enabled)?.await() }
    }

    override suspend fun setRepeat(mode: Int) {
        withContext(Dispatchers.IO) { appRemote?.playerApi?.setRepeat(mode)?.await() }
    }

    override suspend fun seekTo(positionMs: Long) {
        withContext(Dispatchers.IO) { appRemote?.playerApi?.seekTo(positionMs)?.await() }
    }

    override suspend fun playUri(uri: String) {
        withContext(Dispatchers.IO) { appRemote?.playerApi?.play(uri)?.await() }
    }

    override suspend fun getCurrentTrack(): TrackInfo? = lastKnownTrack

    override suspend fun getNextTrack(): TrackInfo? = webApiClient.getQueue().firstOrNull()

    override suspend fun getQueue(): List<TrackInfo> = webApiClient.getQueue()

    override suspend fun getQueueData(): QueueData = webApiClient.getQueueData()

    override suspend fun getCurrentPlaylistName(): String? = webApiClient.getCurrentPlaylistName()

    override suspend fun isActiveDevice(): Boolean = webApiClient.isActiveDevice()

    private suspend fun <T> CallResult<T>.await(): T = suspendCancellableCoroutine { cont ->
        setResultCallback { if (cont.isActive) cont.resume(it) }
        setErrorCallback { if (cont.isActive) cont.resumeWithException(it) }
    }

    private fun Track.toTrackInfo() = TrackInfo(
        title = name,
        artist = artist.name,
        album = album.name,
        uri = uri,
    )

    companion object {
        private const val REDIRECT_URI = "pocketdj://callback"
    }
}