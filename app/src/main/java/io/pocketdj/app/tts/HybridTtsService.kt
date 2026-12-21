package io.pocketdj.app.tts

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val TAG = "HybridTtsService"

class HybridTtsService(
    private val androidTts: AndroidTtsService,
    private val kokoroEngine: KokoroTtsEngine,
    private val appScope: CoroutineScope,
) : TtsService {

    override fun initialize() {
        androidTts.initialize()
        appScope.launch(Dispatchers.IO) {
            kokoroEngine.initializeIfInstalled()
        }
    }

    override suspend fun speak(text: String, timeoutMs: Long): Boolean {
        if (text.isBlank()) return true

        if (kokoroEngine.isActiveForSpeech) {
            val completed = runCatching {
                kokoroEngine.speak(text, timeoutMs)
            }.onFailure { e ->
                Log.w(TAG, "Kokoro falló al hablar, usando respaldo Android TTS: ${e.message}")
            }.getOrNull()

            if (completed != null) return completed
        }

        return androidTts.speak(text, timeoutMs)
    }

    override fun stopSpeaking() {
        kokoroEngine.stopSpeaking()
        androidTts.stopSpeaking()
    }

    override fun shutdown() {
        kokoroEngine.shutdown()
        androidTts.shutdown()
    }

    override fun setSpeechRate(rate: Float) {
        kokoroEngine.speechRate = rate
        androidTts.setSpeechRate(rate)
    }

    override fun setPitch(pitch: Float) {
        androidTts.setPitch(pitch)
    }

    override fun setVolume(volume: Float) {
        kokoroEngine.volume = volume
        androidTts.setVolume(volume)
    }
}