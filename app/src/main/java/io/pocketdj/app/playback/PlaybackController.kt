package io.pocketdj.app.playback

import android.util.Log
import io.pocketdj.app.llm.TalkGeneratorService
import io.pocketdj.app.spotify.SpotifyService
import io.pocketdj.app.spotify.TrackInfo
import io.pocketdj.app.tts.TtsService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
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

    /**
     * Spotify接続・trackFlow購読を開始し、パイプラインを起動する。
     * 呼び出しは一度だけで良い（二重呼び出し時は前のパイプラインをキャンセル）。
     */
    fun start() {
        pipelineJob?.cancel()
        pipelineJob = scope.launch {
            try {
                spotifyService.connect()
                spotifyService.trackFlow.collect { currentTrack ->
                    Log.d(TAG, "トラック変更: ${currentTrack.title}")
                    onTrackEnded()
                    val nextTrack = spotifyService.getNextTrack()
                    if (nextTrack != null) onTrackStarted(nextTrack)
                }
            } catch (e: Exception) {
                Log.e(TAG, "パイプラインエラー", e)
            }
        }
    }

    /** 曲Aの再生開始時に曲Bのトークを先読み生成する */
    fun onTrackStarted(nextTrack: TrackInfo) {
        prefetchJob?.cancel()
        prefetchJob = scope.launch {
            Log.d(TAG, "先読み生成開始: ${nextTrack.title}")
            talkBuffer = talkGeneratorService.generateTalk(nextTrack)
            Log.d(TAG, "先読み生成完了: $talkBuffer")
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
            Log.d(TAG, "Spotify一時停止")
            spotifyService.pause()
            Log.d(TAG, "TTS再生: $talk")
            ttsService.speak(talk)
            Log.d(TAG, "Spotify再開")
            spotifyService.resume()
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
