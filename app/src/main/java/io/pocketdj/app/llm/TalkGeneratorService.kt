package io.pocketdj.app.llm

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import io.pocketdj.app.music.MusicMeta
import io.pocketdj.app.radio.DjPersonality
import io.pocketdj.app.spotify.TrackInfo
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val TAG = "TalkGeneratorService"
private const val MODEL_ASSET_PATH = "gemma4e2b.litertlm"
private const val COPY_BUFFER_SIZE = 256 * 1024  // 256 KB
private const val STATION_NAME = "Pocket DJ"

sealed interface ModelState {
    data object Idle : ModelState
    data class Downloading(val progress: Float) : ModelState  // 0.0..1.0
    data object Loading : ModelState
    data object Ready : ModelState
    data object Failed : ModelState
}

open class TalkGeneratorService(private val context: Context) {

    private val generationMutex = Mutex()
    private val initMutex = Mutex()
    private val pendingGenerations = ConcurrentHashMap<String, CompletableDeferred<String>>()
    private val cloudClient = GeminiCloudClient(context)

    private val _isReadyFlow = MutableStateFlow(false)
    val isReadyFlow: StateFlow<Boolean> = _isReadyFlow.asStateFlow()

    private val _modelStateFlow = MutableStateFlow<ModelState>(ModelState.Idle)
    val modelStateFlow: StateFlow<ModelState> = _modelStateFlow.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _hasCloudApiKey = MutableStateFlow(false)
    val hasCloudApiKeyFlow: StateFlow<Boolean> = _hasCloudApiKey.asStateFlow()

    private val _cloudLastError = MutableStateFlow<String?>(null)
    val cloudLastError: StateFlow<String?> = _cloudLastError.asStateFlow()

    @Volatile private var localReady: Boolean = false
    @Volatile private var cloudEnabled: Boolean = false
    @Volatile private var cloudModel: String = GeminiCloudClient.DEFAULT_MODEL

    var isReady: Boolean = false
        private set(value) {
            field = value
            _isReadyFlow.value = value
        }

    @Volatile
    var personality: DjPersonality = DjPersonality.NEUTRAL

    private var engine: com.google.ai.edge.litertlm.Engine? = null

    init {
        val prefs = context.getSharedPreferences("radio_settings", Context.MODE_PRIVATE)
        cloudEnabled = prefs.getBoolean("cloud_llm_enabled", false)
        val savedModel = prefs.getString("cloud_llm_model", GeminiCloudClient.DEFAULT_MODEL)
        val validModels = GeminiCloudClient.MODEL_OPTIONS.map { it.first }.toSet()
        cloudModel = if (savedModel in validModels) savedModel!! else GeminiCloudClient.DEFAULT_MODEL
            ?: GeminiCloudClient.DEFAULT_MODEL
        _hasCloudApiKey.value = cloudClient.hasApiKey()
        refreshReadyState()
    }

    private fun refreshReadyState() {
        val cloudReady = cloudEnabled && _hasCloudApiKey.value
        isReady = localReady || cloudReady
    }

    fun updateCloudConfig(enabled: Boolean, model: String) {
        cloudEnabled = enabled
        cloudModel = model.trim().ifBlank { GeminiCloudClient.DEFAULT_MODEL }
        _hasCloudApiKey.value = cloudClient.hasApiKey()
        refreshReadyState()
    }

    fun saveCloudApiKey(apiKey: String) {
        cloudClient.saveApiKey(apiKey)
        _hasCloudApiKey.value = cloudClient.hasApiKey()
        _cloudLastError.value = null
        refreshReadyState()
    }

    fun clearCloudApiKey() {
        cloudClient.clearApiKey()
        _hasCloudApiKey.value = false
        _cloudLastError.value = null
        refreshReadyState()
    }

    fun getMaskedCloudApiKey(): String = cloudClient.getMaskedApiKey()

    suspend fun testCloudConnection(): Pair<Boolean, String> {
        return when (val res = cloudClient.testConnection(cloudModel)) {
            is GeminiCloudClient.CloudResult.Success -> {
                _cloudLastError.value = null
                true to "Conectado (${res.modelUsed} · ${res.elapsedMs} ms)"
            }
            is GeminiCloudClient.CloudResult.Error -> {
                _cloudLastError.value = res.message
                false to res.message
            }
        }
    }

    private fun createAndInitEngine(modelPath: String): com.google.ai.edge.litertlm.Engine {
        val cpuConfig = com.google.ai.edge.litertlm.EngineConfig(
            modelPath = modelPath,
            backend = com.google.ai.edge.litertlm.Backend.CPU(),
            cacheDir = context.cacheDir.absolutePath
        )
        return com.google.ai.edge.litertlm.Engine(cpuConfig).also { it.initialize() }
    }

    suspend fun initialize() = withContext(Dispatchers.IO) {
        initMutex.withLock {
            val current = _modelStateFlow.value
            if (current is ModelState.Ready || current is ModelState.Downloading || current is ModelState.Loading) return@withLock
            try {
                _lastError.value = null
                val modelFile = resolveModelFile()
                if (modelFile == null) {
                    val inFiles = java.io.File(context.filesDir, MODEL_ASSET_PATH)
                    _lastError.value = "No existe ${inFiles.name} en filesDir. Usa \"Importar gemma4e2b.litertlm\"."
                    _modelStateFlow.value = ModelState.Failed
                    Log.e(TAG, "No se encontró el archivo del modelo")
                    return@withLock
                }
                val sizeMb = modelFile.length() / (1024L * 1024L)
                _modelStateFlow.value = ModelState.Loading
                engine = createAndInitEngine(modelFile.absolutePath)
                localReady = true
                refreshReadyState()
                _lastError.value = null
                _modelStateFlow.value = ModelState.Ready
                Log.i(TAG, "Motor LiteRT-LM inicializado correctamente ($sizeMb MB)")
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                val sizeMb = runCatching {
                    java.io.File(context.filesDir, MODEL_ASSET_PATH).takeIf { it.exists() }?.length()?.div(1024L * 1024L)
                }.getOrNull()
                val sizeInfo = if (sizeMb != null) " | filesDir: $sizeMb MB" else " | sin archivo en filesDir"
                _lastError.value = "Al inicializar: ${t.javaClass.simpleName}: ${t.message ?: "sin detalle"}$sizeInfo"
                localReady = false
                refreshReadyState()
                _modelStateFlow.value = ModelState.Failed
                Log.e(TAG, "Error al inicializar LiteRT-LM: ${t.message}", t)
            }
        }
    }

    private fun resolveModelFile(): java.io.File? {
        val inFiles = java.io.File(context.filesDir, MODEL_ASSET_PATH)
        if (inFiles.exists()) {
            Log.i(TAG, "Modelo encontrado en filesDir")
            return inFiles
        }
        val inTmp = java.io.File("/data/local/tmp", MODEL_ASSET_PATH)
        if (inTmp.exists()) {
            Log.i(TAG, "Modelo encontrado en /data/local/tmp (depuración)")
            return inTmp
        }
        return runCatching {
            Log.i(TAG, "Copiando modelo desde assets hacia filesDir")
            copyWithProgress(inFiles)
            Log.i(TAG, "Copia completada")
            inFiles
        }.getOrElse { e ->
            Log.e(TAG, "Error al copiar desde assets: ${e.message}")
            null
        }
    }

    suspend fun retryInitialize() = withContext(Dispatchers.IO) {
        if (_modelStateFlow.value is ModelState.Downloading || _modelStateFlow.value is ModelState.Loading) return@withContext
        localReady = false
        refreshReadyState()
        _lastError.value = null
        _modelStateFlow.value = ModelState.Idle
        initialize()
    }

    suspend fun importModelFromUri(uri: Uri) = withContext(Dispatchers.IO) {
        initMutex.withLock {
            val current = _modelStateFlow.value
            if (current is ModelState.Downloading || current is ModelState.Loading) return@withLock
            val temp = java.io.File(context.filesDir, "$MODEL_ASSET_PATH.part")
            val dest = java.io.File(context.filesDir, MODEL_ASSET_PATH)
            var stage = "copiando archivo"
            var copied = 0L
            try {
                _lastError.value = null
                engine?.close()
                engine = null
                localReady = false
                refreshReadyState()

                val totalBytes = runCatching {
                    context.contentResolver.query(
                        uri,
                        arrayOf(OpenableColumns.SIZE),
                        null,
                        null,
                        null
                    )?.use { cursor ->
                        val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (idx >= 0 && cursor.moveToFirst() && !cursor.isNull(idx)) cursor.getLong(idx) else -1L
                    } ?: -1L
                }.getOrDefault(-1L)

                if (temp.exists()) temp.delete()
                _modelStateFlow.value = ModelState.Downloading(0f)

                val inputStream = context.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("No se pudo abrir el archivo seleccionado")

                inputStream.use { input ->
                    temp.outputStream().use { output ->
                        val buf = ByteArray(COPY_BUFFER_SIZE)
                        var read = input.read(buf)
                        while (read >= 0) {
                            output.write(buf, 0, read)
                            copied += read
                            if (totalBytes > 0L) {
                                _modelStateFlow.value = ModelState.Downloading(
                                    (copied.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                )
                            }
                            read = input.read(buf)
                        }
                    }
                }

                if (copied < 10L * 1024L * 1024L) {
                    throw IllegalArgumentException("Archivo demasiado pequeño (${copied / (1024L * 1024L)} MB)")
                }

                if (dest.exists()) dest.delete()
                if (!temp.renameTo(dest)) {
                    throw IllegalStateException("No se pudo guardar el modelo en filesDir")
                }

                stage = "inicializando motor LiteRT-LM"
                _modelStateFlow.value = ModelState.Loading
                engine = createAndInitEngine(dest.absolutePath)
                localReady = true
                refreshReadyState()
                _lastError.value = null
                _modelStateFlow.value = ModelState.Ready
                Log.i(TAG, "Modelo local importado e inicializado correctamente (${copied / (1024L * 1024L)} MB)")
            } catch (e: CancellationException) {
                if (temp.exists()) temp.delete()
                throw e
            } catch (t: Throwable) {
                if (temp.exists()) temp.delete()
                val copiedMb = copied / (1024L * 1024L)
                _lastError.value = "Error ($stage, $copiedMb MB): ${t.javaClass.simpleName}: ${t.message ?: "sin detalle"}"
                localReady = false
                refreshReadyState()
                _modelStateFlow.value = ModelState.Failed
                Log.e(TAG, "Error al importar el modelo local ($stage): ${t.message}", t)
            }
        }
    }

    private fun copyWithProgress(dest: java.io.File) {
        val totalBytes = runCatching {
            context.assets.openFd(MODEL_ASSET_PATH).use { it.length }
        }.getOrDefault(-1L)

        context.assets.open(MODEL_ASSET_PATH).use { input ->
            dest.outputStream().use { output ->
                val buf = ByteArray(COPY_BUFFER_SIZE)
                var copied = 0L
                var read = input.read(buf)
                while (read >= 0) {
                    output.write(buf, 0, read)
                    copied += read
                    if (totalBytes > 0) {
                        _modelStateFlow.value = ModelState.Downloading(copied.toFloat() / totalBytes)
                    }
                    read = input.read(buf)
                }
            }
        }
    }

    /**
     * Cascada híbrida:
     * 1) Gemini API en la nube (si está activa, hay clave y hay conexión)
     * 2) Modelo offline LiteRT-LM (si está cargado)
     * 3) null -> el llamador usa plantillas en español
     */
    private suspend fun generateRawText(prompt: String): String? {
        if (cloudEnabled && _hasCloudApiKey.value && cloudClient.isOnline()) {
            when (val cloudRes = cloudClient.generate(prompt = prompt, model = cloudModel)) {
                is GeminiCloudClient.CloudResult.Success -> {
                    _cloudLastError.value = null
                    Log.d(TAG, "Respuesta nube ($cloudModel) en ${cloudRes.elapsedMs} ms")
                    return cloudRes.text
                }
                is GeminiCloudClient.CloudResult.Error -> {
                    _cloudLastError.value = cloudRes.message
                    Log.w(TAG, "Gemini nube falló (${cloudRes.message}), intentando motor offline")
                }
            }
        }

        val currentEngine = engine
        if (localReady && currentEngine != null) {
            val conv = try {
                currentEngine.createConversation()
            } catch (e: Exception) {
                Log.w(TAG, "Error en createConversation offline: ${e.message}")
                return null
            }
            return try {
                extractText(conv.sendMessage(prompt))
            } catch (e: Exception) {
                Log.w(TAG, "Error generando texto offline: ${e.message}")
                null
            } finally {
                runCatching { conv.close() }
            }
        }

        return null
    }

    suspend fun generateTalkDeduped(
        key: String,
        nextTrack: TrackInfo,
        meta: MusicMeta? = null,
        richContext: String? = null,
        musicYearInfo: io.pocketdj.app.radio.MusicYearInfo? = null,
    ): String {
        pendingGenerations[key]?.let { return it.await() }

        val deferred = CompletableDeferred<String>()
        val existing = pendingGenerations.putIfAbsent(key, deferred)
        if (existing != null) return existing.await()

        return try {
            val result = generateTalk(nextTrack, meta, richContext, musicYearInfo)
            deferred.complete(result)
            result
        } catch (e: Exception) {
            deferred.completeExceptionally(e)
            throw e
        } finally {
            pendingGenerations.remove(key, deferred)
        }
    }

    open suspend fun generateTalk(
        nextTrack: TrackInfo,
        meta: MusicMeta? = null,
        richContext: String? = null,
        musicYearInfo: io.pocketdj.app.radio.MusicYearInfo? = null,
    ): String = withContext(Dispatchers.Default) {
        generationMutex.withLock {
            val isAnniversary = musicYearInfo != null

            if (!isReady) {
                val fallback = if (isAnniversary) buildAnniversaryFallbackTalk(nextTrack, meta)
                else buildFallbackTalk(nextTrack, meta)
                Log.d(TAG, "LLM no listo: usando respaldo: $fallback")
                return@withLock fallback
            }

            val prompt = if (richContext != null) {
                buildPrompt(nextTrack, meta, richContext)
            } else {
                buildMetadataOnlyPrompt(nextTrack, meta)
            }

            Log.d(TAG, "Prompt de canción: $prompt")
            val raw = generateRawText(prompt)
            val llmText = raw?.let { cleanForTts(it) }?.takeIf { it.isNotBlank() }
            if (llmText != null) {
                val talk = if (isAnniversary) llmText else appendDjTail(llmText)
                Log.d(TAG, "LLM generado: $talk")
                talk
            } else {
                Log.w(TAG, "Sin respuesta del LLM: usando respaldo")
                if (isAnniversary) buildAnniversaryFallbackTalk(nextTrack, meta)
                else buildFallbackTalk(nextTrack, meta)
            }
        }
    }

    suspend fun generateFunFact(
        track: TrackInfo,
        richContext: String? = null,
    ): String = withContext(Dispatchers.Default) {
        generationMutex.withLock {
            if (!isReady) {
                return@withLock "Activa Gemini API en Ajustes para escuchar datos curiosos de ${track.title}."
            }
            val prompt = buildFunFactPrompt(track, richContext)
            Log.d(TAG, "Prompt de dato curioso: $prompt")
            val raw = generateRawText(prompt)
            val llmText = raw?.let { cleanForTts(it) }?.takeIf { it.isNotBlank() }
            if (llmText != null) {
                Log.d(TAG, "Dato curioso generado: $llmText")
                llmText
            } else {
                Log.w(TAG, "Sin respuesta del LLM para dato curioso")
                "No pude obtener un dato curioso de ${track.title} en este momento. Revisa tu conexión con Gemini en Ajustes."
            }
        }
    }

    private fun buildAnniversaryFallbackTalk(track: TrackInfo, meta: MusicMeta? = null): String {
        val releaseYear = meta?.releaseYear ?: track.releaseYear
            ?: return listOf(
                "A continuación, ${track.title}, de ${track.artist}.",
                "Seguimos con ${track.title}, de ${track.artist}.",
                "Ahora vamos con ${track.artist} y ${track.title}.",
            ).random()
        return listOf(
            "A continuación, un tema de $releaseYear: ${track.title}, de ${track.artist}.",
            "Seguimos con ${track.artist} y ${track.title}, publicada en $releaseYear.",
            "Viajamos a $releaseYear con ${track.title}, de ${track.artist}.",
            "Ahora vamos con ${track.title}, de ${track.artist}, un lanzamiento de $releaseYear.",
        ).random()
    }

    private fun buildFallbackTalk(track: TrackInfo, meta: MusicMeta? = null): String {
        val basic = listOf(
            "A continuación, ${track.title}, de ${track.artist}.",
            "Seguimos con ${track.title}, de ${track.artist}.",
            "Ahora vamos con ${track.artist} y su tema ${track.title}.",
            "Turno para ${track.title}, en voz de ${track.artist}.",
            "Seguimos en sintonía con ${track.title}, de ${track.artist}.",
        )
        val hasAlbum = !track.album.isNullOrBlank()
        val withAlbumType = when (track.albumType) {
            "album" -> if (hasAlbum) listOf(
                "Del álbum ${track.album}, seguimos con ${track.title}, de ${track.artist}.",
                "Ahora vamos con ${track.artist} y ${track.title}, parte del disco ${track.album}.",
            ) else emptyList()
            "single" -> listOf(
                "Seguimos con el sencillo ${track.title}, de ${track.artist}.",
                "A continuación, ${track.artist} presenta su sencillo ${track.title}.",
            )
            else -> emptyList()
        }
        val releaseYear = meta?.releaseYear ?: track.releaseYear
        val withYear = if (releaseYear != null) listOf(
            "Desde $releaseYear, llega ${track.title}, de ${track.artist}.",
            "Seguimos con ${track.artist} y ${track.title}, lanzada en $releaseYear.",
            "Ahora suena un tema de $releaseYear: ${track.title}, de ${track.artist}.",
        ) else emptyList()
        val withYearAndAlbumType = if (releaseYear != null) when (track.albumType) {
            "album" -> if (hasAlbum) listOf(
                "Del álbum ${track.album}, publicado en $releaseYear, escuchamos ${track.title}, de ${track.artist}."
            ) else emptyList()
            "single" -> listOf(
                "Seguimos con el sencillo de $releaseYear, ${track.title}, de ${track.artist}."
            )
            else -> emptyList()
        } else emptyList()
        val recentLabel = recentReleaseLabel(track.releaseDate)
        val withRecentRelease = if (recentLabel != null) listOf(
            "Vamos con algo reciente, de $recentLabel: ${track.title}, de ${track.artist}.",
            "Seguimos con un estreno de $recentLabel: ${track.artist} con ${track.title}.",
        ) else emptyList()

        val chosen = if (withRecentRelease.isNotEmpty()) {
            (withRecentRelease + withYearAndAlbumType + withAlbumType + basic).random()
        } else {
            (withYearAndAlbumType + withYear + withAlbumType + basic).random()
        }
        return appendDjTail(chosen)
    }

    private fun recentReleaseLabel(releaseDate: String?): String? {
        if (releaseDate == null) return null
        val parts = releaseDate.split("-")
        val year = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val month = parts.getOrNull(1)?.toIntOrNull()
        val today = java.time.LocalDate.now()
        val isRecent = if (month != null) {
            val day = parts.getOrNull(2)?.toIntOrNull() ?: 1
            val releaseLocalDate = runCatching { java.time.LocalDate.of(year, month, day) }.getOrNull() ?: return null
            year == today.year || !releaseLocalDate.isBefore(today.minusMonths(6))
        } else {
            year == today.year
        }
        if (!isRecent) return null
        return if (month != null) "${monthName(month)} de $year" else "$year"
    }

    internal fun appendDjTail(text: String): String {
        val clean = text.trim()
        if (clean.isEmpty()) return randomDjTail()
        if (kotlin.random.Random.nextFloat() < 0.35f) return clean
        return "$clean ${randomDjTail()}"
    }

    internal fun randomDjTail(): String = listOf(
        "Disfrútenla.",
        "Escuchemos.",
        "Aquí la tienen.",
        "Quédate en sintonía.",
        "Vamos con ella.",
        "Súbele un poco.",
    ).random()

    private fun extractText(result: Any?): String? {
        if (result == null) return null
        if (result is String) return result.takeIf { it.isNotBlank() }
        return try {
            val field = result.javaClass.getDeclaredField("contents")
            field.isAccessible = true
            field.get(result)?.toString()?.takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            Log.w(TAG, "Error en extractText: ${e.message}")
            null
        }
    }

    private fun stripEmojis(input: String): String {
        val sb = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val cp = input.codePointAt(i)
            val charCount = Character.charCount(cp)
            val isEmoji = cp in 0x1F300..0x1FAFF ||
                cp in 0x2600..0x27BF ||
                cp == 0xFE0F || cp == 0x200D || cp == 0x20E3
            if (!isEmoji) sb.appendCodePoint(cp)
            i += charCount
        }
        return sb.toString()
    }

    private fun cleanForTts(text: String): String {
        return stripEmojis(text)
            .replace(Regex("https?://\\S+"), "")
            .replace(
                Regex(
                    "\\([^)]*(?:música|bgm|sonido|pausa|fade|efecto|risas|suspira|tono|voz)[^)]*\\)",
                    RegexOption.IGNORE_CASE
                ),
                ""
            )
            .replace(Regex("\\[[^\\]]*\\]"), "")
            .replace(Regex("(?<=\\s)&(?=\\s)"), "y")
            .replace(Regex("[*_#`~]+"), "")
            .replace("---", "")
            .replace("—", ", ")
            .replace("–", ", ")
            .replace("...", "…")
            .replace(Regex("\\s+([.,!?;:])"), "$1")
            .replace(Regex("([,;:])([^\\s\\d])"), "$1 $2")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    // ── FreeTalk ─────────────────────────────────────────────────────

    data class FreeTalkContext(
        val weekday: String,
        val month: Int,
        val day: Int,
        val season: String,
        val hour: Int,
        val recentArtists: List<String>,
        val recentGenres: List<String> = emptyList(),
        val selectedTheme: io.pocketdj.app.radio.FreeTalkTheme,
        val selectedAngle: String? = null,
        val material: String? = null,
        val artistContext: String? = null,
        val artistName: String? = null,
        val mentionDate: Boolean = true,
        val recentTalkSnippets: List<String> = emptyList(),
    )

    data class FreeTalkResult(
        val theme: String,
        val angle: String? = null,
        val text: String,
        val mentionedDate: Boolean = false,
    )

    suspend fun generateFreeTalk(ctx: FreeTalkContext): FreeTalkResult =
        withContext(Dispatchers.Default) {
            generationMutex.withLock {
                if (!isReady) {
                    Log.d(TAG, "FreeTalk: LLM no listo → respaldo")
                    return@withLock buildFreeTalkFallback(ctx)
                }

                val prompt = buildFreeTalkPrompt(ctx)
                Log.d(TAG, "FreeTalk prompt: $prompt")
                val raw = generateRawText(prompt)
                if (raw != null) {
                    parseFreeTalkResult(raw, ctx).also {
                        Log.d(TAG, "FreeTalk generado: theme=${it.theme}, angle=${it.angle}")
                    }
                } else {
                    Log.w(TAG, "FreeTalk: sin salida del LLM → respaldo")
                    buildFreeTalkFallback(ctx)
                }
            }
        }

    private fun buildFreeTalkPrompt(ctx: FreeTalkContext): String = when {
        ctx.selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.ANNIVERSARY && ctx.material != null ->
            buildAnniversaryPrompt(ctx)
        ctx.selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.MUSIC_RADIO && ctx.material != null ->
            buildMusicRadioPrompt(ctx)
        else -> buildDefaultFreeTalkPrompt(ctx)
    }

    private fun buildAnniversaryPrompt(ctx: FreeTalkContext): String {
        val dedupeRules = ctx.recentTalkSnippets.take(3)
            .joinToString("") { "\n- No empieces con \"$it\"" }
        return """
Eres el locutor de cabina FM de "$STATION_NAME". Habla en español natural y cercano para el segmento "Un día como hoy".

Hoy es ${ctx.weekday}, ${ctx.day} de ${monthName(ctx.month)} (${ctx.season}), ${naturalHourPhrase(ctx.hour)}.

Estructura:
1. Menciona la fecha de forma natural y comenta brevemente 2 o 3 hechos del día.
2. Elige el más interesante y cuéntalo con un poco más de detalle.
3. Cierra con una frase breve y humana antes de volver a la música.

Información del día:
${ctx.material}

Reglas estrictas:
- Responde ÚNICAMENTE en español. Si la referencia viene en otro idioma, adáptala con naturalidad.
- Escribe un párrafo continuo de 85 a 125 palabras, con oraciones cortas y comas naturales para leerse en voz alta.
- Estilo del locutor: ${personality.promptStyle}
- Evita muletillas robóticas ("sin duda", "cabe destacar", "es importante mencionar", "en conclusión"), saludos de asistente, acotaciones, emojis y asteriscos.
- No inventes hechos fuera de la información dada.$dedupeRules
        """.trimIndent()
    }

    private fun buildMusicRadioPrompt(ctx: FreeTalkContext): String {
        val dedupeRules = ctx.recentTalkSnippets.take(3)
            .joinToString("") { "\n- No empieces con \"$it\"" }
        val step3 = if (ctx.selectedAngle != null)
            "3. Elige una canción o artista del listado y haz un comentario breve desde el enfoque: ${ctx.selectedAngle}."
        else
            "3. Elige una canción o artista del listado y haz un breve comentario espontáneo."
        return """
Eres el locutor de cabina FM de "$STATION_NAME". Presenta el top musical del momento en español natural y ágil.

Hoy es ${ctx.weekday}, ${ctx.day} de ${monthName(ctx.month)}, ${naturalHourPhrase(ctx.hour)}.

Estructura:
1. Presenta el conteo de forma natural.
2. Menciona las posiciones del 1 al 5 en orden.
$step3

Información del ranking:
${ctx.material}

Reglas estrictas:
- Responde ÚNICAMENTE en español.
- Escribe un párrafo continuo de 85 a 125 palabras, con ritmo ágil y oraciones cortas para lectura en voz alta.
- Estilo del locutor: ${personality.promptStyle}
- Usa exactamente los nombres de canciones y artistas del listado; no inventes datos extra.
- Sin viñetas, acotaciones, emojis, asteriscos ni frases típicas de asistente.$dedupeRules
        """.trimIndent()
    }

    private fun buildDefaultFreeTalkPrompt(ctx: FreeTalkContext): String {
        val hasMaterial = ctx.material != null ||
            (ctx.selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.ARTIST && ctx.artistContext != null) ||
            (ctx.selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.MUSIC_MEMORY && ctx.artistContext != null) ||
            (ctx.selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.GENRE && ctx.recentGenres.isNotEmpty()) ||
            (ctx.selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.PLAYLIST_CURATION &&
                (ctx.recentArtists.isNotEmpty() || ctx.recentGenres.isNotEmpty()))
        val lengthTarget = if (hasMaterial) "80 a 120 palabras" else "45 a 70 palabras"

        val dateLine = if (ctx.mentionDate) {
            "Hoy es ${ctx.weekday}, ${ctx.day} de ${monthName(ctx.month)} (${ctx.season}), ${naturalHourPhrase(ctx.hour)}."
        } else {
            "Es ${ctx.weekday} (${ctx.season}), ${naturalHourPhrase(ctx.hour)}."
        }

        val themeSection = buildString {
            append("Tema: ${themeDisplayName(ctx.selectedTheme)}")
            ctx.selectedAngle?.let {
                append("\nEnfoque principal: $it")
            }
        }

        val materialSection = buildString {
            ctx.material?.let { append("\n\nInformación de referencia:\n$it") }
            if (ctx.selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.ARTIST && ctx.artistContext != null) {
                append("\n\nReferencia del artista:\n${ctx.artistContext}")
                if (ctx.artistName != null) {
                    append("\nMenciona a \"${ctx.artistName}\" e incluye 1 o 2 datos reales de la referencia sin inventar biografía.")
                }
            }
            if (ctx.selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.GENRE && ctx.recentGenres.isNotEmpty()) {
                append("\n\nGéneros escuchados recientemente: ${ctx.recentGenres.joinToString(", ")}")
            }
            if (ctx.selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.PLAYLIST_CURATION) {
                if (ctx.recentArtists.isNotEmpty()) {
                    append("\n\nArtistas recientes: ${ctx.recentArtists.take(5).joinToString(", ")}")
                }
                if (ctx.recentGenres.isNotEmpty()) {
                    append("\nGéneros recientes: ${ctx.recentGenres.take(5).joinToString(", ")}")
                }
            }
            if (ctx.selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.MUSIC_MEMORY && ctx.artistContext != null) {
                append("\n\nReferencia del artista:\n${ctx.artistContext}")
                if (ctx.artistName != null) {
                    append("\nMenciona a \"${ctx.artistName}\" y conecta un dato real con una breve anécdota o recuerdo musical.")
                }
            }
        }

        val noArtistRule = when (ctx.selectedTheme) {
            io.pocketdj.app.radio.FreeTalkTheme.ARTIST,
            io.pocketdj.app.radio.FreeTalkTheme.MUSIC_RADIO,
            io.pocketdj.app.radio.FreeTalkTheme.MUSIC_MEMORY,
            io.pocketdj.app.radio.FreeTalkTheme.PLAYLIST_CURATION -> ""
            else -> "\n- No menciones canciones ni artistas específicos."
        }
        val noDateRule = if (!ctx.mentionDate) "\n- No digas la fecha exacta de hoy." else ""
        val dedupeRules = ctx.recentTalkSnippets.take(3)
            .joinToString("") { "\n- No empieces con \"$it\"" }

        return """
Eres el locutor de cabina FM de "$STATION_NAME". Habla como una persona real en radio, con tono cercano y natural en español.

$dateLine
$themeSection$materialSection

Reglas estrictas:
- Responde ÚNICAMENTE en español.
- Escribe un párrafo continuo de $lengthTarget, con oraciones cortas (una idea por frase) y comas naturales para respirar al leer en voz alta.
- Entra directo al tema, sin decir "Claro", "Hoy vamos a hablar de..." ni frases robóticas como "sin duda", "cabe destacar" o "en conclusión".
- No incluyas acotaciones, paréntesis, emojis ni asteriscos.
- Estilo del locutor: ${personality.promptStyle}$noArtistRule$noDateRule$dedupeRules
        """.trimIndent()
    }

    private fun parseFreeTalkResult(raw: String, ctx: FreeTalkContext): FreeTalkResult {
        val cleaned = cleanForTts(raw).ifBlank { buildFreeTalkFallback(ctx).text }
        return FreeTalkResult(
            theme = ctx.selectedTheme.name,
            angle = ctx.selectedAngle,
            text = cleaned,
            mentionedDate = ctx.mentionDate,
        )
    }

    private fun buildFreeTalkFallback(ctx: FreeTalkContext): FreeTalkResult {
        val theme = ctx.selectedTheme.name
        val moment = naturalHourPhrase(ctx.hour)
        val texts = listOf(
            "Seguimos acompañándote en $STATION_NAME, $moment. Buen rato para bajar el ritmo y dejar correr la música.",
            "Gracias por seguir en sintonía con $STATION_NAME. Vamos a continuar con más canciones para acompañarte.",
            "Hacemos una breve pausa entre temas aquí en $STATION_NAME. Quédate con nosotros, la selección sigue.",
            "Así se escucha este ${ctx.weekday} en $STATION_NAME. Ponte cómodo que enseguida seguimos con más música.",
        )
        return FreeTalkResult(
            theme = theme,
            angle = ctx.selectedAngle,
            text = texts.random(),
            mentionedDate = ctx.mentionDate
        )
    }

    suspend fun generateNewsBulletin(headlines: List<String>): List<String> =
        withContext(Dispatchers.Default) {
            generationMutex.withLock {
                if (!isReady) {
                    return@withLock applyNewsPrefix(headlines)
                }
                val prompt = buildString {
                    appendLine("Reescribe los siguientes ${headlines.size} titulares de noticias en español, con tono claro, breve y natural de locutor de radio.")
                    appendLine("Reglas:")
                    appendLine("- Devuelve exactamente ${headlines.size} líneas, una por cada titular.")
                    appendLine("- Cada línea debe ser una sola oración corta en español, sin numeración, sin viñetas, sin emojis y sin saludos.")
                    appendLine("- No inventes datos ni agregues opiniones.")
                    appendLine()
                    headlines.forEachIndexed { i, title -> appendLine("${i + 1}. $title") }
                }
                val raw = generateRawText(prompt)
                val lines = raw?.trim()
                    ?.lines()
                    ?.map { cleanForTts(it.replace(Regex("^\\d+[.)\\s-]+"), "")) }
                    ?.filter { it.isNotEmpty() }
                    ?.take(headlines.size)
                    ?: emptyList()
                if (lines.size == headlines.size) applyNewsPrefix(lines)
                else applyNewsPrefix(headlines)
            }
        }

    private fun applyNewsPrefix(items: List<String>): List<String> =
        items.mapIndexed { i, raw ->
            val text = cleanForTts(raw)
            when {
                items.size == 1 -> listOf(
                    "En las noticias de hoy: $text",
                    "Te cuento una noticia breve: $text",
                ).random()
                i == 0 -> listOf(
                    "Abrimos las noticias. $text",
                    "Primera noticia. $text",
                ).random()
                i == items.size - 1 -> listOf(
                    "Y para cerrar el bloque, $text",
                    "Antes de volver a la música, $text",
                ).random()
                else -> listOf(
                    "En otra información, $text",
                    "Por otro lado, $text",
                ).random()
            }
        }

    fun close() {
        engine?.close()
        engine = null
        localReady = false
        refreshReadyState()
    }

    private fun buildFunFactPrompt(track: TrackInfo, richContext: String?): String {
        val contextBlock = if (!richContext.isNullOrBlank()) {
            "\nInformación de referencia disponible:\n$richContext\n"
        } else {
            "\nNo hubo ficha local: usa un dato real y verificable que conozcas con seguridad sobre esta canción o sobre ${track.artist} (historia de grabación, inspiración, álbum, influencia o dato llamativo). Si no conoces una anécdota de la canción, da un dato curioso real sobre el artista sin inventar fechas ni premios.\n"
        }
        val albumLine = track.album?.takeIf { it.isNotBlank() }?.let { "Álbum: $it\n" }.orEmpty()
        val yearLine = track.releaseYear?.let { "Año: $it\n" }.orEmpty()

        return """
Eres el locutor de cabina FM de "$STATION_NAME". El oyente acaba de pulsar el botón "Dato curioso" mientras la canción YA está sonando.

Canción: ${track.title}
Artista: ${track.artist}
$albumLine$yearLine$contextBlock
Objetivo:
- Cuenta UN dato curioso concreto e interesante sobre esta canción o sobre ${track.artist}.
- NO digas "A continuación" ni presentes la canción como si fuera a empezar: entra directo al dato curioso.

Personalidad OBLIGATORIA (que se note claramente en la forma de hablar):
${personality.promptStyle}

Reglas estrictas:
- Responde ÚNICAMENTE en español natural para leerse en voz alta.
- Entre 2 y 3 oraciones cortas (35 a 65 palabras en total).
- Sin emojis, sin asteriscos, sin paréntesis ni acotaciones.
        """.trimIndent()
    }

    private fun buildPrompt(track: TrackInfo, meta: MusicMeta?, richContext: String): String {
        val artistLine = buildString {
            append("Artista: ${track.artist}")
            val country = meta?.artistCountry?.let { countryName(it) }?.takeIf { it.isNotEmpty() }
            if (country != null) append(" (de $country)")
        }
        return """
Eres el locutor de cabina FM de "$STATION_NAME". Presenta la siguiente canción en español en 1 o 2 oraciones cortas.

Canción: ${track.title}
$artistLine

Información de referencia:
$richContext

Personalidad OBLIGATORIA (aplícala de forma muy notoria):
${personality.promptStyle}

Reglas estrictas:
- Responde ÚNICAMENTE en español. Si la referencia está en otro idioma, adáptala con naturalidad.
- Menciona el nombre de la canción y del artista, más 1 dato objetivo tomado de la referencia.
- Prioriza: 1) cine/series/anuncios, 2) curiosidad de grabación, 3) colaboradores o productor, 4) año o álbum.
- Usa tono oral de radio, sin frases artificiales ("sin duda", "cabe destacar", "imperdible"), sin emojis, sin paréntesis y sin asteriscos.
- Termina con punto final, sin agregar despedidas como "Disfrútenla".
        """.trimIndent()
    }

    private fun buildMetadataOnlyPrompt(track: TrackInfo, meta: MusicMeta?): String {
        val details = buildString {
            appendLine("Canción: ${track.title}")
            append("Artista: ${track.artist}")
            val country = meta?.artistCountry?.let { countryName(it) }?.takeIf { it.isNotEmpty() }
            if (country != null) append(" (de $country)")
            appendLine()
            val album = track.album?.takeIf { it.isNotBlank() }
            if (album != null) appendLine("Álbum: $album")
            val year = meta?.releaseYear ?: track.releaseYear
            if (year != null) appendLine("Año: $year")
            val tags = meta?.tags?.take(3)?.joinToString(", ")?.takeIf { it.isNotBlank() }
            if (tags != null) appendLine("Estilo: $tags")
        }
        return """
Eres el locutor de cabina FM de "$STATION_NAME". Presenta la siguiente canción en español en máximo 2 oraciones cortas.

$details
Personalidad OBLIGATORIA (que se note claramente en tu comentario):
${personality.promptStyle}

Reglas estrictas:
- Responde ÚNICAMENTE en español.
- Menciona el nombre de la canción y del artista.
- No inventes fechas, premios ni películas que no estén arriba.
- Sin emojis, sin asteriscos, sin acotaciones y sin despedidas como "Disfrútenla".
        """.trimIndent()
    }

    private fun monthName(month: Int): String = listOf(
        "enero", "febrero", "marzo", "abril", "mayo", "junio",
        "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre"
    ).getOrElse(month - 1) { "mes $month" }

    private fun naturalHourPhrase(hour: Int): String = when (hour) {
        in 0..4 -> "en plena madrugada"
        5 -> "cerca de las cinco de la mañana"
        6 -> "cerca de las seis de la mañana"
        7 -> "alrededor de las siete de la mañana"
        8 -> "alrededor de las ocho de la mañana"
        9 -> "alrededor de las nueve de la mañana"
        10 -> "alrededor de las diez de la mañana"
        11 -> "cerca de las once de la mañana"
        12 -> "cerca del mediodía"
        13 -> "alrededor de la una de la tarde"
        14 -> "alrededor de las dos de la tarde"
        15 -> "alrededor de las tres de la tarde"
        16 -> "alrededor de las cuatro de la tarde"
        17 -> "alrededor de las cinco de la tarde"
        18 -> "alrededor de las seis de la tarde"
        19 -> "alrededor de las siete de la noche"
        20 -> "alrededor de las ocho de la noche"
        21 -> "alrededor de las nueve de la noche"
        22 -> "alrededor de las diez de la noche"
        23 -> "alrededor de las once de la noche"
        else -> "en este momento"
    }

    private fun themeDisplayName(theme: io.pocketdj.app.radio.FreeTalkTheme): String =
        when (theme.name) {
            "DAILY_LIFE" -> "vida diaria"
            "SEASON" -> "clima y temporada"
            "FOOD" -> "comida y antojos"
            "TIME_OF_DAY" -> "el momento del día"
            "WEATHER_MOOD" -> "cómo se siente el clima"
            "HABIT" -> "hábitos y rutinas"
            "MUSIC_RADIO" -> "música y radio"
            "ARTIST" -> "un artista"
            "GENRE" -> "géneros musicales"
            "MUSIC_MEMORY" -> "recuerdos musicales"
            "PLAYLIST_CURATION" -> "selección musical"
            "SOLAR_TERMS" -> "cambio de temporada"
            "ANNIVERSARY" -> "efemérides del día"
            else -> theme.name.replace('_', ' ').lowercase()
        }

    private fun countryName(code: String): String = when (code.uppercase()) {
        "US" -> "Estados Unidos"
        "GB" -> "Reino Unido"
        "JP" -> "Japón"
        "MX" -> "México"
        "ES" -> "España"
        "AR" -> "Argentina"
        "CO" -> "Colombia"
        "CL" -> "Chile"
        "PE" -> "Perú"
        "PR" -> "Puerto Rico"
        "SE" -> "Suecia"
        "AU" -> "Australia"
        "CA" -> "Canadá"
        "DE" -> "Alemania"
        "FR" -> "Francia"
        "IE" -> "Irlanda"
        "NO" -> "Noruega"
        "KR" -> "Corea del Sur"
        "NZ" -> "Nueva Zelanda"
        "IT" -> "Italia"
        "NL" -> "Países Bajos"
        "DK" -> "Dinamarca"
        "FI" -> "Finlandia"
        "BR" -> "Brasil"
        "NG" -> "Nigeria"
        "JM" -> "Jamaica"
        "XW" -> ""
        else -> code
    }
}