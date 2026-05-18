package io.pocketdj.app.spotify.web

import io.pocketdj.app.spotify.auth.TokenProvider
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class SpotifyWebApiClientTest {

    private val mockWebServer = MockWebServer()
    private lateinit var client: SpotifyWebApiClient
    private lateinit var fakeTokenProvider: FakeTokenProvider

    private val queueJson = """
        {
          "currently_playing": null,
          "queue": [
            {
              "name": "Next Track",
              "artists": [{"name": "Next Artist"}],
              "album": {"name": "Next Album"},
              "popularity": 70
            }
          ]
        }
    """.trimIndent()

    @Before
    fun setUp() {
        mockWebServer.start()
        fakeTokenProvider = FakeTokenProvider()
        val httpClient = OkHttpClient()
        client = SpotifyWebApiClient(
            httpClient = httpClient,
            tokenProvider = fakeTokenProvider,
            queueUrl = mockWebServer.url("/v1/me/player/queue").toString(),
        )
    }

    @After
    fun tearDown() {
        mockWebServer.shutdown()
    }

    @Test
    fun `200レスポンスでキューの先頭を返す`() = runBlocking {
        fakeTokenProvider.accessToken = "test_token"
        mockWebServer.enqueue(MockResponse().setBody(queueJson).setResponseCode(200))

        val result = client.getNextTrack()

        assertEquals("Next Track", result?.title)
        assertEquals("Next Artist", result?.artist)
        assertEquals("Next Album", result?.album)
        assertEquals(70, result?.popularity)
    }

    @Test
    fun `アクセストークンがnullの場合はnullを返す`() = runBlocking {
        fakeTokenProvider.accessToken = null

        val result = client.getNextTrack()

        assertNull(result)
        assertEquals(0, mockWebServer.requestCount)
    }

    @Test
    fun `キューが空の場合はnullを返す`() = runBlocking {
        val emptyQueue = """{"currently_playing": null, "queue": []}"""
        fakeTokenProvider.accessToken = "test_token"
        mockWebServer.enqueue(MockResponse().setBody(emptyQueue).setResponseCode(200))

        val result = client.getNextTrack()

        assertNull(result)
    }

    @Test
    fun `401レスポンス後にリフレッシュしてリトライする`() = runBlocking {
        fakeTokenProvider.accessToken = "valid_token"
        fakeTokenProvider.refreshResult = true
        mockWebServer.enqueue(MockResponse().setResponseCode(401))
        mockWebServer.enqueue(MockResponse().setBody(queueJson).setResponseCode(200))

        val result = client.getNextTrack()

        assertEquals("Next Track", result?.title)
        assertEquals(2, mockWebServer.requestCount)
        assertEquals(1, fakeTokenProvider.refreshCallCount)
    }

    @Test
    fun `401後リフレッシュ失敗の場合はnullを返す`() = runBlocking {
        fakeTokenProvider.accessToken = "old_token"
        fakeTokenProvider.refreshResult = false
        mockWebServer.enqueue(MockResponse().setResponseCode(401))

        val result = client.getNextTrack()

        assertNull(result)
    }
}

private class FakeTokenProvider(
    var accessToken: String? = null,
    var refreshResult: Boolean = true,
) : TokenProvider {
    var refreshCallCount = 0
    private var postRefreshToken: String? = null

    fun setPostRefreshToken(token: String?) {
        postRefreshToken = token
    }

    override suspend fun getValidAccessToken(): String? {
        return if (refreshCallCount > 0) (postRefreshToken ?: accessToken) else accessToken
    }

    override suspend fun refreshAccessToken(): Boolean {
        refreshCallCount++
        return refreshResult
    }
}
