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
private const val BASE_URL = "https://ja.wikipedia.org/w/api.php"

class WikipediaClient(private val httpClient: OkHttpClient) {

    /**
     * 曲名でWikipedia記事を検索し、DJトークに使える本文テキストを返す。
     * 曲固有の記事が見つからない場合は null を返す（アーティスト記事は使わない）。
     * 検索順序:
     *   1. "曲名 日本語アーティスト名" (artistJaName が有効な場合)
     *   2. "曲名 英語アーティスト名"
     *   3. "曲名 曲"（日本語アーティスト名で本文検証あり）
     */
    suspend fun fetchTrackContext(
        title: String,
        artist: String,
        artistJaName: String? = null,
    ): String? = withContext(Dispatchers.IO) {
        try {
            // "曲名 日本語アーティスト名" で検索（最も精度が高い）
            if (!artistJaName.isNullOrBlank()) {
                val byJaName = fetchContextChecked("$title $artistJaName", title)
                if (byJaName != null) {
                    Log.d(TAG, "曲記事(title+jaName)で取得: $title (${byJaName.length}文字)")
                    return@withContext byJaName
                }
            }

            // "曲名 英語アーティスト名" で検索
            val byTitleArtist = fetchContextChecked("$title $artist", title)
            if (byTitleArtist != null) {
                Log.d(TAG, "曲記事(title+artist)で取得: $title (${byTitleArtist.length}文字)")
                return@withContext byTitleArtist
            }

            // "曲名 曲" で検索（タイトル一致 + 日本語アーティスト名が本文に含まれるか検証）
            val bySongKeyword = fetchContextChecked("$title 曲", title, artistJaName)
            if (bySongKeyword != null) {
                Log.d(TAG, "曲記事(曲keyword)で取得: $title (${bySongKeyword.length}文字)")
                return@withContext bySongKeyword
            }

            Log.d(TAG, "曲記事なし: $title / $artist")
            null
        } catch (e: Exception) {
            Log.w(TAG, "Wikipedia取得失敗 ($title / $artist): ${e.message}")
            null
        }
    }

    /**
     * opensearch で返った記事タイトルに trackTitle が含まれる場合のみ本文を返す。
     * artistJaName が指定された場合は本文にも含まれるか検証し、別アーティストの同名曲を排除する。
     */
    private fun fetchContextChecked(query: String, trackTitle: String, artistJaName: String? = null): String? {
        val articleTitle = searchArticleTitle(query) ?: run {
            Log.d(TAG, "検索ヒットなし: $query")
            return null
        }
        Log.d(TAG, "記事候補: '$articleTitle' (query='$query')")
        if (!articleTitle.lowercase().contains(trackTitle.lowercase())) {
            Log.d(TAG, "タイトル不一致: '$articleTitle' に '$trackTitle' が含まれない → スキップ")
            return null
        }
        val extract = fetchExtract(articleTitle) ?: return null
        val cleaned = extract.replace(Regex("<[^>]+>"), "").trim()
        Log.d(TAG, "本文取得: ${cleaned.length}文字")
        if (cleaned.length < MIN_LENGTH) return null
        if (artistJaName != null && !cleaned.contains(artistJaName)) {
            Log.d(TAG, "アーティスト不一致: '$articleTitle' に '$artistJaName' 含まれない → スキップ")
            return null
        }
        return cleaned.take(MAX_LENGTH)
    }

    private fun searchArticleTitle(query: String): String? {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "$BASE_URL?action=opensearch&search=$encoded&limit=1&format=json"
        val body = get(url) ?: return null
        // opensearch は JSONArray を返す: [query, [titles], [descriptions], [urls]]
        val root = JSONArray(body)
        val titles = root.optJSONArray(1) ?: return null
        return titles.optString(0).takeIf { it.isNotEmpty() }
    }

    private fun fetchExtract(articleTitle: String): String? {
        val encoded = URLEncoder.encode(articleTitle, "UTF-8")
        val url = "$BASE_URL?action=query&prop=extracts&exintro=1&titles=$encoded&format=json&utf8=1"
        val body = get(url) ?: return null
        val pages = JSONObject(body)
            .optJSONObject("query")
            ?.optJSONObject("pages")
            ?: return null
        val page = pages.keys().asSequence()
            .map { pages.getJSONObject(it) }
            .firstOrNull { !it.has("missing") }
            ?: return null
        return page.optString("extract").takeIf { it.isNotEmpty() }
    }

    private fun get(url: String): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "PocketDJ/1.0 (io.pocketdj.app)")
            .build()
        return httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                Log.w(TAG, "HTTPエラー: ${response.code} - $url")
                return null
            }
            response.body?.string()
        }
    }
}
