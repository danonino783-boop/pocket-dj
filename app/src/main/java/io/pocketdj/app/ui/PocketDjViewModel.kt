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

    private val _djEnabled = MutableStateFlow(true)
    val djEnabled: StateFlow<Boolean> = _djEnabled.asStateFlow()
    private val _hasWebToken = MutableStateFlow(tokenStore.getRefreshToken() != null)
    val hasWebToken: StateFlow<Boolean> = _hasWebToken.asStateFlow()

    val spotifyStatus: StateFlow<String> = playbackController.spotifyStatus

    private var isObservingTracks = false

    // プレイリスト外判定: 再生曲が next リストに一致しない場合にステールモードへ移行し、
    // API キューが変化するまで古い予測リストを表示しない
    private var isStaleModeActive = false
    private var lastApiQueueUris: List<String> = emptyList()

    // TTS が Generating 状態中に再生される（onTrackEnded は suspend のため talkFlow より先に完了する）ため、
    // 読み上げテキストを保持して talkFlow → Connected 遷移時に djFocus へ反映する
    private var lastSpokenTalkText: String? = null

    init {
        initState()
    }

    private fun initState() {
        val hasToken = tokenStore.getRefreshToken() != null
        _hasWebToken.value = hasToken
        if (!hasToken) {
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
        val hasToken = tokenStore.getRefreshToken() != null
        _hasWebToken.value = hasToken
        if (hasToken && _state.value is ScreenState.Disconnected && !isObservingTracks) {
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
                        lastSpokenTalkText = null  // 新曲開始時にリセット
                        val prev = currentTrack()
                        val prevNext = when (val s = _state.value) {
                            is ScreenState.Connected -> s.next
                            is ScreenState.Generating -> s.next
                            else -> emptyList()
                        }
                        // 再生曲が予測リスト内にあるか確認してプレイリスト内/外を判定する
                        val matchIndex = prevNext.indexOfFirst { item ->
                            (item.uri.isNotBlank() && item.uri == track.uri) ||
                                (item.title == track.title && item.artist == track.artist)
                        }
                        when {
                            matchIndex >= 0 -> {
                                isStaleModeActive = false
                                playbackController.updateStaleMode(false)
                            }
                            prevNext.isNotEmpty() -> {
                                isStaleModeActive = true
                                playbackController.updateStaleMode(true)
                            }
                        }
                        // マッチした場合はその曲までを消費、外れた場合は即クリア
                        val updatedNext = if (matchIndex >= 0) prevNext.drop(matchIndex + 1) else emptyList()
                        // 前の Connected 状態の djFocus を引き継ぐ（曲変わり直後もシマーにしない）
                        val prevDjFocus = (_state.value as? ScreenState.Connected)?.djFocus
                        _state.value = ScreenState.Generating(
                            current = track.toUiModel(),
                            previous = listOfNotNull(prev?.copy(hasDjBadge = false)),
                            next = updatedNext,
                            playlistName = "Now Playing",
                            playback = PlaybackState(isPlaying = true),
                            djFocus = prevDjFocus,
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
                                    // URI が取れる場合は URI で比較（アーティスト名のロケール差異を回避）
                                    val apiUpdated = raw.currentlyPlayingTitle == null ||
                                        if (raw.currentlyPlayingUri != null && track.uri.isNotBlank()) {
                                            raw.currentlyPlayingUri == track.uri
                                        } else {
                                            raw.currentlyPlayingTitle == track.title
                                        }
                                    val filtered = raw.queue.filter { item ->
                                        if (track.uri.isNotBlank() && item.uri.isNotBlank()) {
                                            item.uri != track.uri
                                        } else {
                                            item.title != track.title
                                        }
                                    }
                                    // APIキューの変化を検知: 変化した場合はプレイリスト外判定を解除して最新データを表示する
                                    val currentQueueUris = filtered.map { it.uri }
                                    if (currentQueueUris != lastApiQueueUris) {
                                        lastApiQueueUris = currentQueueUris
                                        isStaleModeActive = false
                                        playbackController.updateStaleMode(false)
                                    }
                                    // ステールモード中は古い予測リストを再表示しない（空のまま維持）
                                    val cachedKeys = playbackController.cachedTrackKeysFlow.value
                                    val nextList = if (isStaleModeActive) emptyList()
                                    else filtered.take(20).map { it.toUiModel() }.withDjBadges(cachedKeys)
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
                    _hasWebToken.value = tokenStore.getRefreshToken() != null
                    _state.value = ScreenState.Disconnected(isReAuth = tokenStore.getRefreshToken() != null)
                }
            }

            // DJ紹介生成完了 → Connected 状態へ遷移（djFocus.text は TTS 再生時に更新）
            launch {
                playbackController.talkFlow.collect { _ ->
                    val s = _state.value as? ScreenState.Generating ?: return@collect
                    _state.value = ScreenState.Connected(
                        current = s.current,
                        previous = s.previous,
                        next = s.next,
                        playlistName = s.playlistName,
                        djFocus = DjFocusState(track = s.current, text = lastSpokenTalkText),
                        playback = s.playback,
                        djEnabled = _djEnabled.value,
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
                            is ScreenState.Disconnected -> s
                        }
                    }
                }
            }

            // TTS再生状態 → オーバーレイ表示/非表示 + DJ カードを実際の読み上げ内容で更新
            launch {
                playbackController.ttsStateFlow.collect { ttsState ->
                    // DJがオフの場合はTTSを即時停止してオーバーレイを表示しない
                    if (ttsState != null && !_djEnabled.value) {
                        playbackController.skipCurrentTts()
                        _ttsOverlay.value = null
                        return@collect
                    }
                    _ttsOverlay.value = ttsState?.let { ts ->
                        // trackFlow (App Remote) 由来の TrackInfo には albumImageUrl がないため、
                        // state.current / state.next から URI が一致するトラックの albumImageUrl を補完する
                        // ※ nextTrack は曲B（今から再生）= TTS開始時点で state.current に遷移済みのため
                        //   current を優先して探す
                        val s = _state.value
                        val stateCurrent = when (s) {
                            is ScreenState.Connected -> s.current
                            is ScreenState.Generating -> s.current
                            else -> null
                        }
                        val stateNext = when (s) {
                            is ScreenState.Connected -> s.next
                            is ScreenState.Generating -> s.next
                            else -> emptyList()
                        }
                        val nextUiModel = ts.nextTrack?.let { nt ->
                            fun matches(q: TrackUiModel) =
                                (q.uri.isNotBlank() && q.uri == nt.uri) ||
                                    (q.title == nt.title && q.artist == nt.artist)
                            val queued = stateCurrent?.takeIf { matches(it) }
                                ?: stateNext.firstOrNull { matches(it) }
                            nt.toUiModel().copy(
                                albumImageUrl = queued?.albumImageUrl ?: nt.albumImageUrl,
                                albumArt = queued?.albumArt,
                            )
                        } ?: TrackUiModel(
                            id = "tts-next",
                            title = "",
                            artist = "",
                            coverColors = listOf(DjSurface, DjBrand, DjBrand2),
                            coverMotif = CoverMotif.Wave,
                        )
                        TTSOverlay(
                            spokenSoFar = ts.text,
                            nextTrack = nextUiModel,
                        )
                    }
                    // TTS再生開始時: 曲紹介（nextTrack != null）のみ DJ カードを更新する
                    // フリートーク・ニュース・天気予報（nextTrack == null）はカードに表示しない
                    if (ttsState != null && ttsState.nextTrack != null) {
                        lastSpokenTalkText = ttsState.text
                        _state.update { s ->
                            when (s) {
                                is ScreenState.Connected ->
                                    s.copy(djFocus = DjFocusState(track = s.current, text = ttsState.text))
                                is ScreenState.Generating ->
                                    ScreenState.Connected(
                                        current = s.current,
                                        previous = s.previous,
                                        next = s.next,
                                        playlistName = s.playlistName,
                                        djFocus = DjFocusState(track = s.current, text = ttsState.text),
                                        playback = s.playback,
                                        djEnabled = _djEnabled.value,
                                    )
                                else -> s
                            }
                        }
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

    fun onDjToggle() {
        val newEnabled = !_djEnabled.value
        _djEnabled.value = newEnabled
        playbackController.setDjEnabled(newEnabled)
        _state.update { s ->
            if (s is ScreenState.Connected) s.copy(djEnabled = newEnabled) else s
        }
    }

    fun onQueueItemClick(track: TrackUiModel) {
        viewModelScope.launch {
            val text = playbackController.peekCachedTalk(track.uri, track.title, track.artist)
            _state.update { s ->
                if (s is ScreenState.Connected)
                    s.copy(djFocus = DjFocusState(track = track, text = text))
                else s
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

    fun onSpeakFunFact() {
        playbackController.speakFunFactNow()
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
                val filtered = raw.queue.filter { item ->
                    if (track.uri.isNotBlank() && item.uri.isNotBlank()) {
                        item.uri != track.uri
                    } else {
                        item.title != track.title
                    }
                }
                val currentQueueUris = filtered.map { it.uri }
                if (currentQueueUris != lastApiQueueUris) {
                    lastApiQueueUris = currentQueueUris
                    isStaleModeActive = false
                    playbackController.updateStaleMode(false)
                }
                val nextList = if (isStaleModeActive) emptyList()
                else filtered.take(20).map { it.toUiModel() }.withDjBadges(cachedKeys)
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
        albumImageUrl = albumImageUrl,
    )
}
