package io.pocketdj.app.radio

import android.util.Log
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser

private const val TAG = "NhkNewsRepository"
private const val RSS_URL = "https://www.nhk.or.jp/rss/news/cat0.xml"
private const val CACHE_TTL_MS = 30 * 60 * 1_000L  // 30分

class NhkNewsRepository(private val httpClient: OkHttpClient) {

    @Volatile private var cache: Pair<Long, List<String>>? = null

    suspend fun fetchHeadlines(): List<String> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        cache?.let { (ts, headlines) ->
            if (now - ts < CACHE_TTL_MS) return@withContext headlines
        }
        try {
            val request = Request.Builder()
                .url(RSS_URL)
                .header("User-Agent", "PocketDJ/1.0 (io.pocketdj.app)")
                .build()
            val body = httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.w(TAG, "NHK RSS fetch failed: ${resp.code}")
                    return@withContext emptyList()
                }
                resp.body?.string() ?: return@withContext emptyList()
            }
            parseRssTitles(body, limit = 5).also { cache = now to it }
        } catch (e: Exception) {
            Log.w(TAG, "NHK news fetch exception: ${e.message}")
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
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT && titles.size < limit) {
                when (event) {
                    XmlPullParser.START_TAG -> when (parser.name) {
                        "item"  -> inItem = true
                        "title" -> if (inItem) inTitle = true
                    }
                    XmlPullParser.TEXT -> if (inTitle) {
                        val text = parser.text?.trim().orEmpty()
                        if (text.isNotEmpty()) titles.add(text)
                    }
                    XmlPullParser.END_TAG -> when (parser.name) {
                        "title" -> inTitle = false
                        "item"  -> inItem = false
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
}

fun List<String>.toNewsMaterialText(): String = buildString {
    appendLine("【今日のニュース（話のきっかけ）】")
    this@toNewsMaterialText.forEach { appendLine("・$it") }
    append("※ニュースは1つだけ選んで「今日こういう話を耳にしたんですが」のように自然に触れる。正確に報道する必要はなく、話のきっかけとして使う")
}
