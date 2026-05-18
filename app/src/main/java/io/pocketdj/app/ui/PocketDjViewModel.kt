package io.pocketdj.app.ui

import androidx.compose.ui.graphics.Color
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.pocketdj.app.playback.PlaybackController
import io.pocketdj.app.spotify.SpotifyService
import io.pocketdj.app.spotify.TrackInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PocketDjViewModel @Inject constructor(
    private val spotifyService: SpotifyService,
    private val playbackController: PlaybackController,
) : ViewModel() {

    private val _state = MutableStateFlow<ScreenState>(buildSampleConnectedState())
    val state: StateFlow<ScreenState> = _state.asStateFlow()

    init {
        initState()
    }

    private fun initState() {
        // App Remote SDK は独自に認証を管理するため常に購読開始する
        // Web API トークン (TokenStore) は getNextTrack() 専用で、無効でも再生制御は動作する
        observeTracks()
    }

    private fun observeTracks() {
        viewModelScope.launch {
            // 曲変化 → Generating 状態
            launch {
                try {
                    spotifyService.trackFlow.collect { track ->
                        val prev = currentTrack()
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

            // DJ紹介生成完了 → Connected 状態へ遷移
            launch {
                playbackController.talkFlow.collect { (nextTrack, talkText) ->
                    val s = _state.value as? ScreenState.Generating ?: return@collect
                    // Web API 認証済みの場合はキュー全体を取得してリアルな次曲リストを構築する
                    val queueTail = if (nextTrack != null) {
                        try { spotifyService.getQueue().drop(1).take(3) } catch (_: Exception) { emptyList() }
                    } else emptyList()
                    val nextList = buildList {
                        if (nextTrack != null) add(nextTrack.toUiModel().copy(hasDjBadge = true))
                        addAll(queueTail.map { it.toUiModel() })
                    }
                    _state.value = ScreenState.Connected(
                        current = s.current,
                        previous = s.previous,
                        next = nextList,
                        playlistName = s.playlistName,
                        djIntro = DjIntroState(shortText = talkText, longText = talkText),
                        lengthPref = LengthPref.Short,
                        playback = s.playback,
                    )
                }
            }

            // リアルタイム再生状態（位置・シャッフル・リピート）
            launch {
                spotifyService.playerStateFlow.collect { ps ->
                    _state.update { s ->
                        val newPlayback = PlaybackState(
                            isPlaying = ps.isPlaying,
                            positionMs = ps.positionMs,
                            durationMs = ps.durationMs,
                            shuffle = ps.isShuffling,
                            repeat = when (ps.repeatMode) {
                                1 -> RepeatMode.Context
                                2 -> RepeatMode.Track
                                else -> RepeatMode.Off
                            },
                        )
                        when (s) {
                            is ScreenState.Connected -> s.copy(playback = newPlayback)
                            is ScreenState.Generating -> s.copy(playback = newPlayback)
                            else -> s
                        }
                    }
                }
            }

            // アルバムアート
            launch {
                spotifyService.albumArtFlow.collect { bitmap ->
                    _state.update { s ->
                        when (s) {
                            is ScreenState.Connected ->
                                s.copy(current = s.current.copy(albumArt = bitmap))
                            is ScreenState.Generating ->
                                s.copy(current = s.current.copy(albumArt = bitmap))
                            else -> s
                        }
                    }
                }
            }
        }
    }

    private fun currentTrack(): TrackUiModel? =
        (_state.value as? ScreenState.Connected)?.current
            ?: (_state.value as? ScreenState.Generating)?.current

    // ── User actions ──────────────────────────────────────────────

    fun setLengthPref(pref: LengthPref) {
        _state.update { if (it is ScreenState.Connected) it.copy(lengthPref = pref) else it }
    }

    fun toggleLike() {
        _state.update { if (it is ScreenState.Connected) it.copy(liked = !it.liked) else it }
    }

    fun onPlayPause() {
        viewModelScope.launch {
            val playback = when (val s = _state.value) {
                is ScreenState.Connected -> s.playback
                is ScreenState.Generating -> s.playback
                else -> return@launch
            }
            try {
                if (playback.isPlaying) spotifyService.pause() else spotifyService.resume()
            } catch (e: Exception) {
                android.util.Log.w("PocketDjViewModel", "onPlayPause failed", e)
            }
        }
    }

    fun onSkipNext() {
        viewModelScope.launch {
            try { spotifyService.skipNext() }
            catch (e: Exception) { android.util.Log.w("PocketDjViewModel", "skipNext failed", e) }
        }
    }

    fun onSkipPrevious() {
        viewModelScope.launch {
            try { spotifyService.skipPrevious() }
            catch (e: Exception) { android.util.Log.w("PocketDjViewModel", "skipPrevious failed", e) }
        }
    }

    fun onToggleShuffle() {
        viewModelScope.launch {
            val shuffle = when (val s = _state.value) {
                is ScreenState.Connected -> s.playback.shuffle
                is ScreenState.Generating -> s.playback.shuffle
                else -> return@launch
            }
            try { spotifyService.setShuffle(!shuffle) }
            catch (e: Exception) { android.util.Log.w("PocketDjViewModel", "setShuffle failed", e) }
        }
    }

    fun onCycleRepeat() {
        viewModelScope.launch {
            val repeat = when (val s = _state.value) {
                is ScreenState.Connected -> s.playback.repeat
                is ScreenState.Generating -> s.playback.repeat
                else -> return@launch
            }
            val next = when (repeat) {
                RepeatMode.Off -> 1
                RepeatMode.Context -> 2
                RepeatMode.Track -> 0
            }
            try { spotifyService.setRepeat(next) }
            catch (e: Exception) { android.util.Log.w("PocketDjViewModel", "setRepeat failed", e) }
        }
    }

    fun onSeekTo(positionMs: Long) {
        viewModelScope.launch {
            try { spotifyService.seekTo(positionMs) }
            catch (e: Exception) { android.util.Log.w("PocketDjViewModel", "seekTo failed", e) }
        }
    }

    fun onConnectSpotify() {
        // SpotifyAuthActivity launch は MainActivity の observer が担当
    }

    // ── Sample data ──────────────────────────────────────────────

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
