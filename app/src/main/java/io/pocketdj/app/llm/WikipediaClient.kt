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
private const val YEAR_MAX_LENGTH = 2000
private const val ARTIST_MAX_LENGTH = 600
private const val DAY_MATERIAL_MAX_LENGTH = 300

// 記念日・できごと抽出で音楽・文化寄りを優先するキーワード
private val MUSIC_KEYWORDS = listOf(
    "音楽", "ミュージシャン", "歌手", "アーティスト", "バンド",
    "デビュー", "アルバム", "シングル", "リリース", "レコード",
    "映画", "ドラマ", "テレビ", "ラジオ", "アニメ",
)

// アーティスト記事の判定に使う音楽関連ワード（食品会社・企業記事等との区別）
private val ARTIST_KEYWORDS = listOf(
    "歌手", "ミュージシャン", "シンガー", "バンド", "音楽家",
    "アーティスト", "作曲家", "作詞家", "DJ", "ラッパー", "ボーカル",
    "singer", "musician", "band", "rapper",
)

class WikipediaClient(
    private val httpClient: OkHttpClient,
    private val baseUrlForLang: (String) -> String = { lang -> "https://$lang.wikipedia.org/w/api.php" },
) {

    /**
     * 曲名でWikipedia記事を検索し、DJトークに使える本文テキストを返す。
     * 曲固有の記事が見つからない場合は null を返す（アーティスト記事は使わない）。
     * 検索順序:
     *   1. 日本語Wikipedia（現行）
     *   2. 出身国言語のWikipedia（country が指定されており JP 以外の場合）
     */
    suspend fun fetchTrackContext(
        title: String,
        artist: String,
        artistJaName: String? = null,
        country: String? = null,
    ): String? = withContext(Dispatchers.IO) {
        try {
            val jaResult = fetchFromWikipedia("ja", title, artist, artistJaName)
            if (jaResult != null) return@withContext jaResult

            val lang = country?.let { countryToWikiLang[it.uppercase()] }
            if (lang != null && lang != "ja") {
                val countryResult = fetchFromWikipedia(lang, title, artist, artistJaName = null)
                if (countryResult != null) {
                    Log.d(TAG, "国別言語($lang)Wikipedia取得: $title")
                    return@withContext countryResult
                }
            }

            Log.d(TAG, "曲記事なし: $title / $artist")
            null
        } catch (e: Exception) {
            Log.w(TAG, "Wikipedia取得失敗 ($title / $artist): ${e.message}")
            null
        }
    }

    /**
     * アーティスト名で日本語Wikipedia記事を検索し、フリートーク用の本文テキストを返す。
     * opensearch で最大3候補を取得し、以下の順で検証する候補を試す:
     *   1. タイトルにアーティスト名が含まれるか
     *   2. 曖昧さ回避ページでないか（fetchExtract が null を返すことで判定）
     *   3. 本文に ARTIST_KEYWORDS が含まれるか（食品会社・企業等との区別）
     */
    suspend fun fetchArtistContext(
        artistName: String,
        artistJaName: String? = null,
    ): String? = withContext(Dispatchers.IO) {
        try {
            val query = artistJaName?.takeIf { it.isNotBlank() } ?: artistName
            val nameToCheck = artistJaName?.takeIf { it.isNotBlank() } ?: artistName
            val baseUrl = baseUrlForLang("ja")
            val candidates = searchArticleTitles(baseUrl, query, limit = 3)
            if (candidates.isEmpty()) {
                Log.d(TAG, "アーティスト記事検索ヒットなし: $query")
                return@withContext null
            }
            for (articleTitle in candidates) {
                // タイトルが「アーティスト名」または「アーティスト名 (...)」「アーティスト名（...）」の形式かを確認。
                // "ALI PROJECT" のように別エンティティがアーティスト名を含む場合を排除する。
                val titleMatches = articleTitle.equals(nameToCheck, ignoreCase = true) ||
                    articleTitle.startsWith("$nameToCheck (", ignoreCase = true) ||
                    articleTitle.startsWith("$nameToCheck（", ignoreCase = true)
                if (!titleMatches) {
                    Log.d(TAG, "アーティスト記事タイトル不一致: '$articleTitle' ≠ '$nameToCheck' → スキップ")
                    continue
                }
                // fetchExtract は曖昧さ回避ページの場合 null を返す
                val extract = fetchExtract(baseUrl, articleTitle) ?: continue
                val cleaned = extract
                    .replace(Regex("<h[1-6][^>]*>.*?</h[1-6]>", RegexOption.DOT_MATCHES_ALL), " ")
                    .replace(Regex("<[^>]+>"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                if (cleaned.length < MIN_LENGTH) continue
                if (!ARTIST_KEYWORDS.any { cleaned.contains(it) }) {
                    Log.d(TAG, "音楽関連ワードなし → スキップ: $articleTitle")
                    continue
                }
                Log.d(TAG, "アーティスト記事取得: $articleTitle (${cleaned.length}文字)")
                return@withContext cleaned.take(ARTIST_MAX_LENGTH)
            }
            Log.d(TAG, "有効なアーティスト記事が見つからなかった: $query")
            null
        } catch (e: Exception) {
            Log.w(TAG, "アーティストWikipedia取得失敗 ($artistName): ${e.message}")
            null
        }
    }

    /**
     * "mm月dd日" の日本語Wikipedia記事から「記念日・年中行事」と音楽関連の「できごと」を
     * フリートーク素材として抽出する。最大 DAY_MATERIAL_MAX_LENGTH 文字。
     */
    suspend fun fetchDayArticle(month: Int, day: Int): String? = withContext(Dispatchers.IO) {
        try {
            val articleTitle = "${month}月${day}日"
            val baseUrl = baseUrlForLang("ja")
            val extract = fetchExtract(baseUrl, articleTitle) ?: run {
                Log.d(TAG, "日付記事なし: $articleTitle")
                return@withContext null
            }

            val lines = extract
                .replace(Regex("<h[1-6][^>]*>", RegexOption.DOT_MATCHES_ALL), "\n##SECTION##")
                .replace(Regex("</h[1-6]>"), "\n")
                .replace(Regex("<li>"), "\n- ")
                .replace(Regex("<[^>]+>"), "")
                .replace(Regex("\\[\\d+]"), "")   // 脚注番号 [1] 等を除去
                .replace(Regex("[ \t]+"), " ")     // 改行は残してスペース・タブのみ正規化
                .lines()
                .map { it.trim() }
                .filter { it.isNotBlank() }

            val results = mutableListOf<String>()

            // 記念日・年中行事セクションを優先収集
            var inHoliday = false
            for (line in lines) {
                when {
                    line.startsWith("##SECTION##") -> inHoliday = line.contains("記念日") || line.contains("年中行事")
                    inHoliday && line.startsWith("- ") -> results.add(line.removePrefix("- ").trim())
                }
            }

            // できごとから音楽・文化キーワード含む行を補足（最大3件）
            var inEvents = false
            var musicEventCount = 0
            for (line in lines) {
                if (musicEventCount >= 3) break
                when {
                    line.startsWith("##SECTION##") -> inEvents = line.contains("できごと")
                    inEvents && line.startsWith("- ") -> {
                        val text = line.removePrefix("- ").trim()
                        if (MUSIC_KEYWORDS.any { text.contains(it) }) {
                            results.add(text)
                            musicEventCount++
                        }
                    }
                }
            }

            if (results.isEmpty()) {
                Log.d(TAG, "日付記事: 抽出コンテンツなし ($articleTitle)")
                return@withContext null
            }

            val material = results.joinToString("、")
            Log.d(TAG, "日付記事取得: $articleTitle → ${material.length}文字")
            material.take(DAY_MATERIAL_MAX_LENGTH)
        } catch (e: Exception) {
            Log.w(TAG, "日付記事取得失敗 (${month}月${day}日): ${e.message}")
            null
        }
    }

    /**
     * "YYYY年" の日本語Wikipedia記事を取得し、年代フレーズ生成用のテキストを返す。
     */
    suspend fun fetchYearContext(year: Int): String? = withContext(Dispatchers.IO) {
        try {
            val articleTitle = "${year}年"
            val baseUrl = baseUrlForLang("ja")
            val extract = fetchExtract(baseUrl, articleTitle) ?: return@withContext null
            val cleaned = extract
                .replace(Regex("<h[1-6][^>]*>.*?</h[1-6]>", RegexOption.DOT_MATCHES_ALL), " ")
                .replace(Regex("<[^>]+>"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (cleaned.length < MIN_LENGTH) return@withContext null
            Log.d(TAG, "${year}年 Wikipedia取得: ${cleaned.length}文字")
            cleaned.take(YEAR_MAX_LENGTH)
        } catch (e: Exception) {
            Log.w(TAG, "年コンテキスト取得失敗 (${year}年): ${e.message}")
            null
        }
    }

    /**
     * 指定言語のWikipediaで曲記事を検索する。
     * 検索クエリ順序:
     *   1. "曲名 日本語アーティスト名" (lang=ja かつ artistJaName が有効な場合)
     *   2. "曲名 英語アーティスト名"
     *   3. "曲名 曲" (lang=ja のみ、日本語アーティスト名で本文検証あり)
     */
    private fun fetchFromWikipedia(
        lang: String,
        title: String,
        artist: String,
        artistJaName: String?,
    ): String? {
        val baseUrl = baseUrlForLang(lang)

        if (lang == "ja" && !artistJaName.isNullOrBlank()) {
            val byJaName = fetchContextChecked(baseUrl, "$title $artistJaName", title)
            if (byJaName != null) {
                Log.d(TAG, "曲記事(title+jaName)で取得: $title (${byJaName.length}文字)")
                return byJaName
            }
        }

        val byTitleArtist = fetchContextChecked(baseUrl, "$title $artist", title)
        if (byTitleArtist != null) {
            Log.d(TAG, "曲記事(title+artist/$lang)で取得: $title (${byTitleArtist.length}文字)")
            return byTitleArtist
        }

        if (lang == "ja") {
            // "曲" キーワード検索は別アーティストの同名曲がヒットしやすいため、
            // artistJaName がない場合は英語アーティスト名でも本文を検証する
            val artistFallback = artist.takeIf { artistJaName == null }
            val bySongKeyword = fetchContextChecked(baseUrl, "$title 曲", title, artistJaName, artistFallback)
            if (bySongKeyword != null) {
                Log.d(TAG, "曲記事(曲keyword)で取得: $title (${bySongKeyword.length}文字)")
                return bySongKeyword
            }
        }

        return null
    }

    /**
     * opensearch で返った記事タイトルに trackTitle が含まれる場合のみ本文を返す。
     * artistJaName が指定された場合は本文にも含まれるか検証し、別アーティストの同名曲を排除する。
     * artistJaName が null かつ artistName が指定された場合は英語名で代わりに検証する。
     */
    private fun fetchContextChecked(
        baseUrl: String,
        query: String,
        trackTitle: String,
        artistJaName: String? = null,
        artistName: String? = null,
    ): String? {
        val articleTitle = searchArticleTitle(baseUrl, query) ?: run {
            Log.d(TAG, "検索ヒットなし: $query")
            return null
        }
        Log.d(TAG, "記事候補: '$articleTitle' (query='$query')")
        if (!articleTitle.lowercase().contains(trackTitle.lowercase())) {
            Log.d(TAG, "タイトル不一致: '$articleTitle' に '$trackTitle' が含まれない → スキップ")
            return null
        }
        val extract = fetchExtract(baseUrl, articleTitle) ?: return null
        val cleaned = extract
            .replace(Regex("<h[1-6][^>]*>.*?</h[1-6]>", RegexOption.DOT_MATCHES_ALL), " ")
            .replace(Regex("<[^>]+>"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        Log.d(TAG, "本文取得: ${cleaned.length}文字")
        if (cleaned.length < MIN_LENGTH) return null
        if (artistJaName != null && !cleaned.contains(artistJaName)) {
            Log.d(TAG, "アーティスト不一致(日本語名): '$articleTitle' に '$artistJaName' 含まれない → スキップ")
            return null
        }
        if (artistJaName == null && artistName != null && !cleaned.contains(artistName)) {
            Log.d(TAG, "アーティスト不一致(英語名): '$articleTitle' に '$artistName' 含まれない → スキップ")
            return null
        }
        return cleaned.take(MAX_LENGTH)
    }

    private fun searchArticleTitle(baseUrl: String, query: String): String? {
        return searchArticleTitles(baseUrl, query, limit = 1).firstOrNull()
    }

    /** opensearch で最大 limit 件の記事タイトル候補を返す */
    private fun searchArticleTitles(baseUrl: String, query: String, limit: Int): List<String> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "$baseUrl?action=opensearch&search=$encoded&limit=$limit&format=json"
        val body = get(url) ?: return emptyList()
        // opensearch は JSONArray を返す: [query, [titles], [descriptions], [urls]]
        val root = JSONArray(body)
        val titles = root.optJSONArray(1) ?: return emptyList()
        return (0 until titles.length()).mapNotNull { titles.optString(it).takeIf { it.isNotEmpty() } }
    }

    /**
     * Wikipedia 記事の本文 HTML を取得する。
     * 曖昧さ回避ページ（pageprops.disambiguation が存在する記事）は null を返す。
     */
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
        if (page.optJSONObject("pageprops")?.has("disambiguation") == true) {
            Log.d(TAG, "曖昧さ回避ページのためスキップ: $articleTitle")
            return null
        }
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

    companion object {
        val countryToWikiLang = mapOf(
            "US" to "en", "GB" to "en", "AU" to "en", "CA" to "en", "IE" to "en", "NZ" to "en",
            "KR" to "ko",
            "FR" to "fr",
            "DE" to "de",
            "ES" to "es",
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
