package io.pocketdj.app.playback

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.pocketdj.app.llm.PersistentTalkCache
import io.pocketdj.app.llm.TalkGeneratorService
import io.pocketdj.app.llm.WikipediaArtistCache
import io.pocketdj.app.llm.WikipediaClient
import io.pocketdj.app.llm.WikipediaDayCache
import io.pocketdj.app.llm.WikipediaTrackCache
import io.pocketdj.app.music.MusicMetaClient
import io.pocketdj.app.radio.MusicYearRepository
import io.pocketdj.app.radio.RadioSettings
import io.pocketdj.app.radio.RadioSettingsStore
import io.pocketdj.app.spotify.SpotifyService
import io.pocketdj.app.spotify.TrackInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TalkOrchestratorTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var spotifyService: SpotifyService
    private lateinit var talkGeneratorService: TalkGeneratorService
    private lateinit var musicMetaClient: MusicMetaClient
    private lateinit var wikipediaClient: WikipediaClient
    private lateinit var persistentTalkCache: PersistentTalkCache
    private lateinit var radioSettingsStore: RadioSettingsStore
    private lateinit var musicYearRepository: MusicYearRepository
    private lateinit var wikipediaTrackCache: WikipediaTrackCache
    private lateinit var wikipediaArtistCache: WikipediaArtistCache
    private lateinit var wikipediaDayCache: WikipediaDayCache
    private lateinit var orchestrator: TalkOrchestrator

    private val currentTrack = TrackInfo(
        title = "Current Track",
        artist = "Current Artist",
        album = "Current Album",
    )

    private val nextTrack = TrackInfo(
        title = "Next Track",
        artist = "Next Artist",
        album = "Next Album",
        popularity = 80,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        spotifyService = mockk(relaxed = true)
        talkGeneratorService = mockk(relaxed = true)
        musicMetaClient = mockk(relaxed = true)
        wikipediaClient = mockk(relaxed = true)
        persistentTalkCache = mockk(relaxed = true)
        radioSettingsStore = mockk(relaxed = true)
        musicYearRepository = mockk(relaxed = true)
        wikipediaTrackCache = mockk(relaxed = true)
        wikipediaArtistCache = mockk(relaxed = true)
        wikipediaDayCache = mockk(relaxed = true)

        every { talkGeneratorService.isReady } returns true
        every { talkGeneratorService.isReadyFlow } returns MutableStateFlow(true)
        every { radioSettingsStore.settings } returns RadioSettings()
        coEvery { musicMetaClient.fetch(any(), any(), any()) } returns null
        coEvery { wikipediaClient.fetchTrackContext(any(), any(), any(), any()) } returns null
        coEvery { wikipediaTrackCache.get(any(), any()) } returns null
        coEvery { wikipediaDayCache.get(any(), any()) } returns null
        coEvery { talkGeneratorService.generateTalkDeduped(any(), any(), any(), any(), any()) } coAnswers {
            talkGeneratorService.generateTalk(args[1] as TrackInfo)
        }

        orchestrator = TalkOrchestrator(
            spotifyService = spotifyService,
            talkGeneratorService = talkGeneratorService,
            musicMetaClient = musicMetaClient,
            wikipediaClient = wikipediaClient,
            persistentTalkCache = persistentTalkCache,
            radioSettingsStore = radioSettingsStore,
            musicYearRepository = musicYearRepository,
            wikipediaTrackCache = wikipediaTrackCache,
            wikipediaArtistCache = wikipediaArtistCache,
            wikipediaDayCache = wikipediaDayCache,
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // ── onTrackStarted ────────────────────────────────────────────────────────

    @Test
    fun `onTrackStartedはgetQueueを呼んで次曲のトークを生成しtalkFlowに流す`() = runTest {
        val expectedTalk = "次はNext Artistの「Next Track」です。"
        coEvery { spotifyService.getQueue() } returns listOf(nextTrack)
        coEvery { talkGeneratorService.generateTalk(nextTrack) } returns expectedTalk

        orchestrator.onTrackStarted(currentTrack)
        advanceUntilIdle()

        coVerify(exactly = 1) { spotifyService.getQueue() }
        coVerify(exactly = 1) { talkGeneratorService.generateTalk(nextTrack) }
    }

    @Test
    fun `onTrackStartedは次曲のトークを生成する`() = runTest {
        val expectedTalk = "次はNext Artistの「Next Track」です。"
        coEvery { spotifyService.getQueue() } returns listOf(nextTrack)
        coEvery { talkGeneratorService.generateTalk(nextTrack) } returns expectedTalk

        orchestrator.onTrackStarted(currentTrack)
        advanceUntilIdle()

        coVerify(exactly = 1) { talkGeneratorService.generateTalk(nextTrack) }
    }

    @Test
    fun `キューが空の場合はcurrentTrackでフォールバック生成する`() = runTest {
        val fallbackTalk = "現在再生中: Current Track"
        coEvery { spotifyService.getQueue() } returns emptyList()
        coEvery { talkGeneratorService.generateTalk(currentTrack) } returns fallbackTalk

        orchestrator.onTrackStarted(currentTrack)
        advanceUntilIdle()

        coVerify(exactly = 1) { talkGeneratorService.generateTalk(currentTrack) }
    }

    @Test
    fun `キャッシュヒット時はgenerateTalkを呼ばない`() = runTest {
        val cachedTalk = "キャッシュ済みトーク"
        coEvery { spotifyService.getQueue() } returns listOf(nextTrack)
        coEvery { talkGeneratorService.generateTalk(nextTrack) } returns cachedTalk

        // 1回目でキャッシュに積む
        orchestrator.onTrackStarted(currentTrack)
        advanceUntilIdle()

        // 2回目はキャッシュヒット
        orchestrator.onTrackStarted(currentTrack)
        advanceUntilIdle()

        coVerify(exactly = 1) { talkGeneratorService.generateTalk(nextTrack) }
    }

    @Test
    fun `キューに3曲ある場合は3曲分のトークを生成する`() = runTest {
        val track2 = TrackInfo("Track 2", "Artist 2", "Album 2")
        val track3 = TrackInfo("Track 3", "Artist 3", "Album 3")
        coEvery { spotifyService.getQueue() } returns listOf(nextTrack, track2, track3)
        coEvery { talkGeneratorService.generateTalk(any()) } returns "トーク"

        orchestrator.onTrackStarted(currentTrack)
        advanceUntilIdle()

        coVerify(exactly = 1) { talkGeneratorService.generateTalk(nextTrack) }
        coVerify(exactly = 1) { talkGeneratorService.generateTalk(track2) }
        coVerify(exactly = 1) { talkGeneratorService.generateTalk(track3) }
    }

    // ── getAndRemoveTalk ──────────────────────────────────────────────────────

    @Test
    fun `getAndRemoveTalkはL1キャッシュから取得して削除する`() = runTest {
        val expectedTalk = "キャッシュトーク"
        coEvery { spotifyService.getQueue() } returns listOf(nextTrack)
        coEvery { talkGeneratorService.generateTalk(nextTrack) } returns expectedTalk

        orchestrator.onTrackStarted(currentTrack)
        advanceUntilIdle()

        val result = orchestrator.getAndRemoveTalk(nextTrack)
        assertEquals(expectedTalk, result)

        // 削除されているので2回目はnull (L2もミス想定)
        coEvery { persistentTalkCache.get(any()) } returns null
        val second = orchestrator.getAndRemoveTalk(nextTrack)
        assertNull(second)
    }

    @Test
    fun `getAndRemoveTalkはL1がなければL2永続キャッシュから取得する`() = runTest {
        val persistedTalk = "永続キャッシュトーク"
        coEvery { persistentTalkCache.get(any()) } returns persistedTalk

        val result = orchestrator.getAndRemoveTalk(nextTrack)
        assertEquals(persistedTalk, result)
    }

    @Test
    fun `L1もL2もなければnullを返す`() = runTest {
        coEvery { persistentTalkCache.get(any()) } returns null

        val result = orchestrator.getAndRemoveTalk(nextTrack)
        assertNull(result)
    }

    // ── recentArtists ────────────────────────────────────────────────────────

    @Test
    fun `onTrackStartedはrecentArtistsを更新する`() = runTest {
        coEvery { spotifyService.getQueue() } returns emptyList()
        coEvery { talkGeneratorService.generateTalk(any()) } returns "トーク"

        orchestrator.onTrackStarted(currentTrack)
        advanceUntilIdle()

        assertEquals(listOf("Current Artist"), orchestrator.recentArtists)
    }

    @Test
    fun `recentArtistsは最大5件まで保持する`() = runTest {
        coEvery { spotifyService.getQueue() } returns emptyList()
        coEvery { talkGeneratorService.generateTalk(any()) } returns "トーク"

        repeat(6) { i ->
            orchestrator.onTrackStarted(TrackInfo("Track $i", "Artist $i", "Album"))
            advanceUntilIdle()
        }

        assertEquals(5, orchestrator.recentArtists.size)
        assertEquals("Artist 5", orchestrator.recentArtists.last())
        // Artist 0 は押し出されている
        assert(!orchestrator.recentArtists.contains("Artist 0"))
    }

    // ── keyOf / anniversaryInfoFor ────────────────────────────────────────────

    @Test
    fun `keyOfはuriが空のときtitleとartistを連結する`() {
        val track = TrackInfo("Title", "Artist", "Album", uri = "")
        assertEquals("Title::Artist", orchestrator.keyOf(track))
    }

    @Test
    fun `keyOfはuriが非空のときuriを返す`() {
        val track = TrackInfo("Title", "Artist", "Album", uri = "spotify:track:abc")
        assertEquals("spotify:track:abc", orchestrator.keyOf(track))
    }
}
