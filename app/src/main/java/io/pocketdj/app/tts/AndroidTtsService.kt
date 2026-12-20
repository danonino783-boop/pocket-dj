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
                val targetLocale = if (Locale.getDefault().language == "es") {
                    Locale.getDefault()
                } else {
                    Locale.forLanguageTag("es-MX")
                }
                val langResult = tts?.setLanguage(targetLocale)
                if (langResult == TextToSpeech.LANG_MISSING_DATA ||
                    langResult == TextToSpeech.LANG_NOT_SUPPORTED
                ) {
                    tts?.setLanguage(Locale.forLanguageTag("es"))
                }
                tts?.setSpeechRate(speechRate)
                tts?.setPitch(pitch)
                Log.i(TAG, "TTS inicializado en español ($targetLocale)")
            } else {
                Log.e(TAG, "Error al inicializar TTS: status=$status")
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

                        override fun onStop(id: String, interrupted: Boolean) {
                            if (id == utteranceId && cont.isActive) cont.resume(!interrupted)
                        }
                    })
                    val params = Bundle().apply {
                        putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume)
                    }
                    val cleanText = text.replace("*", "").replace("#", "").trim()
                    val result = tts?.speak(cleanText, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
                    if (result != TextToSpeech.SUCCESS) {
                        Log.w(TAG, "Error en TTS speak (result=$result): reinicializando motor")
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
            Log.w(TAG, "Tiempo de espera agotado en TTS: detenido tras ${timeoutMs / 1000}s")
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
        Log.i(TAG, "TTS detenido")
    }
}