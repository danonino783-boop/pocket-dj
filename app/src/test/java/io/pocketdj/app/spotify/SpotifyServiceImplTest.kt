package io.pocketdj.app.spotify

import android.content.Context
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.PlayerApi
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spotify.protocol.client.Subscription
import com.spotify.protocol.types.Album
import com.spotify.protocol.types.Artist
import com.spotify.protocol.types.PlayerState
import com.spotify.protocol.types.Track
import com.spotify.protocol.types.ImageUri
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.pocketdj.app.spotify.web.SpotifyWebApiClient
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class SpotifyServiceImplTest {

    private val context = mockk<Context>()
    private val appRemote = mockk<SpotifyAppRemote>(relaxed = true)
    private val playerApi = mockk<PlayerApi>(relaxed = true)
    private val webApiClient = mockk<SpotifyWebApiClient>(relaxed = true)
    private lateinit var service: SpotifyServiceImpl

    @Before
    fun setUp() {
        mockkStatic(SpotifyAppRemote::class)
        every { appRemote.playerApi } returns playerApi
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `接続前は getCurrentTrack が null を返す`() = runTest {
        service = SpotifyServiceImpl(context, webApiClient)
        assertNull(service.getCurrentTrack())
    }

    @Test
    fun `getNextTrack は WebApiClient のキュー先頭を返す`() = runTest {
        service = SpotifyServiceImpl(context, webApiClient)
        val nextTrack = TrackInfo(title = "Next", artist = "A", album = "B")
        coEvery { webApiClient.getQueue() } returns listOf(nextTrack)

        assertEquals(nextTrack, service.getNextTrack())
    }

    @Test
    fun `接続成功時に trackFlow が PlayerState の初回トラックを emit する`() = runTest {
        service = SpotifyServiceImpl(context, webApiClient)
        val (_, triggerEvent) = setupConnect()

        val playerState = buildPlayerState("spotify:track:abc", "Test Track", "Test Artist", "Test Album")
        triggerEvent(playerState)

        val emitted = service.trackFlow.first()
        assertEquals("Test Track", emitted.title)
        assertEquals("Test Artist", emitted.artist)
        assertEquals("Test Album", emitted.album)
    }

    @Test
    fun `同じ URI の PlayerState は trackFlow に重複 emit しない`() = runTest {
        service = SpotifyServiceImpl(context, webApiClient)
        val (_, triggerEvent) = setupConnect()

        val state = buildPlayerState("spotify:track:abc", "Track A", "Artist A", "Album A")
        triggerEvent(state)
        triggerEvent(state)

        val emitted = service.trackFlow.first()
        assertEquals("Track A", emitted.title)
    }

    @Test
    fun `異なる URI の PlayerState は trackFlow に emit される`() = runTest {
        service = SpotifyServiceImpl(context, webApiClient)
        val (_, triggerEvent) = setupConnect()

        val collected = mutableListOf<String>()
        val job = launch { service.trackFlow.collect { collected.add(it.title) } }
        advanceUntilIdle()  // コレクターを起動
        triggerEvent(buildPlayerState("spotify:track:aaa", "Track A", "Artist A", "Album A"))
        triggerEvent(buildPlayerState("spotify:track:bbb", "Track B", "Artist B", "Album B"))
        advanceUntilIdle()
        job.cancel()

        assertEquals("Track B", collected.last())
    }

    @Test
    fun `disconnect 後は getCurrentTrack が null を返す`() = runTest {
        service = SpotifyServiceImpl(context, webApiClient)
        val (_, triggerEvent) = setupConnect()
        every { SpotifyAppRemote.disconnect(any()) } returns Unit

        triggerEvent(buildPlayerState("spotify:track:abc", "Track A", "Artist A", "Album A"))
        service.disconnect()

        assertNull(service.getCurrentTrack())
    }

    // ── ヘルパー ──────────────────────────────────────────────

    /** connect() を呼び出し、EventCallback を起動するラムダを返す */
    private suspend fun setupConnect(): Pair<Unit, (PlayerState) -> Unit> {
        val connectionListenerSlot = slot<Connector.ConnectionListener>()
        every {
            SpotifyAppRemote.connect(any(), any(), capture(connectionListenerSlot))
        } answers {
            connectionListenerSlot.captured.onConnected(appRemote)
        }

        var capturedCallback: Subscription.EventCallback<PlayerState>? = null
        val subscription = mockk<Subscription<PlayerState>>(relaxed = true)
        every { playerApi.subscribeToPlayerState() } returns subscription
        every { subscription.setEventCallback(any()) } answers {
            @Suppress("UNCHECKED_CAST")
            capturedCallback = firstArg() as Subscription.EventCallback<PlayerState>
            subscription
        }

        service.connect()

        val triggerEvent: (PlayerState) -> Unit = { state ->
            capturedCallback?.onEvent(state)
        }
        return Pair(Unit, triggerEvent)
    }

    // Artist/Album/Track/PlayerState はすべて public final フィールドを持つ immutable class のため
    // mockk では field をモックできない。コンストラクタで実インスタンスを生成する。
    private fun buildPlayerState(uri: String, title: String, artistName: String, albumName: String): PlayerState {
        val artist = Artist(artistName, "spotify:artist:test")
        val album = Album(albumName, "spotify:album:test")
        val track = Track(artist, emptyList(), album, 180_000L, title, uri, null, false, false)
        return PlayerState(track, false, 1.0f, 0L, null, null)
    }
}
