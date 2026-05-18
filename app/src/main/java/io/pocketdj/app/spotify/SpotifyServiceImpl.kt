package io.pocketdj.app.spotify

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spotify.protocol.client.CallResult
import com.spotify.protocol.types.Image
import com.spotify.protocol.types.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import io.pocketdj.app.BuildConfig
import io.pocketdj.app.spotify.web.SpotifyWebApiClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val TAG = "SpotifyServiceImpl"

@Singleton
class SpotifyServiceImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val webApiClient: SpotifyWebApiClient,
) : SpotifyService {

    private var appRemote: SpotifyAppRemote? = null

    private val _trackFlow = MutableSharedFlow<TrackInfo>(replay = 1)
    override val trackFlow: Flow<TrackInfo> = _trackFlow.asSharedFlow()

    private val _playerStateFlow = MutableSharedFlow<SpotifyPlayerState>(replay = 1)
    override val playerStateFlow: Flow<SpotifyPlayerState> = _playerStateFlow.asSharedFlow()

    private val _albumArtFlow = MutableSharedFlow<Bitmap>(replay = 1)
    override val albumArtFlow: Flow<Bitmap> = _albumArtFlow.asSharedFlow()

    private var lastKnownTrack: TrackInfo? = null
    private var lastTrackUri: String? = null

    override suspend fun connect() = withTimeout(30_000) {
        suspendCancellableCoroutine { cont ->
            Log.d(TAG, "SpotifyAppRemote.connect() 呼び出し (clientId=${BuildConfig.SPOTIFY_CLIENT_ID.take(8)}...)")
            val params = ConnectionParams.Builder(BuildConfig.SPOTIFY_CLIENT_ID)
                .setRedirectUri(REDIRECT_URI)
                .showAuthView(true)
                .build()

            SpotifyAppRemote.connect(context, params, object : Connector.ConnectionListener {
                override fun onConnected(remote: SpotifyAppRemote) {
                    Log.i(TAG, "onConnected: Spotify App Remote 接続成功")
                    appRemote = remote
                    subscribeToPlayerState(remote)
                    if (cont.isActive) cont.resume(Unit)
                }

                override fun onFailure(error: Throwable) {
                    Log.e(TAG, "onFailure: ${error.javaClass.simpleName} - ${error.message}")
                    if (cont.isActive) cont.resumeWithException(error)
                }
            })

            cont.invokeOnCancellation {
                SpotifyAppRemote.disconnect(appRemote)
                appRemote = null
            }
        }
    }

    private fun subscribeToPlayerState(remote: SpotifyAppRemote) {
        remote.playerApi.subscribeToPlayerState().setEventCallback { state ->
            val track = state.track

            _playerStateFlow.tryEmit(
                SpotifyPlayerState(
                    isPlaying = !state.isPaused,
                    positionMs = state.playbackPosition,
                    durationMs = track?.duration ?: 0L,
                    isShuffling = state.playbackOptions.isShuffling,
                    repeatMode = state.playbackOptions.repeatMode,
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
        lastTrackUri = null
    }

    override suspend fun pause() {
        appRemote?.playerApi?.pause()?.await()
    }

    override suspend fun resume() {
        appRemote?.playerApi?.resume()?.await()
    }

    override suspend fun skipNext() {
        appRemote?.playerApi?.skipNext()?.await()
    }

    override suspend fun skipPrevious() {
        appRemote?.playerApi?.skipPrevious()?.await()
    }

    override suspend fun setShuffle(enabled: Boolean) {
        appRemote?.playerApi?.setShuffle(enabled)?.await()
    }

    override suspend fun setRepeat(mode: Int) {
        appRemote?.playerApi?.setRepeat(mode)?.await()
    }

    override suspend fun seekTo(positionMs: Long) {
        appRemote?.playerApi?.seekTo(positionMs)?.await()
    }

    override suspend fun getCurrentTrack(): TrackInfo? = lastKnownTrack

    override suspend fun getNextTrack(): TrackInfo? = webApiClient.getNextTrack()

    private suspend fun <T> CallResult<T>.await(): T = suspendCancellableCoroutine { cont ->
        setResultCallback { if (cont.isActive) cont.resume(it) }
        setErrorCallback { if (cont.isActive) cont.resumeWithException(it) }
    }

    private fun Track.toTrackInfo() = TrackInfo(
        title = name,
        artist = artist.name,
        album = album.name,
    )

    companion object {
        private const val REDIRECT_URI = "pocketdj://callback"
    }
}
