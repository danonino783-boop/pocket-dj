package io.pocketdj.app.spotify

import kotlinx.coroutines.flow.Flow

data class TrackInfo(
    val title: String,
    val artist: String,
    val album: String,
    val genre: String = "",
    val popularity: Int = 0,
)

interface SpotifyService {
    /** 新しいトラックが再生開始されるたびに TrackInfo を emit する */
    val trackFlow: Flow<TrackInfo>
    suspend fun connect()
    suspend fun disconnect()
    suspend fun pause()
    suspend fun resume()
    suspend fun getCurrentTrack(): TrackInfo?
    suspend fun getNextTrack(): TrackInfo?
}

/** Spotify App Remote SDK 未導入時のスタブ。SDK取得後に差し替える。 */
class SpotifyServiceStub : SpotifyService {
    override val trackFlow: Flow<TrackInfo> = kotlinx.coroutines.flow.emptyFlow()
    override suspend fun connect() = Unit
    override suspend fun disconnect() = Unit
    override suspend fun pause() = Unit
    override suspend fun resume() = Unit
    override suspend fun getCurrentTrack(): TrackInfo = TrackInfo(
        title = "Sample Track",
        artist = "Sample Artist",
        album = "Sample Album",
        genre = "Pop",
        popularity = 80,
    )
    override suspend fun getNextTrack(): TrackInfo = TrackInfo(
        title = "Next Track",
        artist = "Next Artist",
        album = "Next Album",
        genre = "Rock",
        popularity = 70,
    )
}
