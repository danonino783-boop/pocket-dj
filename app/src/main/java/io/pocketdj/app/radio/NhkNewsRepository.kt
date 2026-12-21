package io.pocketdj.app.radio

import android.util.Log
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import java.text.Normalizer

private const val TAG = "NhkNewsRepository"
private const val CACHE_TTL_MS = 30 * 60 * 1_000L  // 30 minutos

class NhkNewsRepository(private val httpClient: OkHttpClient) {

    @Volatile private var cache: Triple<String, Long, List<String>>? = null

    fun clearCache() {
        cache = null
    }

    suspend fun fetchHeadlines(
        categories: Set<String> = DEFAULT_CATEGORIES,
        includeKeywords: List<String> = emptyList(),
        excludeKeywords: List<String> = DEFAULT_EXCLUDED_KEYWORDS,
        limit: Int = 3,
    ): List<String> = withContext(Dispatchers.IO) {
        val activeCategories = categories.filter { it in CATEGORY_FEEDS }.ifEmpty { DEFAULT_CATEGORIES }
        val normalizedInclude = includeKeywords.map { normalize(it) }.filter { it.isNotEmpty() }
        val normalizedExclude = excludeKeywords.map { normalize(it) }.filter { it.isNotEmpty() }

        val filterKey = "${activeCategories.sorted()}|$normalizedInclude|$normalizedExclude|$limit"
        val now = System.currentTimeMillis()
        cache?.let { (cachedKey, ts, headlines) ->
            if (cachedKey == filterKey && now - ts < CACHE_TTL_MS) {
                return@withContext headlines
            }
        }

        val perCategoryLists = activeCategories.mapNotNull { cat ->
            val url = CATEGORY_FEEDS[cat] ?: return@mapNotNull null
            fetchFeedTitles(url, maxPerFeed = 12)
                .mapNotNull { cleanHeadline(it) }
                .filter { title ->
                    val norm = normalize(title)
                    val blocked = normalizedExclude.any { kw -> norm.contains(kw) }
                    val allowed = normalizedInclude.isEmpty() || normalizedInclude.any { kw -> norm.contains(kw) }
                    !blocked && allowed
                }
                .takeIf { it.isNotEmpty() }
        }

        // Intercala titulares de cada categoría para que el boletín sea variado
        val result = mutableListOf<String>()
        val seen = HashSet<String>()
        var round = 0
        while (result.size < limit) {
            var addedInRound = false
            for (list in perCategoryLists) {
                val item = list.getOrNull(round) ?: continue
                val key = normalize(item)
                if (seen.add(key)) {
                    result.add(item)
                    addedInRound = true
                    if (result.size >= limit) break
                }
            }
            if (!addedInRound) break
            round++
        }

        result.also { cache = Triple(filterKey, now, it) }
    }

    private fun fetchFeedTitles(url: String, maxPerFeed: Int): List<String> {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "PocketDJ/1.0 (io.pocketdj.app)")
                .build()
            val body = httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.w(TAG, "RSS fetch failed (${resp.code}): $url")
                    return emptyList()
                }
                resp.body?.string() ?: return emptyList()
            }
            parseRssTitles(body, limit = maxPerFeed)
        } catch (e: Exception) {
            Log.w(TAG, "RSS fetch exception ($url): ${e.message}")
            emptyList()
        }
    }

    private fun parseRssTitles(xml: String, limit: Int): List<String> {
        return try {
            val parser = Xml.newPullParser()
            parser.setInput(xml.reader())
            val titles = mutableListOf<String>()
            var inItem = false
            var inTitle = false
            val currentTitle = StringBuilder()
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT && titles.size < limit) {
                when (event) {
                    XmlPullParser.START_TAG -> when (parser.name) {
                        "item" -> inItem = true
                        "title" -> if (inItem) {
                            inTitle = true
                            currentTitle.setLength(0)
                        }
                    }
                    XmlPullParser.TEXT -> if (inTitle) {
                        currentTitle.append(parser.text.orEmpty())
                    }
                    XmlPullParser.END_TAG -> when (parser.name) {
                        "title" -> if (inTitle) {
                            inTitle = false
                            val text = currentTitle.toString().trim()
                            if (text.isNotEmpty()) titles.add(text)
                        }
                        "item" -> inItem = false
                    }
                }
                event = parser.next()
            }
            titles
        } catch (e: Exception) {
            Log.w(TAG, "RSS parse error: ${e.message}")
            emptyList()
        }
    }

    private fun cleanHeadline(raw: String): String? {
        var text = raw.replace(Regex("\\s+"), " ").trim()
        // Google News agrega " - Nombre del medio" al final del titular
        val sepIndex = text.lastIndexOf(" - ")
        if (sepIndex >= 15) {
            text = text.substring(0, sepIndex).trim()
        }
        return text.takeIf { it.length >= 12 }
    }

    private fun normalize(text: String): String {
        val decomposed = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "").trim()
    }

    companion object {
        val CATEGORY_FEEDS: Map<String, String> = linkedMapOf(
            "TECNOLOGIA" to "https://news.google.com/rss/headlines/section/topic/TECHNOLOGY?hl=es-419&gl=MX&ceid=MX:es-419",
            "CIENCIA" to "https://news.google.com/rss/headlines/section/topic/SCIENCE?hl=es-419&gl=MX&ceid=MX:es-419",
            "ENTRETENIMIENTO" to "https://news.google.com/rss/headlines/section/topic/ENTERTAINMENT?hl=es-419&gl=MX&ceid=MX:es-419",
            "DEPORTES" to "https://news.google.com/rss/headlines/section/topic/SPORTS?hl=es-419&gl=MX&ceid=MX:es-419",
            "NEGOCIOS" to "https://news.google.com/rss/headlines/section/topic/BUSINESS?hl=es-419&gl=MX&ceid=MX:es-419",
            "SALUD" to "https://news.google.com/rss/headlines/section/topic/HEALTH?hl=es-419&gl=MX&ceid=MX:es-419",
            "MUNDO" to "https://news.google.com/rss/headlines/section/topic/WORLD?hl=es-419&gl=MX&ceid=MX:es-419",
            "GENERAL" to "https://news.google.com/rss?hl=es-419&gl=MX&ceid=MX:es-419",
        )

        val CATEGORY_LABELS: Map<String, String> = linkedMapOf(
            "TECNOLOGIA" to "Tecnología",
            "CIENCIA" to "Ciencia",
            "ENTRETENIMIENTO" to "Música y cultura",
            "DEPORTES" to "Deportes",
            "NEGOCIOS" to "Economía",
            "SALUD" to "Salud",
            "MUNDO" to "Internacional",
            "GENERAL" to "México / General",
        )

        val DEFAULT_CATEGORIES: Set<String> = setOf("TECNOLOGIA", "CIENCIA", "ENTRETENIMIENTO")

        val DEFAULT_EXCLUDED_KEYWORDS: List<String> = listOf(
            "asesinato", "homicidio", "balacera", "masacre", "ejecutado",
            "narco", "sicario", "cadaver", "fallece", "mueren",
            "accidente mortal", "violacion", "secuestro", "extorsion", "suicidio",
        )
    }
}