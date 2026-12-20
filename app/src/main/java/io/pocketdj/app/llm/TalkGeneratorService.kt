package io.pocketdj.app.llm

import android.content.Context
import android.util.Log
import io.pocketdj.app.music.MusicMeta
import io.pocketdj.app.radio.DjPersonality
import io.pocketdj.app.spotify.TrackInfo
import java.util.concurrent.ConcurrentHashMap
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

    private val _isReadyFlow = MutableStateFlow(false)
    val isReadyFlow: StateFlow<Boolean> = _isReadyFlow.asStateFlow()

    private val _modelStateFlow = MutableStateFlow<ModelState>(ModelState.Idle)
    val modelStateFlow: StateFlow<ModelState> = _modelStateFlow.asStateFlow()

    var isReady: Boolean = false
        private set(value) {
            field = value
            _isReadyFlow.value = value
        }

    @Volatile
    var personality: DjPersonality = DjPersonality.NEUTRAL

    private var engine: com.google.ai.edge.litertlm.Engine? = null

    suspend fun initialize() = withContext(Dispatchers.IO) {
        initMutex.withLock {
            val current = _modelStateFlow.value
            if (current is ModelState.Ready || current is ModelState.Downloading || current is ModelState.Loading) return@withLock
            try {
                val modelFile = resolveModelFile()
                if (modelFile == null) {
                    _modelStateFlow.value = ModelState.Failed
                    Log.e(TAG, "No se encontró el archivo del modelo")
                    return@withLock
                }
                _modelStateFlow.value = ModelState.Loading
                val engineConfig = com.google.ai.edge.litertlm.EngineConfig(
                    modelPath = modelFile.absolutePath,
                    backend = com.google.ai.edge.litertlm.Backend.CPU()
                )
                engine = com.google.ai.edge.litertlm.Engine(engineConfig)
                engine?.initialize()
                isReady = true
                _modelStateFlow.value = ModelState.Ready
                Log.i(TAG, "Motor LiteRT-LM inicializado correctamente")
            } catch (e: Exception) {
                _modelStateFlow.value = ModelState.Failed
                Log.e(TAG, "Error al inicializar LiteRT-LM: ${e.message}", e)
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
        val modelFile = java.io.File(context.filesDir, MODEL_ASSET_PATH)
        if (modelFile.exists()) modelFile.delete()
        isReady = false
        _modelStateFlow.value = ModelState.Idle
        initialize()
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

            if (richContext == null) {
                val fallback = if (isAnniversary) buildAnniversaryFallbackTalk(nextTrack, meta)
                else buildFallbackTalk(nextTrack, meta)
                Log.d(TAG, "Sin contexto extra: usando respaldo: $fallback")
                return@withLock fallback
            }

            val currentEngine = engine
            if (!isReady || currentEngine == null) {
                val fallback = if (isAnniversary) buildAnniversaryFallbackTalk(nextTrack, meta)
                else buildFallbackTalk(nextTrack, meta)
                Log.d(TAG, "LLM no listo: usando respaldo: $fallback")
                return@withLock fallback
            }

            val conv = try {
                currentEngine.createConversation()
            } catch (e: Exception) {
                Log.w(TAG, "Error en createConversation: ${e.message} → usando respaldo")
                return@withLock if (isAnniversary) buildAnniversaryFallbackTalk(nextTrack, meta)
                else buildFallbackTalk(nextTrack, meta)
            }

            val prompt = buildPrompt(nextTrack, meta, richContext)
            Log.d(TAG, "Prompt de canción: $prompt")
            val result = try {
                conv.sendMessage(prompt)
            } finally {
                runCatching { conv.close() }
            }
            val llmText = extractText(result)?.let { cleanForTts(it) }?.takeIf { it.isNotBlank() }
            if (llmText != null) {
                val talk = if (isAnniversary) llmText else appendDjTail(llmText)
                Log.d(TAG, "LLM generado: $talk")
                talk
            } else {
                Log.w(TAG, "Error en generación LLM: usando respaldo")
                if (isAnniversary) buildAnniversaryFallbackTalk(nextTrack, meta)
                else buildFallbackTalk(nextTrack, meta)
            }
        }
    }

    private fun buildAnniversaryFallbackTalk(track: TrackInfo, meta: MusicMeta? = null): String {
        val openers = listOf("A continuación,", "Seguimos con", "Ahora vamos con", "La siguiente canción es")
        val op = openers.random()
        val releaseYear = meta?.releaseYear ?: track.releaseYear ?: return "$op ${track.title}, de ${track.artist}."
        return listOf(
            "$op desde $releaseYear, ${track.title}, de ${track.artist}.",
            "$op ${track.artist} con ${track.title}, un tema de $releaseYear.",
        ).random()
    }

    private fun buildFallbackTalk(track: TrackInfo, meta: MusicMeta? = null): String {
        val openers = listOf(
            "A continuación,",
            "Seguimos con",
            "Ahora vamos con",
            "La siguiente canción es",
            "Ahora suena",
        )
        val op = openers.random()
        val basic = listOf(
            "$op ${track.title}, de ${track.artist}. Escuchemos.",
            "$op ${track.artist} con ${track.title}. Disfrútenla.",
            "$op ${track.title}, interpretada por ${track.artist}.",
        )
        val withAlbumType = when (track.albumType) {
            "album" -> listOf(
                "$op del álbum ${track.album}, escuchamos ${track.title}, de ${track.artist}.",
                "$op ${track.artist} y su tema ${track.title}, parte del disco ${track.album}.",
            )
            "single" -> listOf(
                "$op el sencillo ${track.title}, de ${track.artist}. Aquí lo tienen.",
                "$op ${track.artist} con su sencillo ${track.title}.",
            )
            else -> emptyList()
        }
        val releaseYear = meta?.releaseYear
        val withYear = if (releaseYear != null) listOf(
            "$op lanzado en $releaseYear, escuchamos ${track.title}, de ${track.artist}.",
            "$op ${track.artist} con ${track.title}, directamente desde $releaseYear.",
        ) else emptyList()
        val withYearAndAlbumType = if (releaseYear != null) when (track.albumType) {
            "album" -> listOf("$op del álbum ${track.album} de $releaseYear, escuchamos ${track.title}, de ${track.artist}.")
            "single" -> listOf("$op el sencillo de $releaseYear, ${track.title}, de ${track.artist}. Disfrútenla.")
            else -> emptyList()
        } else emptyList()
        val recentLabel = recentReleaseLabel(track.releaseDate)
        val withRecentRelease = if (recentLabel != null) listOf(
            "$op un lanzamiento reciente de $recentLabel: ${track.title}, de ${track.artist}.",
            "$op ${track.artist} con ${track.title}, estrenada en $recentLabel. Escuchemos.",
        ) else emptyList()

        return if (withRecentRelease.isNotEmpty()) {
            (withRecentRelease + withYearAndAlbumType + withAlbumType + basic).random()
        } else {
            (withYearAndAlbumType + withYear + withAlbumType + basic).random()
        }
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
        val monthNames = listOf(
            "enero", "febrero", "marzo", "abril", "mayo", "junio",
            "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre"
        )
        val monthName = month?.let { monthNames.getOrNull(it - 1) }
        return if (monthName != null) "$monthName de $year" else "$year"
    }

    internal fun appendDjTail(text: String): String {
        val clean = text.trim()
        return if (clean.isEmpty()) randomDjTail() else "$clean ${randomDjTail()}"
    }

    internal fun randomDjTail(): String = listOf(
        "Disfrútenla.",
        "Escuchemos.",
        "Aquí la tienen.",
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

    private fun cleanForTts(text: String): String {
        return text
            .replace(Regex("\\([^)]*(?:música|bgm|sonido|pausa|fade|efecto)[^)]*\\)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\[[^\\]]*\\]"), "")
            .replace("*", "")
            .replace("#", "")
            .replace("---", "")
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
                val currentEngine = engine
                if (!isReady || currentEngine == null) {
                    Log.d(TAG, "FreeTalk: LLM no listo → respaldo")
                    return@withLock buildFreeTalkFallback(ctx)
                }

                val conv = try {
                    currentEngine.createConversation()
                } catch (e: Exception) {
                    Log.w(TAG, "FreeTalk: error en createConversation → respaldo: ${e.message}")
                    return@withLock buildFreeTalkFallback(ctx)
                }

                val prompt = buildFreeTalkPrompt(ctx)
                Log.d(TAG, "FreeTalk prompt: $prompt")
                val result = try {
                    conv.sendMessage(prompt)
                } finally {
                    runCatching { conv.close() }
                }
                val raw = extractText(result)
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
Eres el locutor de radio FM de "$STATION_NAME". Habla en español natural y cercano para el segmento "Un día como hoy".

Hoy es ${ctx.weekday}, ${ctx.day} del mes ${ctx.month} (${ctx.season}), alrededor de las ${ctx.hour}:00.

Estructura obligatoria:
1. Menciona la fecha y comenta de forma breve 2 o 3 hechos o conmemoraciones del día.
2. Elige el más interesante y cuéntalo con un poco más de detalle.
3. Cierra con una breve reflexión natural antes de volver a la música.

Información del día:
${ctx.material}

Reglas estrictas:
- Responde ÚNICAMENTE en español. Si la información está en otro idioma, tradúcela con naturalidad.
- Escribe un solo párrafo continuo de 90 a 130 palabras, pensado para leerse en voz alta (TTS).
- No escribas saludos de asistente ("¡Claro!", "Aquí tienes..."), ni acotaciones como "(música)" o asteriscos.
- No inventes datos históricos que no estén en la información dada.$dedupeRules
        """.trimIndent()
    }

    private fun buildMusicRadioPrompt(ctx: FreeTalkContext): String {
        val dedupeRules = ctx.recentTalkSnippets.take(3)
            .joinToString("") { "\n- No empieces con \"$it\"" }
        val step3 = if (ctx.selectedAngle != null)
            "3. Elige una canción o artista del listado y comenta algo breve desde el enfoque: ${ctx.selectedAngle}."
        else
            "3. Elige una canción o artista del listado y haz un breve comentario natural."
        return """
Eres el locutor de radio FM de "$STATION_NAME". Habla en español natural para presentar el top musical del momento.

Hoy es ${ctx.weekday}, ${ctx.day} del mes ${ctx.month}, alrededor de las ${ctx.hour}:00.

Estructura obligatoria:
1. Presenta el conteo de forma natural.
2. Menciona las posiciones de la lista en orden del 1 al 5.
$step3

Información del ranking:
${ctx.material}

Reglas estrictas:
- Responde ÚNICAMENTE en español.
- Escribe un solo párrafo continuo de 90 a 130 palabras, listo para leerse en voz alta.
- Usa exactamente los nombres de canciones y artistas del listado; no inventes datos extra.
- No pongas acotaciones, listas con viñetas, asteriscos ni frases previas de asistente.$dedupeRules
        """.trimIndent()
    }

    private fun buildDefaultFreeTalkPrompt(ctx: FreeTalkContext): String {
        val hasMaterial = ctx.material != null ||
            (ctx.selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.ARTIST && ctx.artistContext != null) ||
            (ctx.selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.MUSIC_MEMORY && ctx.artistContext != null) ||
            (ctx.selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.GENRE && ctx.recentGenres.isNotEmpty()) ||
            (ctx.selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.PLAYLIST_CURATION &&
                (ctx.recentArtists.isNotEmpty() || ctx.recentGenres.isNotEmpty()))
        val lengthTarget = if (hasMaterial) "90 a 130 palabras" else "50 a 75 palabras"

        val dateLine = if (ctx.mentionDate) {
            "Hoy es ${ctx.weekday}, día ${ctx.day} del mes ${ctx.month} (${ctx.season}), alrededor de las ${ctx.hour}:00."
        } else {
            "Es ${ctx.weekday} (${ctx.season}), alrededor de las ${ctx.hour}:00."
        }

        val themeSection = buildString {
            append("Tema: ${ctx.selectedTheme.name}")
            ctx.selectedAngle?.let {
                append("\nEnfoque principal: $it")
            }
        }

        val materialSection = buildString {
            ctx.material?.let { append("\n\nInformación de referencia:\n$it") }
            if (ctx.selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.ARTIST && ctx.artistContext != null) {
                append("\n\nReferencia del artista:\n${ctx.artistContext}")
                if (ctx.artistName != null) {
                    append("\nMenciona al artista \"${ctx.artistName}\" e incluye 1 o 2 datos reales de la referencia sin inventar biografía.")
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
Eres el locutor de radio FM de "$STATION_NAME". Haz una intervención hablada breve, cercana y natural en español.

$dateLine
$themeSection$materialSection

Reglas estrictas:
- Responde ÚNICAMENTE en español (si algún tema o referencia aparece en otro idioma, tradúcelo y adáptalo al español).
- Escribe un solo párrafo continuo de $lengthTarget, con ritmo natural para lectura en voz alta.
- Entra directo al tema, sin decir "Claro, aquí tienes" ni "Hoy vamos a hablar de...".
- No incluyas acotaciones escénicas como "(música de fondo)", emojis ni formato Markdown (sin asteriscos).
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
        val texts = listOf(
            "Seguimos acompañándote en $STATION_NAME. Un buen momento para bajar el ritmo y disfrutar la música que viene.",
            "Gracias por seguir en sintonía con $STATION_NAME. Vamos a continuar con más música para acompañar tu día.",
            "Hacemos una breve pausa entre canciones aquí en $STATION_NAME. Quédate con nosotros porque la selección sigue.",
        )
        return FreeTalkResult(theme = theme, angle = ctx.selectedAngle, text = texts.random(), mentionedDate = ctx.mentionDate)
    }

    suspend fun generateNewsBulletin(headlines: List<String>): List<String> =
        withContext(Dispatchers.Default) {
            generationMutex.withLock {
                val currentEngine = engine
                if (!isReady || currentEngine == null) {
                    return@withLock applyNewsPrefix(headlines)
                }
                val prompt = buildString {
                    appendLine("Reescribe los siguientes ${headlines.size} titulares de noticias en español, con tono claro y objetivo de locutor de radio.")
                    appendLine("Reglas:")
                    appendLine("- Devuelve exactamente ${headlines.size} líneas, una por cada titular.")
                    appendLine("- Cada línea debe ser una sola oración completa en español, sin numeración, sin viñetas y sin saludos.")
                    appendLine("- No inventes datos ni agregues opiniones.")
                    appendLine()
                    headlines.forEachIndexed { i, title -> appendLine("${i + 1}. $title") }
                }
                val conv = try {
                    currentEngine.createConversation()
                } catch (e: Exception) {
                    return@withLock applyNewsPrefix(headlines)
                }
                val raw = try {
                    val result = conv.sendMessage(prompt)
                    extractText(result)
                } finally {
                    runCatching { conv.close() }
                }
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
        items.mapIndexed { i, text ->
            when {
                items.size == 1 -> "En las noticias de hoy: $text"
                i == 0 -> "Primera noticia. $text"
                i == items.size - 1 -> "Y para cerrar, $text"
                else -> "En otra información, $text"
            }
        }

    fun close() {
        engine?.close()
        engine = null
        isReady = false
    }

    private fun buildPrompt(track: TrackInfo, meta: MusicMeta?, richContext: String): String {
        val artistLine = buildString {
            append("Artista: ${track.artist}")
            val country = meta?.artistCountry?.let { countryName(it) }?.takeIf { it.isNotEmpty() }
            if (country != null) append(" (de $country)")
        }
        return """
Eres el locutor de radio de "$STATION_NAME". Presenta la siguiente canción en español de forma natural en 1 o 2 oraciones breves.

Canción: ${track.title}
$artistLine

Información de referencia:
$richContext

Reglas estrictas:
- Responde ÚNICAMENTE en español. Si la información de referencia está en inglés u otro idioma, tradúcela al español.
- Empieza con algo natural como "A continuación,", "Seguimos con" o "Ahora vamos con".
- Incluye el nombre de la canción y del artista, más 1 dato objetivo tomado de la información de referencia.
- Prioriza en este orden: 1) aparición en cine/series/anuncios, 2) curiosidad de grabación, 3) colaboradores o productor, 4) año o álbum de lanzamiento.
- No inventes hechos fuera de la referencia, no uses exageraciones vacías y no agregues acotaciones ni asteriscos.
- Estilo del locutor: ${personality.promptStyle}
- Termina con punto final (sin añadir frases de despedida como "Disfrútenla").

Ejemplo: A continuación, un clásico que formó parte de la banda sonora de la película Drive: Nightcall, de Kavinsky.
        """.trimIndent()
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