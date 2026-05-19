package io.pocketdj.app.playback

import android.util.Log
import io.pocketdj.app.llm.TalkCache
import io.pocketdj.app.llm.TalkGeneratorService
import io.pocketdj.app.music.MusicMetaClient
import io.pocketdj.app.spotify.SpotifyService
import io.pocketdj.app.spotify.TrackInfo
import io.pocketdj.app.tts.TtsService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val PAUSE_SETTLE_MS = 400L

private const val TAG = "PlaybackController"

private const val META_FETCH_TIMEOUT_MS = 3_000L

class PlaybackController(
    private val spotifyService: SpotifyService,
    private val talkGeneratorService: TalkGeneratorService,
    private val ttsService: TtsService,
    private val musicMetaClient: MusicMetaClient,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val talkCache = TalkCache()
    private var prefetchJob: Job? = null
    private var pipelineJob: Job? = null

    // nextTrack は null の場合あり（Web API 未認証時）。その場合も emit して Generating 状態を解除する
    private val _talkFlow = MutableSharedFlow<Pair<TrackInfo?, String>>(replay = 0, extraBufferCapacity = 4)
    val talkFlow: SharedFlow<Pair<TrackInfo?, String>> = _talkFlow.asSharedFlow()

    /** トークがキャッシュされているトラックのキー集合。背景生成完了の通知に使用 */
    val cachedTrackKeysFlow: StateFlow<Set<String>> = talkCache.keysFlow

    /** キャッシュ済みトークを覗き見る（再生消費しない）。キャッシュミス時は null */
    suspend fun peekCachedTalk(uri: String, title: String, artist: String): String? {
        val key = uri.takeIf { it.isNotBlank() } ?: "$title::$artist"
        return talkCache.getByKey(key)
    }

    /**
     * Spotify接続・trackFlow購読を開始し、パイプラインを起動する。
     * 既に動作中の場合は何もしない。失敗時は5秒後にリトライする。
     */
    fun start() {
        if (pipelineJob?.isActive == true) return
        pipelineJob = scope.launch {
            while (isActive) {
                try {
                    Log.d(TAG, "Spotify接続開始")
                    spotifyService.connect()
                    Log.d(TAG, "Spotify接続完了")
                    spotifyService.trackFlow.collect { currentTrack ->
                        Log.d(TAG, "トラック変更: ${currentTrack.title}")
                        onTrackEnded(currentTrack)
                        onTrackStarted(currentTrack)
                    }
                } catch (e: TimeoutCancellationException) {
                    Log.w(TAG, "Spotify接続タイムアウト: 5秒後にリトライ")
                    spotifyService.disconnect()
                    delay(5_000)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "パイプラインエラー: 5秒後にリトライ", e)
                    spotifyService.disconnect()
                    delay(5_000)
                }
            }
        }
    }

    /**
     * 曲Aの再生開始時に次曲以降の情報を取得してトークを先読み生成する。
     * 1曲目は必須生成（talkFlow emit あり）、2〜3曲目はバックグラウンドでキャッシュに積む。
     */
    fun onTrackStarted(currentTrack: TrackInfo) {
        prefetchJob?.cancel()
        prefetchJob = scope.launch {
            Log.d(TAG, "キュー取得開始 (再生中: ${currentTrack.title})")
            val queue = spotifyService.getQueue()
            talkCache.invalidateExcept(queue)

            val nextTrack = queue.firstOrNull()
            if (nextTrack == null) Log.d(TAG, "次曲情報なし (Web API 未認証?): フォールバック紹介を使用")
            val trackForTalk = nextTrack ?: currentTrack

            // 1曲目（必須）: キャッシュヒットなら即使用、ミスなら生成
            val cached = talkCache.get(trackForTalk)
            val talk = if (cached != null) {
                Log.d(TAG, "キャッシュヒット: ${trackForTalk.title}")
                cached
            } else {
                val meta = withTimeoutOrNull(META_FETCH_TIMEOUT_MS) {
                    musicMetaClient.fetch(trackForTalk.title, trackForTalk.artist)
                }
                Log.d(TAG, "先読み生成開始: ${trackForTalk.title} (meta=${meta != null})")
                talkGeneratorService.generateTalk(trackForTalk, meta).also { talkCache.put(trackForTalk, it) }
            }
            Log.d(TAG, "先読み完了: $talk")
            _talkFlow.emit(nextTrack to talk)

            // 2〜3曲目（バックグラウンド）
            for (upcoming in queue.drop(1).take(2)) {
                if (!isActive) break
                if (talkCache.get(upcoming) != null) {
                    Log.d(TAG, "バックグラウンドスキップ (キャッシュ済み): ${upcoming.title}")
                    continue
                }
                Log.d(TAG, "バックグラウンド生成開始: ${upcoming.title}")
                val bgMeta = withTimeoutOrNull(META_FETCH_TIMEOUT_MS) {
                    musicMetaClient.fetch(upcoming.title, upcoming.artist)
                }
                val bgTalk = talkGeneratorService.generateTalk(upcoming, bgMeta)
                if (isActive) {
                    talkCache.put(upcoming, bgTalk)
                    Log.d(TAG, "バックグラウンド生成完了: ${upcoming.title}")
                }
            }
        }
    }

    /**
     * 曲A終了・曲B開始時に呼ばれる。
     * startingTrack（B）のキャッシュ済みトークを使い Spotify を一時停止→TTS再生→Spotify再開する。
     * キャッシュミスの場合はオンデマンド生成にフォールバックする。
     */
    suspend fun onTrackEnded(startingTrack: TrackInfo) {
        prefetchJob?.cancel()

        // 先にpauseしてトラックが流れ続けるのを防ぐ（キャッシュミス時のLLM生成中も含む）
        spotifyService.pause()
        delay(PAUSE_SETTLE_MS)

        try {
            val cached = talkCache.get(startingTrack)
            val talk = if (cached != null) {
                Log.d(TAG, "キャッシュヒット (再生用): ${startingTrack.title}")
                talkCache.remove(startingTrack)
                cached
            } else {
                Log.w(TAG, "キャッシュミス: ${startingTrack.title} - オンデマンド生成")
                talkGeneratorService.generateTalk(startingTrack)
            }

            if (talk.isBlank()) {
                Log.d(TAG, "トーク空白: スキップ")
                return
            }

            // 検知前に曲が少し流れた分を巻き戻す
            spotifyService.seekTo(0)
            Log.d(TAG, "TTS再生: $talk")
            ttsService.speak(talk)
            Log.d(TAG, "TTS完了")
        } finally {
            spotifyService.resume()
        }
    }

    fun cancel() {
        pipelineJob?.cancel()
        prefetchJob?.cancel()
    }
}
