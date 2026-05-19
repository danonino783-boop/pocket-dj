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
