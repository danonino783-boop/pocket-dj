package io.pocketdj.app.radio

import android.content.Context
import android.util.Xml
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader

class NewsSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private val client = OkHttpClient()

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val titulares = mutableListOf<String>()
            for (url in DEFAULT_FEEDS) {
                titulares.addAll(descargarTitulares(url))
            }
            if (titulares.isNotEmpty()) {
                guardarEnCache(applicationContext, titulares)
            }
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }

    private fun descargarTitulares(feedUrl: String): List<String> {
        val request = Request.Builder().url(feedUrl).build()
        val xmlText = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            response.body?.string() ?: return emptyList()
        }

        val titulos = mutableListOf<String>()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(StringReader(xmlText))

        var insideItem = false
        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT && titulos.size < 5) {
            val tagName = parser.name
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    if (tagName.equals("item", ignoreCase = true)) {
                        insideItem = true
                    } else if (insideItem && tagName.equals("title", ignoreCase = true)) {
                        val titulo = parser.nextText().trim()
                        if (titulo.isNotEmpty()) titulos.add(titulo)
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (tagName.equals("item", ignoreCase = true)) {
                        insideItem = false
                    }
                }
            }
            eventType = parser.next()
        }
        return titulos
    }

    companion object {
        private const val PREFS_NAME = "pocket_dj_news_cache"
        private const val KEY_HEADLINES = "cached_headlines"
        private const val SEPARATOR = "|||"

        private var appContext: Context? = null

        fun init(context: Context) {
            appContext = context.applicationContext
        }

        // Puedes cambiar o agregar enlaces RSS aquí
        val DEFAULT_FEEDS = listOf(
            "https://feeds.bbci.co.uk/mundo/rss.xml"
        )

        private fun guardarEnCache(context: Context, titulares: List<String>) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().putString(KEY_HEADLINES, titulares.joinToString(SEPARATOR)).apply()
        }

        fun leerCacheDeNoticias(): List<String> {
            val ctx = appContext ?: return emptyList()
            val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val saved = prefs.getString(KEY_HEADLINES, null) ?: return emptyList()
            return saved.split(SEPARATOR).filter { it.isNotBlank() }
        }
    }
}