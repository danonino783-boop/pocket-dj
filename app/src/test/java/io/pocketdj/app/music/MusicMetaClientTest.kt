package io.pocketdj.app.music

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MusicMetaClientTest {

    private val mockWebServer = MockWebServer()
    private lateinit var client: MusicMetaClient

    private val recordingJson = """
        {
          "recordings": [
            {
              "id": "rec-uuid",
              "title": "Bohemian Rhapsody",
              "artist-credit": [
                {
                  "artist": {
                    "id": "artist-uuid",
                    "name": "Queen"
                  }
                }
              ],
              "releases": [
                { "date": "1975-10-31", "title": "A Night at the Opera" }
              ],
              "tags": [
                { "name": "rock", "count": 10 },
                { "name": "classic rock", "count": 8 },
                { "name": "progressive rock", "count": 5 }
              ]
            }
          ]
        }
    """.trimIndent()

    private val artistJson = """
        {
          "id": "artist-uuid",
          "name": "Queen",
          "country": "GB",
          "type": "Group"
        }
    """.trimIndent()

    @Before
    fun setUp() {
        mockWebServer.start()
        client = MusicMetaClient(
            httpClient = OkHttpClient(),
            baseUrl = mockWebServer.url("/ws/2").toString(),
        )
    }

    @After
    fun tearDown() {
        mockWebServer.shutdown()
    }

    @Test
    fun `正常レスポンスでリリース年・国・タグを取得できる`() = runBlocking {
        mockWebServer.enqueue(MockResponse().setBody(recordingJson).setResponseCode(200))
        mockWebServer.enqueue(MockResponse().setBody(artistJson).setResponseCode(200))

        val result = client.fetch("Bohemian Rhapsody", "Queen")

        assertEquals(1975, result?.releaseYear)
        assertEquals("GB", result?.artistCountry)
        assertEquals(listOf("rock", "classic rock", "progressive rock"), result?.tags)
    }

    @Test
    fun `recordingsが空の場合はnullを返す`() = runBlocking {
        // recording検索で0件→アーティスト単独検索へフォールバック（2リクエスト）
        mockWebServer.enqueue(MockResponse().setBody("""{"recordings":[]}""").setResponseCode(200))
        mockWebServer.enqueue(MockResponse().setBody("""{"artists":[]}""").setResponseCode(200))

        val result = client.fetch("Unknown Song", "Unknown Artist")

        assertNull(result)
        assertEquals(2, mockWebServer.requestCount)
    }

    @Test
    fun `アーティストMBIDがない場合はcountryなしでMetaを返す`() = runBlocking {
        val noArtistIdJson = """
            {
              "recordings": [
                {
                  "id": "rec-uuid",
                  "title": "Some Song",
                  "artist-credit": [],
                  "releases": [{ "date": "2000-01-01" }],
                  "tags": []
                }
              ]
            }
        """.trimIndent()
        mockWebServer.enqueue(MockResponse().setBody(noArtistIdJson).setResponseCode(200))

        val result = client.fetch("Some Song", "Some Artist")

        assertEquals(2000, result?.releaseYear)
        assertNull(result?.artistCountry)
        assertEquals(1, mockWebServer.requestCount)
    }

    @Test
    fun `リリース日がない場合はreleaseYearがnull`() = runBlocking {
        val noDateJson = """
            {
              "recordings": [
                {
                  "id": "rec-uuid",
                  "title": "Some Song",
                  "artist-credit": [{ "artist": { "id": "artist-uuid", "name": "Artist" } }],
                  "releases": [{ "title": "Album" }],
                  "tags": []
                }
              ]
            }
        """.trimIndent()
        val artistNoCountryJson = """{"id":"artist-uuid","name":"Artist","type":"Group"}"""
        mockWebServer.enqueue(MockResponse().setBody(noDateJson).setResponseCode(200))
        mockWebServer.enqueue(MockResponse().setBody(artistNoCountryJson).setResponseCode(200))

        val result = client.fetch("Some Song", "Artist")

        assertNull(result?.releaseYear)
        assertNull(result?.artistCountry)
    }

    @Test
    fun `HTTPエラーの場合はnullを返す`() = runBlocking {
        mockWebServer.enqueue(MockResponse().setResponseCode(503))

        val result = client.fetch("Bohemian Rhapsody", "Queen")

        assertNull(result)
    }

    @Test
    fun `タグは最大5件に制限される`() = runBlocking {
        val manyTagsJson = """
            {
              "recordings": [
                {
                  "id": "rec-uuid",
                  "title": "Song",
                  "artist-credit": [],
                  "releases": [],
                  "tags": [
                    {"name":"tag1","count":9},
                    {"name":"tag2","count":8},
                    {"name":"tag3","count":7},
                    {"name":"tag4","count":6},
                    {"name":"tag5","count":5},
                    {"name":"tag6","count":4}
                  ]
                }
              ]
            }
        """.trimIndent()
        mockWebServer.enqueue(MockResponse().setBody(manyTagsJson).setResponseCode(200))

        val result = client.fetch("Song", "Artist")

        assertEquals(5, result?.tags?.size)
        assertTrue(result?.tags?.contains("tag6") == false)
    }

    @Test
    fun `アーティスト情報のHTTPエラーはcountryなしでMetaを返す`() = runBlocking {
        mockWebServer.enqueue(MockResponse().setBody(recordingJson).setResponseCode(200))
        mockWebServer.enqueue(MockResponse().setResponseCode(404))

        val result = client.fetch("Bohemian Rhapsody", "Queen")

        assertEquals(1975, result?.releaseYear)
        assertNull(result?.artistCountry)
    }
}
