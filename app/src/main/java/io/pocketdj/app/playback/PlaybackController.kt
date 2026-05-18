package io.pocketdj.app.playback

import android.util.Log
import io.pocketdj.app.llm.TalkGeneratorService
import io.pocketdj.app.spotify.SpotifyService
import io.pocketdj.app.spotify.TrackInfo
import io.pocketdj.app.tts.TtsService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val TAG = "PlaybackController"

class PlaybackController(
    private val spotifyService: SpotifyService,
    private val talkGeneratorService: TalkGeneratorService,
    private val ttsService: TtsService,
    private val audioFocusHelper: AudioFocusHelper,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var talkBuffer: String? = null
    private var prefetchJob: Job? = null
    private var pipelineJob: Job? = null

    // nextTrack は null の場合あり（Web API 未認証時）。その場合も emit して Generating 状態を解除する
    private val _talkFlow = MutableSharedFlow<Pair<TrackInfo?, String>>(replay = 0, extraBufferCapacity = 4)
    val talkFlow: SharedFlow<Pair<TrackInfo?, String>> = _talkFlow.asSharedFlow()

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
                        onTrackEnded()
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

    /** 曲Aの再生開始時に次曲（B）情報を取得してトークを先読み生成する */
    fun onTrackStarted(currentTrack: TrackInfo) {
        prefetchJob?.cancel()
        prefetchJob = scope.launch {
            Log.d(TAG, "次曲取得開始 (再生中: ${currentTrack.title})")
            val nextTrack = spotifyService.getNextTrack()
            if (nextTrack == null) Log.d(TAG, "次曲情報なし (Web API 未認証?): フォールバック紹介を使用")
            // nextTrack が null でも generateTalk して talkFlow を emit し Generating 状態を解除する
            val trackForTalk = nextTrack ?: currentTrack
            Log.d(TAG, "先読み生成開始: ${trackForTalk.title}")
            val talk = talkGeneratorService.generateTalk(trackForTalk)
            talkBuffer = talk
            Log.d(TAG, "先読み生成完了: $talk")
            _talkFlow.emit(nextTrack to talk)
        }
    }

    /**
     * 曲A終了時に呼ばれる。
     * バッファ済みトークがあればAudioFocus取得→Spotify一時停止→TTS再生→Spotify再開する。
     * バッファがないか AudioFocus 取得失敗の場合はスキップ。
     */
    suspend fun onTrackEnded() {
        val talk = talkBuffer
        talkBuffer = null

        if (talk.isNullOrBlank()) {
            Log.d(TAG, "バッファなし: トークをスキップ")
            return
        }

        if (!audioFocusHelper.requestFocus()) {
            Log.w(TAG, "AudioFocus 取得失敗: トークをスキップ")
            return
        }

        try {
            Log.d(TAG, "TTS再生: $talk")
            ttsService.speak(talk)
            Log.d(TAG, "TTS完了")
        } finally {
            audioFocusHelper.abandonFocus()
        }
    }

    fun cancel() {
        pipelineJob?.cancel()
        prefetchJob?.cancel()
        talkBuffer = null
    }
}
