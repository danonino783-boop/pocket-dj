package io.pocketdj.app.tts

import android.content.Context
import android.os.Bundle
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume

private const val TAG = "AndroidTtsService"

class AndroidTtsService(private val context: Context) : TtsService {

    private var tts: TextToSpeech? = null
    var isReady: Boolean = false
        private set

    private var speechRate: Float = 1.0f
    private var pitch: Float = 1.0f
    private var volume: Float = 1.0f

    override fun initialize() {
        tts = TextToSpeech(context) { status ->
            isReady = (status == TextToSpeech.SUCCESS)
            if (isReady) {
                tts?.language = Locale.JAPAN
                tts?.setSpeechRate(speechRate)
                tts?.setPitch(pitch)
                Log.i(TAG, "TTS 初期化完了 (Locale.JAPAN)")
            } else {
                Log.e(TAG, "TTS 初期化失敗: status=$status")
            }
        }
    }

    override fun setSpeechRate(rate: Float) {
        speechRate = rate
        tts?.setSpeechRate(rate)
    }

    override fun setPitch(pitch: Float) {
        this.pitch = pitch
        tts?.setPitch(pitch)
    }

    override fun setVolume(volume: Float) {
        this.volume = volume
    }

    override suspend fun speak(text: String, timeoutMs: Long): Boolean {
        if (!isReady || text.isBlank()) return true

        val wakeLock = (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PocketDJ:TtsWakeLock")
        // TTS読み上げ中はCPUを起こしておく（スリープ中の onDone コールバック未着を防ぐ）
        wakeLock.acquire(timeoutMs)

        try {
            return withTimeout(timeoutMs) {
                suspendCancellableCoroutine<Boolean> { cont ->
                    val utteranceId = UUID.randomUUID().toString()
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(id: String) {}

                        override fun onDone(id: String) {
                            if (id == utteranceId && cont.isActive) cont.resume(true)
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(id: String) {
                            if (id == utteranceId && cont.isActive) cont.resume(true)
                        }

                        // API 23+: interrupted=true のとき stopSpeaking() によるスキップ
                        override fun onStop(id: String, interrupted: Boolean) {
                            if (id == utteranceId && cont.isActive) cont.resume(!interrupted)
                        }
                    })
                    val params = Bundle().apply {
                        putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume)
                    }
                    val result = tts?.speak(PronunciationDictionary.preprocess(text), TextToSpeech.QUEUE_FLUSH, params, utteranceId)
                    if (result != TextToSpeech.SUCCESS) {
                        Log.w(TAG, "TTS speak失敗 (result=$result): エンジン再初期化")
                        isReady = false
                        tts?.shutdown()
                        tts = null
                        initialize()
                        if (cont.isActive) cont.resume(true)
                    }
                    cont.invokeOnCancellation { tts?.stop() }
                }
            }
        } catch (_: TimeoutCancellationException) {
            tts?.stop()
            Log.w(TAG, "TTS タイムアウト: ${timeoutMs / 1000}秒で強制終了")
            return true
        } finally {
            if (wakeLock.isHeld) wakeLock.release()
        }
    }

    override fun stopSpeaking() {
        tts?.stop()
    }

    override fun shutdown() {
        tts?.shutdown()
        tts = null
        isReady = false
        Log.i(TAG, "TTS シャットダウン完了")
    }
}
