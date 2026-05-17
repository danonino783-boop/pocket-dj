package io.pocketdj.app.tts

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import kotlinx.coroutines.suspendCancellableCoroutine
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

        suspendCancellableCoroutine { cont ->
            val utteranceId = UUID.randomUUID().toString()
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String) {}

                override fun onDone(id: String) {
                    if (id == utteranceId) cont.resume(Unit)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(id: String) {
                    if (id == utteranceId) cont.resume(Unit)
                }
            })
            val result = tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            if (result != TextToSpeech.SUCCESS) {
                cont.resume(Unit)
            }
            cont.invokeOnCancellation { tts?.stop() }
        }
    }

    override fun shutdown() {
        tts?.shutdown()
        tts = null
        isReady = false
        Log.i(TAG, "TTS シャットダウン完了")
    }
}
