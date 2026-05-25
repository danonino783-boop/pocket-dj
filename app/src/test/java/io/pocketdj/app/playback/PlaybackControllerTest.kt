package io.pocketdj.app.playback

import io.mockk.*
import io.pocketdj.app.llm.PersistentTalkCache
import io.pocketdj.app.llm.TalkGeneratorService
import io.pocketdj.app.llm.WikipediaClient
import io.pocketdj.app.music.MusicMetaClient
import io.pocketdj.app.radio.AnniversaryContextCache
import io.pocketdj.app.radio.FreeTalkScheduler
import io.pocketdj.app.radio.FreeTalkThemeHistory
import io.pocketdj.app.radio.RadioPerformanceService
import io.pocketdj.app.radio.RadioSettings
import io.pocketdj.app.radio.RadioSettingsStore
import io.pocketdj.app.spotify.SpotifyService
import io.pocketdj.app.spotify.TrackInfo
import io.pocketdj.app.tts.TtsService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackControllerTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var spotifyService: SpotifyService
    private lateinit var talkGeneratorService: TalkGeneratorService
    private lateinit var ttsService: TtsService
    private lateinit var musicMetaClient: MusicMetaClient
    private lateinit var wikipediaClient: WikipediaClient
    private lateinit var persistentTalkCache: PersistentTalkCache
    private lateinit var radioPerformanceService: RadioPerformanceService
    private lateinit var radioSettingsStore: RadioSettingsStore
    private lateinit var anniversaryContextCache: AnniversaryContextCache
    private lateinit var freeTalkThemeHistory: FreeTalkThemeHistory
    private lateinit var freeTalkScheduler: FreeTalkScheduler
    private lateinit var freeTalkBgmPlayer: FreeTalkBgmPlayer
    private lateinit var controller: PlaybackController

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
        ttsService = mockk(relaxed = true)
        musicMetaClient = mockk(relaxed = true)
        wikipediaClient = mockk(relaxed = true)
        persistentTalkCache = mockk(relaxed = true)
        radioPerformanceService = mockk(relaxed = true)
        radioSettingsStore = mockk(relaxed = true)
        anniversaryContextCache = AnniversaryContextCache()
        freeTalkThemeHistory = mockk(relaxed = true)
        freeTalkScheduler = mockk(relaxed = true)
        freeTalkBgmPlayer = mockk(relaxed = true)
        every { radioSettingsStore.settingsFlow } returns MutableStateFlow(RadioSettings())
        every { talkGeneratorService.isReadyFlow } returns MutableStateFlow(true)
        every { spotifyService.isPlaying } returns true
        every { talkGeneratorService.isReady } returns true
        coEvery { musicMetaClient.fetch(any(), any(), any()) } returns null
        coEvery { wikipediaClient.fetchTrackContext(any(), any(), any(), any()) } returns null
        every { radioPerformanceService.buildAnnouncement(any(), any(), any(), any()) } returns null
        every { radioSettingsStore.settings } returns RadioSettings()
        coEvery { spotifyService.getCurrentPlaylistName() } returns null
        controller = PlaybackController(spotifyService, talkGeneratorService, ttsService, musicMetaClient, wikipediaClient, persistentTalkCache, radioPerformanceService, radioSettingsStore, anniversaryContextCache, freeTalkThemeHistory, freeTalkScheduler, freeTalkBgmPlayer)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `次曲情報を取得してトークを生成し再生時に読み上げる`() = runTest {
        val expectedTalk = "次はNext Artistの「Next Track」です。"
        coEvery { spotifyService.getQueue() } returns listOf(nextTrack)
        coEvery { talkGeneratorService.generateTalk(nextTrack, any(), any()) } returns expectedTalk

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        controller.onTrackEnded(nextTrack)

        coVerify(exactly = 1) { spotifyService.getQueue() }
        coVerify(exactly = 1) { talkGeneratorService.generateTalk(nextTrack, any(), any()) }
        coVerify(exactly = 1) { ttsService.speak(expectedTalk) }
    }

    @Test
    fun `getQueueが空を返した場合はcurrentTrackでフォールバックしてトークを生成する`() = runTest {
        val fallbackTalk = "現在再生中: Current Track"
        coEvery { spotifyService.getQueue() } returns emptyList()
        coEvery { talkGeneratorService.generateTalk(currentTrack, any(), any()) } returns fallbackTalk

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        // キューが空のときは currentTrack でフォールバック生成。onTrackEnded は currentTrack で呼ばれない想定だが
        // talkFlow には emit される。
        coVerify(exactly = 1) { talkGeneratorService.generateTalk(currentTrack, any(), any()) }
    }

    @Test
    fun `キャッシュヒット時はgenerateTalkを呼ばずにキャッシュ済みトークを使用する`() = runTest {
        val expectedTalk = "次はNext Artistの「Next Track」です。"
        coEvery { spotifyService.getQueue() } returns listOf(nextTrack)
        coEvery { talkGeneratorService.generateTalk(nextTrack, any(), any()) } returns expectedTalk

        // 1回目のonTrackStartedでキャッシュに積む
        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        // 2回目のonTrackStarted（同じ次曲）はキャッシュヒットになるはず
        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        // generateTalkは1回しか呼ばれない
        coVerify(exactly = 1) { talkGeneratorService.generateTalk(nextTrack, any(), any()) }

        // 再生時はキャッシュから取得してTTS
        controller.onTrackEnded(nextTrack)
        coVerify(exactly = 1) { ttsService.speak(expectedTalk) }
    }

    @Test
    fun `onTrackEndedでキャッシュミスの場合は紹介をスキップする`() = runTest {
        // キャッシュに積まずに直接onTrackEndedを呼ぶ（キャッシュミス）
        controller.onTrackEnded(nextTrack)

        coVerify(exactly = 0) { talkGeneratorService.generateTalk(any(), any(), any()) }
        coVerify(exactly = 0) { spotifyService.pause() }
        coVerify(exactly = 0) { ttsService.speak(any()) }
    }

    @Test
    fun `キャッシュなしの場合はSpotify停止せずそのまま通過する`() = runTest {
        controller.onTrackEnded(nextTrack)

        coVerify(exactly = 0) { spotifyService.pause() }
        coVerify(exactly = 0) { spotifyService.resume() }
        coVerify(exactly = 0) { ttsService.speak(any()) }
    }

    @Test
    fun `generateTalkが空文字を返した場合はTTSをスキップする`() = runTest {
        coEvery { spotifyService.getQueue() } returns listOf(nextTrack)
        coEvery { talkGeneratorService.generateTalk(nextTrack, any(), any()) } returns ""

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        controller.onTrackEnded(nextTrack)

        coVerify(exactly = 0) { spotifyService.pause() }
        coVerify(exactly = 0) { ttsService.speak(any()) }
    }

    @Test
    fun `TTS再生前にSpotifyをpauseしTTS完了後にresumeする`() = runTest {
        val expectedTalk = "次はNext Artistの「Next Track」です。"
        coEvery { spotifyService.getQueue() } returns listOf(nextTrack)
        coEvery { talkGeneratorService.generateTalk(nextTrack, any(), any()) } returns expectedTalk

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        controller.onTrackEnded(nextTrack)

        coVerify(exactly = 1) { spotifyService.pause() }
        coVerify(exactly = 1) { spotifyService.resume() }
    }

    @Test
    fun `TTS再生中に例外が発生してもresumeが必ず呼ばれる`() = runTest {
        val expectedTalk = "次はNext Artistの「Next Track」です。"
        coEvery { spotifyService.getQueue() } returns listOf(nextTrack)
        coEvery { talkGeneratorService.generateTalk(nextTrack, any(), any()) } returns expectedTalk
        coEvery { ttsService.speak(any()) } throws RuntimeException("TTS error")

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        runCatching { controller.onTrackEnded(nextTrack) }

        coVerify(exactly = 1) { spotifyService.resume() }
    }

    @Test
    fun `キューに複数曲ある場合は先頭3曲分のトークを生成する`() = runTest {
        val track2 = TrackInfo("Track 2", "Artist 2", "Album 2")
        val track3 = TrackInfo("Track 3", "Artist 3", "Album 3")
        coEvery { spotifyService.getQueue() } returns listOf(nextTrack, track2, track3)
        coEvery { talkGeneratorService.generateTalk(any(), any(), any()) } returns "トーク"

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        coVerify(exactly = 1) { talkGeneratorService.generateTalk(nextTrack, any(), any()) }
        coVerify(exactly = 1) { talkGeneratorService.generateTalk(track2, any()) }
        coVerify(exactly = 1) { talkGeneratorService.generateTalk(track3, any()) }
    }
}
