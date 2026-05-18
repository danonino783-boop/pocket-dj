package io.pocketdj.app.ui

import androidx.compose.ui.graphics.Color
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.pocketdj.app.spotify.SpotifyService
import io.pocketdj.app.spotify.TrackInfo
import io.pocketdj.app.spotify.auth.TokenStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PocketDjViewModel @Inject constructor(
    private val spotifyService: SpotifyService,
    private val tokenStore: TokenStore,
) : ViewModel() {

    private val _state = MutableStateFlow<ScreenState>(buildSampleConnectedState())
    val state: StateFlow<ScreenState> = _state.asStateFlow()

    init {
        initState()
    }

    private fun initState() {
        if (tokenStore.isAccessTokenValid()) {
            observeTracks()
        }
        // トークン無効でもサンプルデータで Connected 画面を表示する
        // 実Spotifyと繋がったら trackFlow で上書きされる
    }

    private fun observeTracks() {
        viewModelScope.launch {
            try {
                spotifyService.trackFlow.collect { track ->
                    val prev = (_state.value as? ScreenState.Connected)?.current
                        ?: (_state.value as? ScreenState.Generating)?.current
                    _state.value = ScreenState.Generating(
                        current = track.toUiModel(),
                        previous = listOfNotNull(prev?.copy(hasDjBadge = false)),
                        next = sampleNextTracks(),
                        playlistName = "Now Playing",
                        playback = PlaybackState(isPlaying = true),
                    )
                }
            } catch (_: Exception) {
                _state.value = ScreenState.Disconnected
            }
        }
    }

    fun setLengthPref(pref: LengthPref) {
        _state.update { current ->
            if (current is ScreenState.Connected) current.copy(lengthPref = pref) else current
        }
    }

    fun toggleLike() {
        _state.update { current ->
            if (current is ScreenState.Connected) current.copy(liked = !current.liked) else current
        }
    }

    fun onPlayPause() {
        viewModelScope.launch {
            val current = _state.value as? ScreenState.Connected ?: return@launch
            if (current.playback.isPlaying) spotifyService.pause() else spotifyService.resume()
            _state.update {
                if (it is ScreenState.Connected)
                    it.copy(playback = it.playback.copy(isPlaying = !it.playback.isPlaying))
                else it
            }
        }
    }

    fun onConnectSpotify() {
        // SpotifyAuthActivity launch is handled by MainActivity observer
    }

    // ── Sample data (replaced by real Spotify data in production) ──

    private fun buildSampleConnectedState(): ScreenState.Connected = ScreenState.Connected(
        current = TrackUiModel(
            id = "current",
            title = "プラスチック・ラブ",
            artist = "竹内まりや",
            coverColors = listOf(Color(0xFF16365C), Color(0xFF6EC5FF), Color(0xFFC9E6FF)),
            coverMotif = CoverMotif.Wave,
        ),
        previous = listOf(
            TrackUiModel(
                id = "prev1",
                title = "真夜中のドア〜stay with me",
                artist = "松原みき",
                coverColors = listOf(Color(0xFF4A1A2A), Color(0xFFFF7A8A), Color(0xFFFFD3DC)),
                coverMotif = CoverMotif.Circle,
            )
        ),
        next = sampleNextTracks(),
        playlistName = "Late Night Lofi",
        djIntro = DjIntroState(
            shortText = "次は2014年、tofubeatsの『水星』。神戸のベッドルームから世界に届いたフューチャーファンクの始まりです。",
            longText = "シティポップから時代を一気に進めて、2014年。tofubeatsが神戸のベッドルームから世界に放った『水星』をどうぞ。流れるシンセが街灯の光みたいに尾を引いて、オノマトペダルの艶やかなボーカルが夜の高速道路に滲んでいく。アルバム『lost decade』に収録、フューチャーファンクという言葉が日本で定着するきっかけになった一曲です。",
        ),
        lengthPref = LengthPref.Short,
        playback = PlaybackState(
            isPlaying = true,
            positionMs = 102_000L,
            durationMs = 296_000L,
        ),
    )

    private fun sampleNextTracks() = listOf(
        TrackUiModel(
            id = "next1",
            title = "水星",
            artist = "tofubeats feat. オノマトペダル",
            coverColors = listOf(Color(0xFF0C3027), Color(0xFF3EC693), Color(0xFFD8FFE5)),
            coverMotif = CoverMotif.Circle,
            hasDjBadge = true,
        ),
        TrackUiModel(
            id = "next2",
            title = "Midnight Pretenders",
            artist = "亜蘭知子",
            coverColors = listOf(Color(0xFF2C1A4A), Color(0xFFB388EB), Color(0xFFE7D6FF)),
            coverMotif = CoverMotif.Square,
        ),
        TrackUiModel(
            id = "next3",
            title = "September",
            artist = "大貫妙子",
            coverColors = listOf(Color(0xFF2A3A1A), Color(0xFFC5D76E), Color(0xFFF3FFD9)),
            coverMotif = CoverMotif.Stripe,
        ),
        TrackUiModel(
            id = "next4",
            title = "4:00 AM",
            artist = "TAEKO ONUKI",
            coverColors = listOf(Color(0xFF1A2A3A), Color(0xFF6E9DD7), Color(0xFFD9EAFF)),
            coverMotif = CoverMotif.Dot,
        ),
    )

    private fun TrackInfo.toUiModel() = TrackUiModel(
        id = title,
        title = title,
        artist = artist,
        coverColors = listOf(Color(0xFF16365C), Color(0xFF6EC5FF), Color(0xFFC9E6FF)),
        coverMotif = CoverMotif.Wave,
    )
}
