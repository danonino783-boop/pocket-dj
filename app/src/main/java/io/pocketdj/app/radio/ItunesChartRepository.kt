package io.pocketdj.app.radio

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

private const val TAG = "ItunesChartRepository"
private const val URL = "https://rss.applemarketingtools.com/api/v2/jp/music/most-played/5/songs.json"

class ItunesChartRepository(private val httpClient: OkHttpClient) {

    /** 日本 Apple Music のトップ5曲を「アーティスト - 曲名」リストで返す */
    suspend fun fetchTopSongs(): List<String> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(URL)
                .header("User-Agent", "PocketDJ/1.0 (io.pocketdj.app)")
                .build()
            val body = httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.w(TAG, "チャート取得失敗: ${resp.code}")
                    return@withContext emptyList()
                }
                resp.body?.string() ?: return@withContext emptyList()
            }
            val results = JSONObject(body)
                .getJSONObject("feed")
                .getJSONArray("results")
            (0 until results.length()).map { i ->
                val item = results.getJSONObject(i)
                "${item.getString("artistName")} - ${item.getString("name")}"
            }.also { Log.d(TAG, "チャート取得: ${it.size}件") }
        } catch (e: Exception) {
            Log.w(TAG, "チャート取得例外: ${e.message}")
            emptyList()
        }
    }
}

fun List<String>.toChartMaterialText(): String? {
    if (isEmpty()) return null
    val ranked = mapIndexed { i, s -> "${i + 1}位 $s" }.joinToString("、")
    return "今週の日本Apple Musicチャート：$ranked"
}
