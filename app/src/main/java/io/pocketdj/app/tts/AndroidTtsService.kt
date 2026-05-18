package io.pocketdj.app.tts

import android.content.Context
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

    override fun initialize() {
        tts = TextToSpeech(context) { status ->
            isReady = (status == TextToSpeech.SUCCESS)
            if (isReady) {
                tts?.language = Locale.JAPAN
                Log.i(TAG, "TTS 初期化完了 (Locale.JAPAN)")
            } else {
                Log.e(TAG, "TTS 初期化失敗: status=$status")
            }
        }
    }

    override suspend fun speak(text: String) {
        if (!isReady || text.isBlank()) return

        try {
            withTimeout(10_000L) {
                suspendCancellableCoroutine<Unit> { cont ->
                    val utteranceId = UUID.randomUUID().toString()
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(id: String) {}

                        override fun onDone(id: String) {
                            if (id == utteranceId && cont.isActive) cont.resume(Unit)
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(id: String) {
                            if (id == utteranceId && cont.isActive) cont.resume(Unit)
                        }

                        // API 23+: TTS が中断・停止された場合に onDone が呼ばれない問題を防ぐ
                        override fun onStop(id: String, interrupted: Boolean) {
                            if (id == utteranceId && cont.isActive) cont.resume(Unit)
                        }
                    })
                    val result = tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
                    if (result != TextToSpeech.SUCCESS) {
                        if (cont.isActive) cont.resume(Unit)
                    }
                    cont.invokeOnCancellation { tts?.stop() }
                }
            }
        } catch (_: TimeoutCancellationException) {
            tts?.stop()
            Log.w(TAG, "TTS タイムアウト: 10秒で強制終了")
        }
    }

    override fun shutdown() {
        tts?.shutdown()
        tts = null
        isReady = false
        Log.i(TAG, "TTS シャットダウン完了")
    }
}
