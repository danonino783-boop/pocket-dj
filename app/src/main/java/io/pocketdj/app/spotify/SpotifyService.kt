package io.pocketdj.app.spotify

import android.graphics.Bitmap
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.emptyFlow

data class TrackInfo(
    val title: String,
    val artist: String,
    val album: String,
    val genre: String = "",
    val popularity: Int = 0,
    val uri: String = "",  // spotify:track:XXXXX — キャッシュキーとして使用
    val albumImageUrl: String? = null,
    val releaseYear: Int? = null,
    val albumType: String? = null,  // "album" / "single" / "compilation"
    val releaseDate: String? = null, // Spotify release_date 生文字列 (例: "2024-03-15")
)

data class QueueData(
    val currentlyPlayingTitle: String?,
    val currentlyPlayingArtist: String?,
    val queue: List<TrackInfo>,
    val currentlyPlayingUri: String? = null,
)

data class SpotifyPlayerState(
    val isPlaying: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val isShuffling: Boolean,
    val repeatMode: Int,  // 0=Off 1=Context 2=Track
    val playlistName: String = "",
)

interface SpotifyService {
    val trackFlow: Flow<TrackInfo>
    val playerStateFlow: Flow<SpotifyPlayerState>
    val albumArtFlow: Flow<Bitmap>
    /** Spotify App Remote の切断を通知するフロー。PlaybackController の再接続トリガーに使用 */
    val connectionLostFlow: SharedFlow<Unit>
    /** 最後に受信した playerState での再生中フラグ。subscribeToPlayerState コールバックで同期更新される */
    val isPlaying: Boolean
    suspend fun connect()
    suspend fun disconnect()
    suspend fun pause()
    suspend fun resume()
    suspend fun skipNext()
    suspend fun skipPrevious()
    suspend fun setShuffle(enabled: Boolean)
    suspend fun setRepeat(mode: Int)
    suspend fun seekTo(positionMs: Long)
    suspend fun playUri(uri: String)
    suspend fun getCurrentTrack(): TrackInfo?
    suspend fun getNextTrack(): TrackInfo?
    suspend fun getQueue(): List<TrackInfo>
    suspend fun getQueueData(): QueueData
    suspend fun getCurrentPlaylistName(): String?
    /** このデバイスで Spotify が再生中なら true。API 失敗時は true（フェイルオープン）。 */
    suspend fun isActiveDevice(): Boolean
}

class SpotifyServiceStub : SpotifyService {
    override val trackFlow: Flow<TrackInfo> = emptyFlow()
    override val playerStateFlow: Flow<SpotifyPlayerState> = emptyFlow()
    override val albumArtFlow: Flow<Bitmap> = emptyFlow()
    override val connectionLostFlow: SharedFlow<Unit> = kotlinx.coroutines.flow.MutableSharedFlow()
    override val isPlaying: Boolean = true
    override suspend fun connect() = Unit
    override suspend fun disconnect() = Unit
    override suspend fun pause() = Unit
    override suspend fun resume() = Unit
    override suspend fun skipNext() = Unit
    override suspend fun skipPrevious() = Unit
    override suspend fun setShuffle(enabled: Boolean) = Unit
    override suspend fun setRepeat(mode: Int) = Unit
    override suspend fun seekTo(positionMs: Long) = Unit
    override suspend fun playUri(uri: String) = Unit
    override suspend fun getCurrentTrack(): TrackInfo = TrackInfo("Sample Track", "Sample Artist", "Sample Album")
    override suspend fun getNextTrack(): TrackInfo = TrackInfo("Next Track", "Next Artist", "Next Album")
    override suspend fun getQueue(): List<TrackInfo> = emptyList()
    override suspend fun getQueueData(): QueueData = QueueData(null, null, emptyList())
    override suspend fun getCurrentPlaylistName(): String? = null
    override suspend fun isActiveDevice(): Boolean = true
}
