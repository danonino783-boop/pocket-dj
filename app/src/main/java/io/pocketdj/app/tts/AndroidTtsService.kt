package io.pocketdj.app.tts

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

private const val TAG = "AndroidTtsService"
private const val PAUSE_SENTENCE_MS = 220L
private const val PAUSE_PARAGRAPH_MS = 380L

class AndroidTtsService(private val context: Context) : TtsService {

    private var tts: TextToSpeech? = null
    var isReady: Boolean = false
        private set

    private var speechRate: Float = 1.0f
    private var pitch: Float = 1.0f
    private var volume: Float = 1.0f

    private sealed interface TtsOp {
        val id: String
        data class Speak(override val id: String, val text: String) : TtsOp
        data class Silence(override val id: String, val durationMs: Long) : TtsOp
    }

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
                tts?.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                selectBestSpanishVoice(targetLocale)
                tts?.setSpeechRate(speechRate)
                tts?.setPitch(pitch)
                Log.i(TAG, "TTS inicializado en español ($targetLocale), voz=${tts?.voice?.name}")
            } else {
                Log.e(TAG, "Error al inicializar TTS: status=$status")
            }
        }
    }

    private fun selectBestSpanishVoice(targetLocale: Locale) {
        val engine = tts ?: return
        runCatching {
            val candidates = engine.voices
                ?.filter { voice ->
                    voice.locale.language.equals("es", ignoreCase = true) &&
                        !voice.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
                }
                .orEmpty()

            val best = candidates.maxByOrNull { voice ->
                val localBonus = if (!voice.isNetworkConnectionRequired) 200 else 0
                val localeBonus = when {
                    voice.locale.country.equals(targetLocale.country, ignoreCase = true) -> 120
                    voice.locale.country.equals("MX", ignoreCase = true) -> 100
                    voice.locale.country.equals("US", ignoreCase = true) -> 80
                    voice.locale.country.equals("ES", ignoreCase = true) -> 50
                    else -> 20
                }
                val qualityScore = when {
                    voice.quality >= Voice.QUALITY_VERY_HIGH -> 500
                    voice.quality >= Voice.QUALITY_HIGH -> 400
                    voice.quality >= Voice.QUALITY_NORMAL -> 300
                    else -> 100
                }
                qualityScore + localBonus + localeBonus
            }

            if (best != null) {
                engine.voice = best
                Log.i(
                    TAG,
                    "Voz seleccionada: ${best.name} (locale=${best.locale}, quality=${best.quality}, network=${best.isNetworkConnectionRequired})"
                )
            }
        }.onFailure { e ->
            Log.w(TAG, "No se pudo seleccionar voz de alta calidad: ${e.message}")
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

        val ops = buildSpeechOps(text)
        if (ops.isEmpty()) return true

        val wakeLock = (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PocketDJ:TtsWakeLock")
        wakeLock.acquire(timeoutMs)

        try {
            return withTimeout(timeoutMs) {
                suspendCancellableCoroutine { cont ->
                    val finished = AtomicBoolean(false)
                    val batchIds = ops.map { it.id }.toSet()
                    val lastId = ops.last().id

                    fun finish(completed: Boolean) {
                        if (finished.compareAndSet(false, true) && cont.isActive) {
                            cont.resume(completed)
                        }
                    }

                    val engine = tts
                    if (engine == null) {
                        finish(true)
                        return@suspendCancellableCoroutine
                    }

                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}

                        override fun onDone(utteranceId: String?) {
                            if (utteranceId == lastId) finish(true)
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            if (utteranceId == lastId) finish(true)
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            Log.w(TAG, "Error en TTS utterance=$utteranceId code=$errorCode")
                            if (utteranceId == lastId) finish(true)
                        }

                        override fun onStop(utteranceId: String?, interrupted: Boolean) {
                            if (utteranceId != null && utteranceId in batchIds) {
                                if (interrupted) {
                                    finish(false)
                                } else if (utteranceId == lastId) {
                                    finish(true)
                                }
                            }
                        }
                    })

                    val params = Bundle().apply {
                        putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume)
                    }

                    var failed = false
                    ops.forEachIndexed { index, op ->
                        val queueMode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                        val result = when (op) {
                            is TtsOp.Speak -> engine.speak(op.text, queueMode, params, op.id)
                            is TtsOp.Silence -> engine.playSilentUtterance(op.durationMs, queueMode, op.id)
                        }
                        if (result != TextToSpeech.SUCCESS) {
                            failed = true
                            return@forEachIndexed
                        }
                    }

                    if (failed) {
                        Log.w(TAG, "Error en TTS speak: reinicializando motor")
                        isReady = false
                        engine.shutdown()
                        tts = null
                        initialize()
                        finish(true)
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

    private fun buildSpeechOps(rawText: String): List<TtsOp> {
        val cleaned = rawText
            .replace(Regex("[*_#`~]+"), "")
            .replace("\r\n", "\n")
            .trim()
        if (cleaned.isEmpty()) return emptyList()

        val paragraphs = cleaned.split(Regex("\\n+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val ops = mutableListOf<TtsOp>()
        paragraphs.forEachIndexed { pIndex, paragraph ->
            val sentences = paragraph.split(Regex("(?<=[.!?…])\\s+"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }

            sentences.forEachIndexed { sIndex, sentence ->
                ops.add(TtsOp.Speak(UUID.randomUUID().toString(), sentence))
                val isLastSentenceInParagraph = sIndex == sentences.lastIndex
                val isLastParagraph = pIndex == paragraphs.lastIndex
                if (!isLastSentenceInParagraph) {
                    ops.add(TtsOp.Silence(UUID.randomUUID().toString(), PAUSE_SENTENCE_MS))
                } else if (!isLastParagraph) {
                    ops.add(TtsOp.Silence(UUID.randomUUID().toString(), PAUSE_PARAGRAPH_MS))
                }
            }
        }
        return ops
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