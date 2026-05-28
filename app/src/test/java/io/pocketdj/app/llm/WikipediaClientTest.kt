package io.pocketdj.app.llm

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WikipediaClientTest {

    private val mockWebServer = MockWebServer()
    private lateinit var client: WikipediaClient

    @Before
    fun setUp() {
        mockWebServer.start()
        val baseUrl = mockWebServer.url("/").toString().trimEnd('/')
        client = WikipediaClient(
            httpClient = OkHttpClient(),
            baseUrlForLang = { baseUrl },
        )
    }

    @After
    fun tearDown() {
        mockWebServer.shutdown()
    }

    // opensearch レスポンス: [query, [titles], [descriptions], [urls]]
    private fun opensearchResponse(title: String) = """
        ["query", ["$title"], ["desc"], ["https://example.com"]]
    """.trimIndent()

    // extract レスポンス（最低80文字の本文）
    private fun extractResponse(articleTitle: String, body: String) = """
        {
          "query": {
            "pages": {
              "1": {
                "title": "$articleTitle",
                "extract": "$body"
              }
            }
          }
        }
    """.trimIndent()

    private fun emptyOpensearchResponse() = """["query", [], [], []]"""

    private fun multiOpensearchResponse(vararg titles: String): String {
        val titlesJson = titles.joinToString(",") { "\"$it\"" }
        val descsJson = titles.joinToString(",") { "\"desc\"" }
        val urlsJson = titles.joinToString(",") { "\"https://example.com\"" }
        return """["query", [$titlesJson], [$descsJson], [$urlsJson]]"""
    }

    // 曖昧さ回避ページのレスポンス（pageprops.disambiguation あり）
    private fun disambiguationExtractResponse(articleTitle: String) = """
        {
          "query": {
            "pages": {
              "1": {
                "title": "$articleTitle",
                "extract": "${"A".repeat(100)}",
                "pageprops": {
                  "disambiguation": ""
                }
              }
            }
          }
        }
    """.trimIndent()

    private val longBody = "A".repeat(100) // MIN_LENGTH(80)を超える本文

    // --- 日本語Wikipedia ヒット ---

    @Test
    fun `日本語Wikipediaがヒットした場合は記事本文を返す`() = runBlocking {
        mockWebServer.enqueue(MockResponse().setBody(opensearchResponse("Lemon (米津玄師の曲)")))
        mockWebServer.enqueue(MockResponse().setBody(extractResponse("Lemon (米津玄師の曲)", longBody)))

        val result = client.fetchTrackContext("Lemon", "Kenshi Yonezu")

        assertNotNull(result)
        assertTrue(result!!.isNotEmpty())
    }

    // --- 日本語ヒットなし・country指定あり ---

    @Test
    fun `日本語ヒットなし・country=USなら英語Wikipediaを試す`() = runBlocking {
        // 日本語: artistJaName=null のため "title artist" と "title 曲" の2クエリ
        mockWebServer.enqueue(MockResponse().setBody(emptyOpensearchResponse()))
        mockWebServer.enqueue(MockResponse().setBody(emptyOpensearchResponse()))
        // 英語: "曲名 artist" ヒット → opensearch + extract
        mockWebServer.enqueue(MockResponse().setBody(opensearchResponse("Bohemian Rhapsody")))
        mockWebServer.enqueue(MockResponse().setBody(extractResponse("Bohemian Rhapsody", longBody)))

        val result = client.fetchTrackContext(
            title = "Bohemian Rhapsody",
            artist = "Queen",
            country = "US",
        )

        assertNotNull(result)
    }

    @Test
    fun `country=KRなら韓国語Wikipediaを試す`() = runBlocking {
        // 日本語: artistJaName=null のため2クエリ
        repeat(2) { mockWebServer.enqueue(MockResponse().setBody(emptyOpensearchResponse())) }
        // 韓国語: ヒット
        mockWebServer.enqueue(MockResponse().setBody(opensearchResponse("Dynamite")))
        mockWebServer.enqueue(MockResponse().setBody(extractResponse("Dynamite", longBody)))

        val result = client.fetchTrackContext(
            title = "Dynamite",
            artist = "BTS",
            country = "KR",
        )

        assertNotNull(result)
    }

    // --- country=null → 日本語のみ試す ---

    @Test
    fun `country=nullの場合は日本語のみ試してnullを返す`() = runBlocking {
        // artistJaName=null のため日本語は2クエリ
        repeat(2) { mockWebServer.enqueue(MockResponse().setBody(emptyOpensearchResponse())) }

        val result = client.fetchTrackContext(
            title = "Unknown Song",
            artist = "Unknown Artist",
            country = null,
        )

        assertNull(result)
        // 2リクエスト（日本語2クエリ）のみで終了していること
        assertEquals(2, mockWebServer.requestCount)
    }

    // --- country=JP → 重複呼び出しなし ---

    @Test
    fun `country=JPの場合は日本語のみ試す（重複呼び出しなし）`() = runBlocking {
        // artistJaName=null のため日本語は2クエリ
        repeat(2) { mockWebServer.enqueue(MockResponse().setBody(emptyOpensearchResponse())) }

        val result = client.fetchTrackContext(
            title = "KICK BACK",
            artist = "Kenshi Yonezu",
            country = "JP",
        )

        assertNull(result)
        assertEquals(2, mockWebServer.requestCount)
    }

    // --- 日本語・国別言語ともヒットなし → null ---

    @Test
    fun `日本語も国別言語もヒットなしならnullを返す`() = runBlocking {
        // 日本語2クエリ + 英語1クエリ すべてヒットなし
        repeat(3) { mockWebServer.enqueue(MockResponse().setBody(emptyOpensearchResponse())) }

        val result = client.fetchTrackContext(
            title = "Nonexistent Song",
            artist = "Nobody",
            country = "GB",
        )

        assertNull(result)
    }

    // --- fetchArtistContext: 曖昧さ回避ページ ---

    @Test
    fun `fetchArtistContext_曖昧さ回避ページが返された場合はnullを返す`() = runBlocking {
        // opensearch: 1件ヒット → 曖昧さ回避ページ
        mockWebServer.enqueue(MockResponse().setBody(opensearchResponse("ALI")))
        mockWebServer.enqueue(MockResponse().setBody(disambiguationExtractResponse("ALI")))

        val result = client.fetchArtistContext("ALI")

        assertNull(result)
    }

    @Test
    fun `fetchArtistContext_1件目が曖昧さ回避で2件目が有効なアーティスト記事の場合2件目を返す`() = runBlocking {
        // opensearch: 2件ヒット（1件目=曖昧さ回避、2件目=バンド記事）
        mockWebServer.enqueue(MockResponse().setBody(multiOpensearchResponse("ALI", "ALI (バンド)")))
        // 1件目: 曖昧さ回避ページ
        mockWebServer.enqueue(MockResponse().setBody(disambiguationExtractResponse("ALI")))
        // 2件目: バンド記事（音楽関連ワードあり）
        mockWebServer.enqueue(MockResponse().setBody(extractResponse("ALI (バンド)", "ALI（アリ）は多国籍バンドである。ボーカル・ギター・ドラムで構成されるミュージシャンのグループ。" + "A".repeat(100))))

        val result = client.fetchArtistContext("ALI")

        assertNotNull(result)
        assertTrue(result!!.contains("バンド"))
    }

    // --- fetchArtistContext: 音楽関連ワードチェック ---

    @Test
    fun `fetchArtistContext_音楽関連ワードがない記事はスキップしnullを返す`() = runBlocking {
        // opensearch: 1件ヒット（食品会社の記事）
        mockWebServer.enqueue(MockResponse().setBody(opensearchResponse("なとり")))
        // 食品会社の本文（音楽関連ワードなし）
        val foodCompanyBody = "株式会社なとりはおつまみや乾燥珍味を主力とした食品メーカーである。チーズ鱈を製造・販売する会社。" + "A".repeat(100)
        mockWebServer.enqueue(MockResponse().setBody(extractResponse("なとり", foodCompanyBody)))

        val result = client.fetchArtistContext("なとり")

        assertNull(result)
    }

    @Test
    fun `fetchArtistContext_2件目がアーティスト名を含む別名義でも3件目の正確な記事を返す`() = runBlocking {
        // opensearch: ALI, ALI PROJECT, ALI (バンド)
        mockWebServer.enqueue(MockResponse().setBody(multiOpensearchResponse("ALI", "ALI PROJECT", "ALI (バンド)")))
        // 1件目 ALI: 曖昧さ回避
        mockWebServer.enqueue(MockResponse().setBody(disambiguationExtractResponse("ALI")))
        // 2件目 ALI PROJECT はタイトル厳格チェックでスキップされるため extract は呼ばれない
        // 3件目 ALI (バンド): 有効な音楽記事
        mockWebServer.enqueue(MockResponse().setBody(extractResponse("ALI (バンド)", "ALIはシンガーソングライターによるバンドプロジェクト。" + "A".repeat(100))))

        val result = client.fetchArtistContext("ALI")

        assertNotNull(result)
        // opensearch 1回 + fetchExtract("ALI") 1回 + fetchExtract("ALI (バンド)") 1回 = 3回
        // "ALI PROJECT" はタイトル厳格チェックでスキップされ fetchExtract が呼ばれないことを確認
        assertEquals(3, mockWebServer.requestCount)
    }

    @Test
    fun `fetchArtistContext_全候補に音楽関連ワードがない場合nullを返す`() = runBlocking {
        // opensearch: 2件ヒット（どちらも食品会社系）
        mockWebServer.enqueue(MockResponse().setBody(multiOpensearchResponse("なとり", "なとり (食品)")))
        val foodBody = "食品メーカーである。製造・販売する。おつまみや乾燥珍味を製造する会社。" + "A".repeat(100)
        mockWebServer.enqueue(MockResponse().setBody(extractResponse("なとり", foodBody)))
        mockWebServer.enqueue(MockResponse().setBody(extractResponse("なとり (食品)", foodBody)))

        val result = client.fetchArtistContext("なとり")

        assertNull(result)
    }

    // --- countryToWikiLang マッピング ---

    @Test
    fun `countryToWikiLangに主要国が含まれる`() {
        val map = WikipediaClient.countryToWikiLang
        assertEquals("en", map["US"])
        assertEquals("en", map["GB"])
        assertEquals("en", map["AU"])
        assertEquals("ko", map["KR"])
        assertEquals("fr", map["FR"])
        assertEquals("de", map["DE"])
        assertEquals("ja", map["JP"])
        assertEquals("sv", map["SE"])
        assertEquals("pt", map["BR"])
    }
}
