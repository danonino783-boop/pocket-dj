package io.pocketdj.app.ui

import androidx.compose.ui.graphics.Color
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.pocketdj.app.playback.PlaybackController
import io.pocketdj.app.spotify.SpotifyService
import io.pocketdj.app.spotify.TrackInfo
import io.pocketdj.app.spotify.auth.TokenStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import io.pocketdj.app.ui.theme.DjBrand
import io.pocketdj.app.ui.theme.DjBrand2
import io.pocketdj.app.ui.theme.DjSurface
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PocketDjViewModel @Inject constructor(
    private val spotifyService: SpotifyService,
    private val playbackController: PlaybackController,
    private val tokenStore: TokenStore,
) : ViewModel() {

    private val _state = MutableStateFlow<ScreenState>(ScreenState.Disconnected())
    val state: StateFlow<ScreenState> = _state.asStateFlow()

    private val _ttsOverlay = MutableStateFlow<TTSOverlay?>(null)
    val ttsOverlay: StateFlow<TTSOverlay?> = _ttsOverlay.asStateFlow()

    private var isObservingTracks = false

    init {
        initState()
    }

    private fun initState() {
        if (tokenStore.getRefreshToken() == null) {
            // 初回起動 — Web API 未認証。認証完了後に checkAuthAndStart() で再開する
            _state.value = ScreenState.Disconnected(isReAuth = false)
            return
        }
        // リフレッシュトークンあり → 通常フロー（アクセストークン失効時は API 側で自動更新）
        observeTracks()
    }

    /**
     * SpotifyAuthActivity 完了後に MainActivity.onResume() から呼ぶ。
     * Disconnected 状態かつトークンが保存済みの場合のみトラック監視を開始する。
     */
    fun checkAuthAndStart() {
        if (tokenStore.getRefreshToken() != null && _state.value is ScreenState.Disconnected && !isObservingTracks) {
            observeTracks()
        }
    }

    private fun cacheKey(track: TrackUiModel) =
        track.uri.takeIf { it.isNotBlank() } ?: "${track.title}::${track.artist}"

    private fun List<TrackUiModel>.withDjBadges(cachedKeys: Set<String>): List<TrackUiModel> =
        map { track -> track.copy(hasDjBadge = cacheKey(track) in cachedKeys) }

    private fun observeTracks() {
        isObservingTracks = true
        viewModelScope.launch {
            // 曲変化 → Generating 状態へ遷移し、キューを独立取得
            launch {
                try {
                    spotifyService.trackFlow.collect { track ->
                        val prev = currentTrack()
                        val prevNext = when (val s = _state.value) {
                            is ScreenState.Connected -> s.next
                            is ScreenState.Generating -> s.next
                            else -> emptyList()
                        }
                        _state.value = ScreenState.Generating(
                            current = track.toUiModel(),
                            previous = listOfNotNull(prev?.copy(hasDjBadge = false)),
                            next = prevNext,
                            playlistName = "Now Playing",
                            playback = PlaybackState(isPlaying = true),
                        )
                        // キュー取得・プレイリスト名取得は DJ紹介生成と並行して実行
                        // Spotify Web API はスキップ直後に更新が遅延するため、
                        // currently_playing が新しいトラックと一致するまで最大4回リトライする
                        launch {
                            try {
                                val playlistName = spotifyService.getCurrentPlaylistName()
                                var retries = 4
                                while (retries-- > 0) {
                                    val raw = spotifyService.getQueueData()
                                    val apiUpdated = raw.currentlyPlayingTitle == null ||
                                        (raw.currentlyPlayingTitle == track.title &&
                                            raw.currentlyPlayingArtist == track.artist)
                                    val filtered = raw.queue.filter {
                                        it.title != track.title || it.artist != track.artist
                                    }
                                    val nextList = buildList {
                                        filtered.firstOrNull()?.let { add(it.toUiModel().copy(hasDjBadge = true)) }
                                        addAll(filtered.drop(1).take(19).map { it.toUiModel() })
                                    }
                                    // currentlyPlayingTitle が null でキューも空の場合はネットワーク失敗の可能性があるため
                                    // 既存キューを空で上書きしない
                                    val shouldUpdate = raw.currentlyPlayingTitle != null || nextList.isNotEmpty()
                                    if (shouldUpdate) {
                                        _state.update { s ->
                                            when (s) {
                                                is ScreenState.Generating -> s.copy(
                                                    next = nextList,
                                                    playlistName = playlistName ?: s.playlistName,
                                                )
                                                is ScreenState.Connected -> s.copy(
                                                    next = nextList,
                                                    playlistName = playlistName ?: s.playlistName,
                                                )
                                                else -> s
                                            }
                                        }
                                    }
                                    if (apiUpdated) break
                                    delay(800)
                                }
                            } catch (_: Exception) {}
                        }
                    }
                } catch (_: Exception) {
                    isObservingTracks = false
                    _state.value = ScreenState.Disconnected(isReAuth = tokenStore.getRefreshToken() != null)
                }
            }

            // DJ紹介生成完了 → Connected 状態へ遷移（キューは取得済みのものを引き継ぐ）
            launch {
                playbackController.talkFlow.collect { (_, talkText) ->
                    val s = _state.value as? ScreenState.Generating ?: return@collect
                    _state.value = ScreenState.Connected(
                        current = s.current,
                        previous = s.previous,
                        next = s.next,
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
                        val newName = ps.playlistName.takeIf { it.isNotBlank() }
                        when (s) {
                            is ScreenState.Connected -> s.copy(
                                playback = newPlayback,
                                playlistName = newName ?: s.playlistName,
                            )
                            is ScreenState.Generating -> s.copy(
                                playback = newPlayback,
                                playlistName = newName ?: s.playlistName,
                            )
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

            // 再生位置を 500ms ごとにローカルで進める（Spotify イベントは定期通知されないため）
            launch {
                while (true) {
                    delay(500)
                    _state.update { s ->
                        val pb = when (s) {
                            is ScreenState.Connected -> s.playback
                            is ScreenState.Generating -> s.playback
                            else -> return@update s
                        }
                        if (!pb.isPlaying) return@update s
                        val newPos = (pb.positionMs + 500L).coerceAtMost(pb.durationMs)
                        when (s) {
                            is ScreenState.Connected -> s.copy(playback = pb.copy(positionMs = newPos))
                            is ScreenState.Generating -> s.copy(playback = pb.copy(positionMs = newPos))
                            else -> s
                        }
                    }
                }
            }

            // TTS再生状態 → オーバーレイ表示/非表示
            launch {
                playbackController.ttsStateFlow.collect { ttsState ->
                    _ttsOverlay.value = ttsState?.let { ts ->
                        TTSOverlay(
                            spokenSoFar = ts.text,
                            nextTrack = ts.nextTrack?.toUiModel()
                                ?: TrackUiModel(
                                    id = "tts-next",
                                    title = "",
                                    artist = "",
                                    coverColors = listOf(DjSurface, DjBrand, DjBrand2),
                                    coverMotif = CoverMotif.Wave,
                                ),
                        )
                    }
                }
            }

            // キャッシュ更新 → hasDjBadge を反映（背景生成完了を即時表示）
            launch {
                playbackController.cachedTrackKeysFlow.collect { cachedKeys ->
                    _state.update { s ->
                        when (s) {
                            is ScreenState.Connected -> s.copy(next = s.next.withDjBadges(cachedKeys))
                            is ScreenState.Generating -> s.copy(next = s.next.withDjBadges(cachedKeys))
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

    fun onDjToggle() {
        _state.update { s ->
            if (s is ScreenState.Connected) s.copy(djEnabled = !s.djEnabled) else s
        }
    }

    fun onQueueItemClick(track: TrackUiModel) {
        viewModelScope.launch {
            val text = playbackController.peekCachedTalk(track.uri, track.title, track.artist)
                ?: return@launch
            _state.update { s ->
                if (s is ScreenState.Connected) {
                    val preview = if (s.djPreview?.track?.id == track.id) null
                    else DjPreviewState(track, text)
                    s.copy(djPreview = preview)
                } else s
            }
        }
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
            val shuffle = (_state.value as? ScreenState.Connected)?.playback?.shuffle
                ?: (_state.value as? ScreenState.Generating)?.playback?.shuffle
                ?: return@launch
            try { spotifyService.setShuffle(!shuffle) }
            catch (e: Exception) { android.util.Log.w("PocketDjViewModel", "setShuffle failed", e) }
        }
    }

    fun onCycleRepeat() {
        viewModelScope.launch {
            val repeat = (_state.value as? ScreenState.Connected)?.playback?.repeat
                ?: (_state.value as? ScreenState.Generating)?.playback?.repeat
                ?: return@launch
            val nextMode = when (repeat) {
                RepeatMode.Off -> 1
                RepeatMode.Context -> 2
                RepeatMode.Track -> 0
            }
            try { spotifyService.setRepeat(nextMode) }
            catch (e: Exception) { android.util.Log.w("PocketDjViewModel", "setRepeat failed", e) }
        }
    }

    fun onSeekTo(positionMs: Long) {
        viewModelScope.launch {
            try { spotifyService.seekTo(positionMs) }
            catch (e: Exception) { android.util.Log.w("PocketDjViewModel", "seekTo failed", e) }
        }
    }

    fun onSkipTts() {
        playbackController.skipCurrentTts()
    }

    fun onConnectSpotify() {
        // SpotifyAuthActivity launch は MainActivity の observer が担当
    }

    /** onResume 時にキューを再取得する。スリープ中の Doze モードでキューが空になった場合に復旧する。 */
    fun refreshQueueOnResume() {
        val state = _state.value
        val track = when (state) {
            is ScreenState.Connected -> state.current
            is ScreenState.Generating -> state.current
            else -> return
        }
        // 現在のキャッシュ状態を取得してバッジを正確に反映する。
        // スリープ復帰後は cachedTrackKeysFlow が再 emit されないことがあるため、
        // ここで最新値を読み取って withDjBadges を適用する。
        val cachedKeys = playbackController.cachedTrackKeysFlow.value
        viewModelScope.launch {
            try {
                val raw = spotifyService.getQueueData()
                if (raw.currentlyPlayingTitle == null && raw.queue.isEmpty()) return@launch
                val filtered = raw.queue.filter { it.title != track.title || it.artist != track.artist }
                val nextList = filtered.take(20).map { it.toUiModel() }.withDjBadges(cachedKeys)
                _state.update { s ->
                    when (s) {
                        is ScreenState.Connected -> s.copy(next = nextList)
                        is ScreenState.Generating -> s.copy(next = nextList)
                        else -> s
                    }
                }
            } catch (_: Exception) {}
        }
    }

    private fun TrackInfo.toUiModel() = TrackUiModel(
        id = uri.takeIf { it.isNotBlank() } ?: title,
        title = title,
        artist = artist,
        uri = uri,
        coverColors = listOf(Color(0xFF16365C), Color(0xFF6EC5FF), Color(0xFFC9E6FF)),
        coverMotif = CoverMotif.Wave,
    )
}
