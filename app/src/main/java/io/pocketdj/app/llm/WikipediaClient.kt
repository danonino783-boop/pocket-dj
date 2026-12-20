package io.pocketdj.app.llm

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

private const val TAG = "WikipediaClient"
private const val MIN_LENGTH = 80
private const val MAX_LENGTH = 400
private const val ARTIST_MAX_LENGTH = 600
private const val DAY_MATERIAL_MAX_LENGTH = 350

private val MONTH_NAMES_ES = listOf(
    "enero", "febrero", "marzo", "abril", "mayo", "junio",
    "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre",
)

// Palabras clave para priorizar hechos musicales y culturales en efemérides
private val MUSIC_KEYWORDS = listOf(
    "música", "músico", "cantante", "artista", "banda", "grupo",
    "álbum", "sencillo", "canción", "disco", "concierto", "grammy",
    "cine", "película", "televisión", "radio", "estreno",
)

// Palabras clave para confirmar que el artículo corresponde a un artista musical
private val ARTIST_KEYWORDS = listOf(
    "cantante", "músico", "música", "banda", "grupo musical", "cantautor",
    "compositor", "compositora", "rapero", "rapera", "dj", "vocalista",
    "intérprete", "productor", "discografía", "álbum",
    "singer", "musician", "band", "rapper", "songwriter", "recording artist",
)

class WikipediaClient(
    private val httpClient: OkHttpClient,
    private val baseUrlForLang: (String) -> String = { lang -> "https://$lang.wikipedia.org/w/api.php" },
) {

    /**
     * Busca un artículo de la canción en Wikipedia para dar contexto al DJ.
     * Orden: 1) Español, 2) Inglés, 3) Idioma del país del artista (si es distinto).
     */
    suspend fun fetchTrackContext(
        title: String,
        artist: String,
        artistJaName: String? = null,
        country: String? = null,
    ): String? = withContext(Dispatchers.IO) {
        try {
            val esResult = fetchFromWikipedia("es", title, artist)
            if (esResult != null) return@withContext esResult

            val enResult = fetchFromWikipedia("en", title, artist)
            if (enResult != null) {
                Log.d(TAG, "Artículo de canción obtenido en inglés: $title")
                return@withContext enResult
            }

            val lang = country?.let { countryToWikiLang[it.uppercase()] }
            if (lang != null && lang != "es" && lang != "en") {
                val countryResult = fetchFromWikipedia(lang, title, artist)
                if (countryResult != null) {
                    Log.d(TAG, "Artículo de canción obtenido en ($lang): $title")
                    return@withContext countryResult
                }
            }

            Log.d(TAG, "Sin artículo de canción: $title / $artist")
            null
        } catch (e: Exception) {
            Log.w(TAG, "Error al consultar Wikipedia ($title / $artist): ${e.message}")
            null
        }
    }

    /**
     * Busca información del artista en Wikipedia (español primero, inglés como respaldo).
     */
    suspend fun fetchArtistContext(
        artistName: String,
        artistJaName: String? = null,
    ): String? = withContext(Dispatchers.IO) {
        try {
            val esResult = fetchArtistInLang("es", artistName)
            if (esResult != null) return@withContext esResult

            val enResult = fetchArtistInLang("en", artistName)
            if (enResult != null) return@withContext enResult

            Log.d(TAG, "No se encontró artículo válido del artista: $artistName")
            null
        } catch (e: Exception) {
            Log.w(TAG, "Error al obtener artista en Wikipedia ($artistName): ${e.message}")
            null
        }
    }

    private fun fetchArtistInLang(lang: String, artistName: String): String? {
        val baseUrl = baseUrlForLang(lang)
        val candidates = searchArticleTitles(baseUrl, artistName, limit = 3)
        if (candidates.isEmpty()) return null

        for (articleTitle in candidates) {
            val titleMatches = articleTitle.equals(artistName, ignoreCase = true) ||
                articleTitle.startsWith("$artistName (", ignoreCase = true)
            if (!titleMatches) continue

            val extract = fetchExtract(baseUrl, articleTitle) ?: continue
            val cleaned = extract
                .replace(Regex("<h[1-6][^>]*>.*?</h[1-6]>", RegexOption.DOT_MATCHES_ALL), " ")
                .replace(Regex("<[^>]+>"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (cleaned.length < MIN_LENGTH) continue
            if (!ARTIST_KEYWORDS.any { cleaned.contains(it, ignoreCase = true) }) continue

            Log.d(TAG, "Artículo de artista ($lang): $articleTitle (${cleaned.length} chars)")
            return cleaned.take(ARTIST_MAX_LENGTH)
        }
        return null
    }

    /**
     * Obtiene conmemoraciones y acontecimientos musicales/culturales del día
     * desde el artículo "DD de <mes>" en Wikipedia en español.
     */
    suspend fun fetchDayArticle(month: Int, day: Int): String? = withContext(Dispatchers.IO) {
        try {
            val monthName = MONTH_NAMES_ES.getOrNull(month - 1) ?: return@withContext null
            val articleTitle = "$day de $monthName"
            val baseUrl = baseUrlForLang("es")
            val extract = fetchExtract(baseUrl, articleTitle) ?: run {
                Log.d(TAG, "Sin artículo de efemérides: $articleTitle")
                return@withContext null
            }

            val lines = extract
                .replace(Regex("<h[1-6][^>]*>", RegexOption.DOT_MATCHES_ALL), "\n##SECTION##")
                .replace(Regex("</h[1-6]>"), "\n")
                .replace(Regex("<li>"), "\n- ")
                .replace(Regex("<[^>]+>"), "")
                .replace(Regex("\\[\\d+]"), "")
                .replace(Regex("[ \t]+"), " ")
                .lines()
                .map { it.trim() }
                .filter { it.isNotBlank() }

            val results = mutableListOf<String>()

            // Priorizar celebraciones / días internacionales
            var inHoliday = false
            for (line in lines) {
                when {
                    line.startsWith("##SECTION##") -> {
                        val lower = line.lowercase()
                        inHoliday = lower.contains("celebraciones") ||
                            lower.contains("conmemoraciones") ||
                            lower.contains("días internacionales")
                    }
                    inHoliday && line.startsWith("- ") -> {
                        val item = line.removePrefix("- ").trim()
                        if (item.isNotBlank() && results.size < 4) results.add(item)
                    }
                }
            }

            // Complementar con acontecimientos musicales/culturales (hasta 3)
            var inEvents = false
            var musicEventCount = 0
            for (line in lines) {
                if (musicEventCount >= 3) break
                when {
                    line.startsWith("##SECTION##") -> {
                        inEvents = line.lowercase().contains("acontecimientos")
                    }
                    inEvents && line.startsWith("- ") -> {
                        val text = line.removePrefix("- ").trim()
                        if (MUSIC_KEYWORDS.any { text.contains(it, ignoreCase = true) }) {
                            results.add(text)
                            musicEventCount++
                        }
                    }
                }
            }

            if (results.isEmpty()) {
                Log.d(TAG, "Artículo de efemérides sin contenido útil ($articleTitle)")
                return@withContext null
            }

            val material = results.joinToString("; ")
            Log.d(TAG, "Efemérides obtenidas: $articleTitle → ${material.length} chars")
            material.take(DAY_MATERIAL_MAX_LENGTH)
        } catch (e: Exception) {
            Log.w(TAG, "Error al obtener efemérides ($day/$month): ${e.message}")
            null
        }
    }

    private fun fetchFromWikipedia(
        lang: String,
        title: String,
        artist: String,
    ): String? {
        val baseUrl = baseUrlForLang(lang)

        val byTitleArtist = fetchContextChecked(baseUrl, "$title $artist", title)
        if (byTitleArtist != null) {
            Log.d(TAG, "Artículo de canción ($lang): $title (${byTitleArtist.length} chars)")
            return byTitleArtist
        }

        val songWord = when (lang) {
            "es" -> "canción"
            "en" -> "song"
            else -> null
        }
        if (songWord != null) {
            val bySongKeyword = fetchContextChecked(baseUrl, "$title $songWord", title, artistName = artist)
            if (bySongKeyword != null) {
                Log.d(TAG, "Artículo de canción por palabra clave ($lang): $title (${bySongKeyword.length} chars)")
                return bySongKeyword
            }
        }

        return null
    }

    private fun fetchContextChecked(
        baseUrl: String,
        query: String,
        trackTitle: String,
        artistName: String? = null,
    ): String? {
        val articleTitle = searchArticleTitle(baseUrl, query) ?: return null
        if (!articleTitle.lowercase().contains(trackTitle.lowercase())) return null

        val extract = fetchExtract(baseUrl, articleTitle) ?: return null
        val cleaned = extract
            .replace(Regex("<h[1-6][^>]*>.*?</h[1-6]>", RegexOption.DOT_MATCHES_ALL), " ")
            .replace(Regex("<[^>]+>"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleaned.length < MIN_LENGTH) return null
        if (artistName != null && !cleaned.contains(artistName, ignoreCase = true)) return null
        return cleaned.take(MAX_LENGTH)
    }

    private fun searchArticleTitle(baseUrl: String, query: String): String? {
        return searchArticleTitles(baseUrl, query, limit = 1).firstOrNull()
    }

    private fun searchArticleTitles(baseUrl: String, query: String, limit: Int): List<String> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "$baseUrl?action=opensearch&search=$encoded&limit=$limit&format=json"
        val body = get(url) ?: return emptyList()
        val root = JSONArray(body)
        val titles = root.optJSONArray(1) ?: return emptyList()
        return (0 until titles.length()).mapNotNull { titles.optString(it).takeIf { it.isNotEmpty() } }
    }

    private fun fetchExtract(baseUrl: String, articleTitle: String): String? {
        val encoded = URLEncoder.encode(articleTitle, "UTF-8")
        val url = "$baseUrl?action=query&prop=extracts|pageprops&ppprop=disambiguation&titles=$encoded&format=json&utf8=1"
        val body = get(url) ?: return null
        val pages = JSONObject(body)
            .optJSONObject("query")
            ?.optJSONObject("pages")
            ?: return null
        val page = pages.keys().asSequence()
            .map { pages.getJSONObject(it) }
            .firstOrNull { !it.has("missing") }
            ?: return null
        if (page.optJSONObject("pageprops")?.has("disambiguation") == true) return null
        return page.optString("extract").takeIf { it.isNotEmpty() }
    }

    private fun get(url: String): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "PocketDJ/1.0 (io.pocketdj.app)")
            .build()
        return httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                Log.w(TAG, "Error HTTP: ${response.code} - $url")
                return null
            }
            response.body?.string()
        }
    }

    companion object {
        val countryToWikiLang = mapOf(
            "MX" to "es", "ES" to "es", "AR" to "es", "CO" to "es", "CL" to "es",
            "PE" to "es", "PR" to "es", "UY" to "es", "VE" to "es", "EC" to "es",
            "US" to "en", "GB" to "en", "AU" to "en", "CA" to "en", "IE" to "en", "NZ" to "en",
            "KR" to "ko",
            "FR" to "fr",
            "DE" to "de",
            "IT" to "it",
            "SE" to "sv",
            "NO" to "no",
            "DK" to "da",
            "FI" to "fi",
            "NL" to "nl",
            "BR" to "pt", "PT" to "pt",
            "JP" to "ja",
        )
    }
}   