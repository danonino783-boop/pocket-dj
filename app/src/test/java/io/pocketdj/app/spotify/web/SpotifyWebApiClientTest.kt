package io.pocketdj.app.spotify.web

import io.pocketdj.app.spotify.auth.TokenProvider
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
            playerUrl = mockWebServer.url("/v1/me/player").toString(),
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

        val result = client.getQueueData()

        assertEquals("Next Track", result.queue.firstOrNull()?.title)
        assertEquals("Next Artist", result.queue.firstOrNull()?.artist)
        assertEquals("Next Album", result.queue.firstOrNull()?.album)
        assertEquals(70, result.queue.firstOrNull()?.popularity)
    }

    @Test
    fun `アクセストークンがnullの場合は空キューを返す`() = runBlocking {
        fakeTokenProvider.accessToken = null

        val result = client.getQueueData()

        assertNull(result.currentlyPlayingTitle)
        assertTrue(result.queue.isEmpty())
        assertEquals(0, mockWebServer.requestCount)
    }

    @Test
    fun `キューが空の場合は空リストを返す`() = runBlocking {
        val emptyQueue = """{"currently_playing": null, "queue": []}"""
        fakeTokenProvider.accessToken = "test_token"
        mockWebServer.enqueue(MockResponse().setBody(emptyQueue).setResponseCode(200))

        val result = client.getQueueData()

        assertTrue(result.queue.isEmpty())
    }

    @Test
    fun `401レスポンス後にリフレッシュしてリトライする`() = runBlocking {
        fakeTokenProvider.accessToken = "valid_token"
        fakeTokenProvider.refreshResult = true
        mockWebServer.enqueue(MockResponse().setResponseCode(401))
        mockWebServer.enqueue(MockResponse().setBody(queueJson).setResponseCode(200))

        val result = client.getQueueData()

        assertEquals("Next Track", result.queue.firstOrNull()?.title)
        assertEquals(2, mockWebServer.requestCount)
        assertEquals(1, fakeTokenProvider.refreshCallCount)
    }

    @Test
    fun `401後リフレッシュ失敗の場合は空キューを返す`() = runBlocking {
        fakeTokenProvider.accessToken = "old_token"
        fakeTokenProvider.refreshResult = false
        mockWebServer.enqueue(MockResponse().setResponseCode(401))

        val result = client.getQueueData()

        assertNull(result.currentlyPlayingTitle)
        assertTrue(result.queue.isEmpty())
    }

    @Test
    fun `429レスポンス後にリトライしてキューを返す`() = runBlocking {
        fakeTokenProvider.accessToken = "test_token"
        mockWebServer.enqueue(MockResponse().setResponseCode(429).addHeader("Retry-After", "0"))
        mockWebServer.enqueue(MockResponse().setBody(queueJson).setResponseCode(200))

        val result = client.getQueueData()

        assertEquals("Next Track", result.queue.firstOrNull()?.title)
        assertEquals(2, mockWebServer.requestCount)
    }

    @Test
    fun `429リトライも失敗した場合は空キューを返す`() = runBlocking {
        fakeTokenProvider.accessToken = "test_token"
        mockWebServer.enqueue(MockResponse().setResponseCode(429).addHeader("Retry-After", "0"))
        mockWebServer.enqueue(MockResponse().setResponseCode(500))

        val result = client.getQueueData()

        assertTrue(result.queue.isEmpty())
        assertEquals(2, mockWebServer.requestCount)
    }

    // isActiveDevice テスト

    @Test
    fun `isActiveDevice - type=Smartphone のとき true を返す`() = runBlocking {
        fakeTokenProvider.accessToken = "test_token"
        val playerJson = """{"device":{"id":"abc","type":"Smartphone","is_active":true},"is_playing":true}"""
        mockWebServer.enqueue(MockResponse().setBody(playerJson).setResponseCode(200))

        assertTrue(client.isActiveDevice())
    }

    @Test
    fun `isActiveDevice - type=CastAudio（別デバイス）のとき false を返す`() = runBlocking {
        fakeTokenProvider.accessToken = "test_token"
        val playerJson = """{"device":{"id":"abc","type":"CastAudio","is_active":true},"is_playing":true}"""
        mockWebServer.enqueue(MockResponse().setBody(playerJson).setResponseCode(200))

        assertFalse(client.isActiveDevice())
    }

    @Test
    fun `isActiveDevice - 204レスポンス（再生なし）のとき false を返す`() = runBlocking {
        fakeTokenProvider.accessToken = "test_token"
        mockWebServer.enqueue(MockResponse().setResponseCode(204))

        assertFalse(client.isActiveDevice())
    }

    @Test
    fun `isActiveDevice - 401後にリフレッシュしてリトライする`() = runBlocking {
        fakeTokenProvider.accessToken = "test_token"
        fakeTokenProvider.refreshResult = true
        val playerJson = """{"device":{"id":"abc","type":"Smartphone","is_active":true},"is_playing":true}"""
        mockWebServer.enqueue(MockResponse().setResponseCode(401))
        mockWebServer.enqueue(MockResponse().setBody(playerJson).setResponseCode(200))

        assertTrue(client.isActiveDevice())
        assertEquals(1, fakeTokenProvider.refreshCallCount)
    }

    @Test
    fun `isActiveDevice - API例外のとき true を返す（フェイルオープン）`() = runBlocking {
        fakeTokenProvider.accessToken = "test_token"
        mockWebServer.enqueue(MockResponse().setResponseCode(500))

        assertTrue(client.isActiveDevice())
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
