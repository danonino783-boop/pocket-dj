package io.pocketdj.app.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import android.os.PowerManager
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.tanh
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private const val TAG = "KokoroTtsEngine"
private const val MODEL_ROOT_DIR = "kokoro_tts"
private const val MODEL_SUBDIR = "kokoro-multi-lang-v1_0"
private const val MODEL_DOWNLOAD_URL =
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kokoro-multi-lang-v1_0.tar.bz2"
private const val PAUSE_SENTENCE_MS = 230
private const val PAUSE_PARAGRAPH_MS = 400

sealed interface KokoroState {
    data object NotInstalled : KokoroState
    data class Downloading(val progress: Float, val status: String) : KokoroState
    data object Loading : KokoroState
    data object Ready : KokoroState
    data class Failed(val reason: String) : KokoroState
}

class KokoroTtsEngine(private val context: Context) {

    private val initMutex = Mutex()
    private val installScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var installJob: Job? = null
    private val speakMutex = Mutex()
    private val stopRequested = AtomicBoolean(false)
    private val activeTrackRef = AtomicReference<AudioTrack?>(null)

    private val downloadClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _state = MutableStateFlow<KokoroState>(KokoroState.NotInstalled)
    val state: StateFlow<KokoroState> = _state.asStateFlow()

    @Volatile private var offlineTts: OfflineTts? = null
    @Volatile var enabled: Boolean = false
    @Volatile var speakerId: Int = SPEAKER_ALEX
    @Volatile var warmthEnabled: Boolean = true
    @Volatile var speechRate: Float = 1.0f
    @Volatile var volume: Float = 1.0f

    val isReady: Boolean
        get() = offlineTts != null && _state.value is KokoroState.Ready

    val isActiveForSpeech: Boolean
        get() = enabled && isReady

    init {
        val prefs = context.getSharedPreferences("radio_settings", Context.MODE_PRIVATE)
        enabled = prefs.getBoolean("kokoro_tts_enabled", false)
        speakerId = prefs.getInt("kokoro_speaker_id", SPEAKER_ALEX)
        warmthEnabled = prefs.getBoolean("kokoro_warmth_enabled", true)
    }

    fun isModelInstalled(): Boolean {
        val dir = findModelDir() ?: return false
        return File(dir, "model.onnx").exists() &&
            File(dir, "voices.bin").exists() &&
            File(dir, "tokens.txt").exists() &&
            File(dir, "espeak-ng-data").isDirectory
    }

    private fun findModelDir(): File? {
        val root = File(context.filesDir, MODEL_ROOT_DIR)
        val nested = File(root, MODEL_SUBDIR)
        if (File(nested, "model.onnx").exists()) return nested
        if (File(root, "model.onnx").exists()) return root
        return root.listFiles()?.firstOrNull { it.isDirectory && File(it, "model.onnx").exists() }
    }

    fun startDownloadAndInstall(onInstalled: () -> Unit = {}) {
        if (installJob?.isActive == true) return
        installJob = installScope.launch {
            val ok = downloadAndInstall()
            if (ok) onInstalled()
        }
    }

    fun startImportArchiveFromUri(uri: Uri, onInstalled: () -> Unit = {}) {
        if (installJob?.isActive == true) return
        installJob = installScope.launch {
            val ok = importArchiveFromUri(uri)
            if (ok) onInstalled()
        }
    }

    fun cancelInstall() {
        installJob?.cancel()
        installJob = null
        if (_state.value is KokoroState.Downloading) {
            _state.value = if (isModelInstalled()) KokoroState.Ready else KokoroState.NotInstalled
        }
    }

    suspend fun initializeIfInstalled(): Boolean = withContext(Dispatchers.IO) {
        initMutex.withLock {
            if (offlineTts != null && _state.value is KokoroState.Ready) return@withLock true
            val modelDir = findModelDir()
            if (modelDir == null || !isModelInstalled()) {
                _state.value = KokoroState.NotInstalled
                return@withLock false
            }
            return@withLock loadModelLocked(modelDir)
        }
    }

    private fun loadModelLocked(modelDir: File): Boolean {
        _state.value = KokoroState.Loading
        return try {
            offlineTts?.release()
            offlineTts = null

            val cores = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
            val config = OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    kokoro = OfflineTtsKokoroModelConfig(
                        model = File(modelDir, "model.onnx").absolutePath,
                        voices = File(modelDir, "voices.bin").absolutePath,
                        tokens = File(modelDir, "tokens.txt").absolutePath,
                        dataDir = File(modelDir, "espeak-ng-data").absolutePath,
                        lang = "es",
                    ),
                    numThreads = cores,
                    debug = false,
                    provider = "cpu",
                ),
                maxNumSentences = 1,
            )

            offlineTts = OfflineTts(assetManager = null, config = config)
            _state.value = KokoroState.Ready
            Log.i(TAG, "Kokoro inicializado correctamente en CPU ($cores hilos)")
            true
        } catch (t: Throwable) {
            offlineTts = null
            val msg = "${t.javaClass.simpleName}: ${t.message ?: "error al cargar Kokoro"}"
            _state.value = KokoroState.Failed(msg)
            Log.e(TAG, "Error inicializando Kokoro: $msg", t)
            false
        }
    }

    suspend fun downloadAndInstall(): Boolean = withContext(Dispatchers.IO) {
        initMutex.withLock {
            if (_state.value is KokoroState.Downloading || _state.value is KokoroState.Loading) {
                return@withLock false
            }
            val wakeLock = (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PocketDJ:KokoroInstallWakeLock")
            wakeLock.acquire(10 * 60 * 1000L)

            val tempArchive = File(context.cacheDir, "kokoro_download.tar.bz2.part")
            try {
                _state.value = KokoroState.Downloading(0f, "Conectando con GitHub…")
                if (tempArchive.exists()) tempArchive.delete()

                val request = Request.Builder().url(MODEL_DOWNLOAD_URL).get().build()
                downloadClient.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("HTTP ${resp.code} al descargar Kokoro")
                    }
                    val body = resp.body ?: throw IllegalStateException("Respuesta vacía")
                    val total = body.contentLength()
                    var downloaded = 0L
                    var lastReported = 0L
                    body.byteStream().use { input ->
                        tempArchive.outputStream().use { output ->
                            val buf = ByteArray(128 * 1024)
                            var read = input.read(buf)
                            while (read >= 0) {
                                currentCoroutineContext().ensureActive()
                                output.write(buf, 0, read)
                                downloaded += read
                                if (downloaded - lastReported >= 1024L * 1024L || read == 0) {
                                    lastReported = downloaded
                                    val prog = if (total > 0L) {
                                        (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                    } else 0f
                                    val mb = downloaded / (1024L * 1024L)
                                    val totalMb = if (total > 0L) total / (1024L * 1024L) else 334L
                                    _state.value = KokoroState.Downloading(
                                        progress = prog * 0.55f,
                                        status = "Descargando voz ($mb / $totalMb MB)…",
                                    )
                                }
                                read = input.read(buf)
                            }
                        }
                    }
                }

                _state.value = KokoroState.Downloading(0.56f, "Iniciando descompresión (puede tardar 2-3 min)…")
                tempArchive.inputStream().use { extractTarBz2(it, baseProgress = 0.56f) }
                tempArchive.delete()

                val dir = findModelDir()
                    ?: throw IllegalStateException("No se encontró model.onnx tras descomprimir")
                loadModelLocked(dir)
            } catch (e: CancellationException) {
                if (tempArchive.exists()) tempArchive.delete()
                _state.value = if (isModelInstalled()) KokoroState.Ready else KokoroState.NotInstalled
                throw e
            } catch (t: Throwable) {
                if (tempArchive.exists()) tempArchive.delete()
                val msg = "${t.javaClass.simpleName}: ${t.message ?: "fallo en descarga"}"
                _state.value = KokoroState.Failed(msg)
                Log.e(TAG, "Fallo descargando/instalando Kokoro: $msg", t)
                false
            } finally {
                if (wakeLock.isHeld) wakeLock.release()
            }
        }
    }

    suspend fun importArchiveFromUri(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        initMutex.withLock {
            if (_state.value is KokoroState.Downloading || _state.value is KokoroState.Loading) {
                return@withLock false
            }
            val wakeLock = (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PocketDJ:KokoroImportWakeLock")
            wakeLock.acquire(10 * 60 * 1000L)

            try {
                _state.value = KokoroState.Downloading(0.05f, "Descomprimiendo archivo .tar.bz2…")
                val input = context.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("No se pudo abrir el archivo seleccionado")
                input.use { extractTarBz2(it, baseProgress = 0.05f) }

                val dir = findModelDir()
                    ?: throw IllegalStateException("El archivo no contiene kokoro-multi-lang-v1_0/model.onnx")
                loadModelLocked(dir)
            } catch (e: CancellationException) {
                _state.value = if (isModelInstalled()) KokoroState.Ready else KokoroState.NotInstalled
                throw e
            } catch (t: Throwable) {
                val msg = "${t.javaClass.simpleName}: ${t.message ?: "error al importar"}"
                _state.value = KokoroState.Failed(msg)
                Log.e(TAG, "Error importando archivo Kokoro: $msg", t)
                false
            } finally {
                if (wakeLock.isHeld) wakeLock.release()
            }
        }
    }

    suspend fun deleteModel() = withContext(Dispatchers.IO) {
        initMutex.withLock {
            installJob?.cancel()
            installJob = null
            stopSpeaking()
            offlineTts?.release()
            offlineTts = null
            File(context.filesDir, MODEL_ROOT_DIR).deleteRecursively()
            _state.value = KokoroState.NotInstalled
        }
    }

    private suspend fun extractTarBz2(rawInput: InputStream, baseProgress: Float = 0.56f) {
        val targetRoot = File(context.filesDir, MODEL_ROOT_DIR)
        if (targetRoot.exists()) targetRoot.deleteRecursively()
        targetRoot.mkdirs()
        val canonicalRoot = targetRoot.canonicalPath + File.separator

        val estimatedTotalBytes = 370f * 1024f * 1024f
        var extractedBytes = 0L
        var lastReportedBytes = 0L
        var entries = 0

        BufferedInputStream(rawInput, 256 * 1024).use { bis ->
            BZip2CompressorInputStream(bis, true).use { bzis ->
                TarArchiveInputStream(bzis).use { tis ->
                    var entry = tis.nextEntry
                    val buf = ByteArray(128 * 1024)
                    while (entry != null) {
                        currentCoroutineContext().ensureActive()
                        val outFile = File(targetRoot, entry.name)
                        if (!outFile.canonicalPath.startsWith(canonicalRoot)) {
                            throw SecurityException("Ruta inválida en archivo: ${entry.name}")
                        }
                        val displayName = entry.name.substringAfterLast('/').ifBlank { "archivos" }
                        if (entry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            outFile.outputStream().use { out ->
                                var read = tis.read(buf)
                                while (read >= 0) {
                                    currentCoroutineContext().ensureActive()
                                    out.write(buf, 0, read)
                                    extractedBytes += read
                                    if (extractedBytes - lastReportedBytes >= 2L * 1024L * 1024L) {
                                        lastReportedBytes = extractedBytes
                                        val mb = extractedBytes / (1024L * 1024L)
                                        val ratio = (extractedBytes.toFloat() / estimatedTotalBytes).coerceIn(0f, 1f)
                                        val prog = (baseProgress + ratio * (0.98f - baseProgress)).coerceIn(0f, 0.98f)
                                        _state.value = KokoroState.Downloading(
                                            progress = prog,
                                            status = "Extrayendo $displayName ($mb / ~370 MB)…",
                                        )
                                    }
                                    read = tis.read(buf)
                                }
                            }
                        }
                        entries++
                        if (entries % 40 == 0) {
                            val mb = extractedBytes / (1024L * 1024L)
                            val ratio = (extractedBytes.toFloat() / estimatedTotalBytes).coerceIn(0f, 1f)
                            val prog = (baseProgress + ratio * (0.98f - baseProgress)).coerceIn(0f, 0.98f)
                            _state.value = KokoroState.Downloading(
                                progress = prog,
                                status = "Extrayendo archivos ($entries · $mb MB)…",
                            )
                        }
                        entry = tis.nextEntry
                    }
                }
            }
        }
    }

    private data class SpeechChunk(
        val text: String,
        val pauseAfterMs: Int,
    )

    private data class SynthesizedChunk(
        val pcm: ShortArray,
        val sampleRate: Int,
        val pauseAfterMs: Int,
    )

    suspend fun speak(text: String, timeoutMs: Long): Boolean = speakMutex.withLock {
        val tts = offlineTts ?: return false
        val chunks = splitIntoChunks(text)
        if (chunks.isEmpty()) return true

        stopRequested.set(false)
        val wakeLock = (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PocketDJ:KokoroWakeLock")
        wakeLock.acquire(timeoutMs)

        try {
            withTimeout(timeoutMs) {
                withContext(Dispatchers.IO) {
                    val channel = Channel<SynthesizedChunk>(capacity = 2)
                    val producer = launch(Dispatchers.Default) {
                        try {
                            val currentSid = speakerId
                            val currentSpeed = speechRate.coerceIn(0.65f, 1.45f)
                            val applyWarmth = warmthEnabled
                            for (chunk in chunks) {
                                if (stopRequested.get()) break
                                val audio = tts.generate(
                                    text = chunk.text,
                                    sid = currentSid,
                                    speed = currentSpeed,
                                )
                                if (stopRequested.get()) break
                                if (audio.samples.isEmpty()) continue
                                val pcm = processAudioToPcm16(
                                    samples = audio.samples,
                                    sampleRate = audio.sampleRate,
                                    warmth = applyWarmth,
                                )
                                channel.send(
                                    SynthesizedChunk(
                                        pcm = pcm,
                                        sampleRate = audio.sampleRate,
                                        pauseAfterMs = chunk.pauseAfterMs,
                                    )
                                )
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (t: Throwable) {
                            Log.e(TAG, "Error sintetizando frase con Kokoro: ${t.message}", t)
                        } finally {
                            channel.close()
                        }
                    }

                    var track: AudioTrack? = null
                    var currentRate = 0
                    try {
                        for (item in channel) {
                            if (stopRequested.get()) break
                            if (track == null || currentRate != item.sampleRate) {
                                releaseTrack(track)
                                track = createAudioTrack(item.sampleRate)
                                currentRate = item.sampleRate
                                activeTrackRef.set(track)
                                track.play()
                            }
                            track.setVolume(volume.coerceIn(0f, 1f))
                            writePcmCancellable(track, item.pcm)
                            if (stopRequested.get()) break
                            if (item.pauseAfterMs > 0) {
                                val silenceSamples = (item.sampleRate * item.pauseAfterMs) / 1000
                                if (silenceSamples > 0) {
                                    writePcmCancellable(track, ShortArray(silenceSamples))
                                }
                            }
                        }
                    } finally {
                        producer.cancel()
                        activeTrackRef.set(null)
                        releaseTrack(track)
                    }
                    !stopRequested.get()
                }
            }
        } catch (_: TimeoutCancellationException) {
            stopSpeaking()
            Log.w(TAG, "Tiempo de espera agotado en Kokoro TTS (${timeoutMs / 1000}s)")
            true
        } finally {
            if (wakeLock.isHeld) wakeLock.release()
        }
    }

    private fun createAudioTrack(sampleRate: Int): AudioTrack {
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val bufferSize = maxOf(minBuf * 2, sampleRate / 2)
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bufferSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }

    private fun writePcmCancellable(track: AudioTrack, data: ShortArray) {
        var offset = 0
        val step = 2048
        while (offset < data.size && !stopRequested.get()) {
            val count = min(step, data.size - offset)
            val written = track.write(data, offset, count, AudioTrack.WRITE_BLOCKING)
            if (written <= 0) break
            offset += written
        }
    }

    private fun releaseTrack(track: AudioTrack?) {
        if (track == null) return
        runCatching {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                track.pause()
                track.flush()
            }
            track.stop()
        }
        runCatching { track.release() }
    }

    /**
     * Convierte muestras float (-1..1) a PCM16 aplicando opcionalmente
     * un realce suave en graves (~220 Hz) para dar profundidad de cabina FM
     * y un pequeño fade-in/out de 8 ms para evitar clics.
     */
    private fun processAudioToPcm16(
        samples: FloatArray,
        sampleRate: Int,
        warmth: Boolean,
    ): ShortArray {
        val out = ShortArray(samples.size)
        val fadeSamples = min((sampleRate * 8) / 1000, samples.size / 4)
        val alpha = 1f - exp((-2.0 * PI * 220.0 / sampleRate.toDouble()).toFloat())
        var lowState = 0f

        for (i in samples.indices) {
            var s = samples[i]
            if (!s.isFinite()) s = 0f

            if (warmth) {
                lowState += alpha * (s - lowState)
                // Realce sutil de graves (+22%) con limitador suave para no saturar
                s = tanh((s + 0.22f * lowState) * 0.92).toFloat()
            } else {
                s = s.coerceIn(-1f, 1f)
            }

            if (fadeSamples > 0) {
                if (i < fadeSamples) {
                    s *= (i.toFloat() / fadeSamples.toFloat())
                } else if (i >= samples.size - fadeSamples) {
                    s *= ((samples.size - 1 - i).toFloat() / fadeSamples.toFloat())
                }
            }

            out[i] = (s.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun splitIntoChunks(rawText: String): List<SpeechChunk> {
        val cleaned = rawText
            .replace(Regex("[*_#`~]+"), "")
            .replace("\r\n", "\n")
            .trim()
        if (cleaned.isEmpty()) return emptyList()

        val paragraphs = cleaned.split(Regex("\\n+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val result = mutableListOf<SpeechChunk>()
        paragraphs.forEachIndexed { pIdx, paragraph ->
            val sentences = paragraph.split(Regex("(?<=[.!?…])\\s+"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }

            sentences.forEachIndexed { sIdx, sentence ->
                val isLastSentence = sIdx == sentences.lastIndex
                val isLastParagraph = pIdx == paragraphs.lastIndex
                val pause = when {
                    !isLastSentence -> PAUSE_SENTENCE_MS
                    !isLastParagraph -> PAUSE_PARAGRAPH_MS
                    else -> 0
                }
                result.add(SpeechChunk(sentence, pause))
            }
        }
        return result
    }

    fun stopSpeaking() {
        stopRequested.set(true)
        activeTrackRef.getAndSet(null)?.let { track ->
            runCatching {
                track.pause()
                track.flush()
                track.stop()
            }
        }
    }

    fun shutdown() {
        stopSpeaking()
        offlineTts?.release()
        offlineTts = null
        if (_state.value is KokoroState.Ready) {
            _state.value = KokoroState.NotInstalled
        }
    }

    companion object {
        const val SPEAKER_DORA = 28
        const val SPEAKER_ALEX = 29

        val SPANISH_VOICES: List<Pair<Int, String>> = listOf(
            SPEAKER_ALEX to "Alex (Masculina)",
            SPEAKER_DORA to "Dora (Femenina)",
        )
    }
}