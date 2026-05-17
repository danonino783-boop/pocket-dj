package io.pocketdj.app.playback

import io.mockk.*
import io.pocketdj.app.llm.TalkGeneratorService
import io.pocketdj.app.spotify.SpotifyService
import io.pocketdj.app.spotify.TrackInfo
import io.pocketdj.app.tts.TtsService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
    private lateinit var audioFocusHelper: AudioFocusHelper
    private lateinit var controller: PlaybackController

    private val sampleTrack = TrackInfo(
        title = "Test Track",
        artist = "Test Artist",
        album = "Test Album",
        genre = "Pop",
        popularity = 75,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        spotifyService = mockk(relaxed = true)
        talkGeneratorService = mockk(relaxed = true)
        ttsService = mockk(relaxed = true)
        audioFocusHelper = mockk(relaxed = true)
        every { audioFocusHelper.requestFocus() } returns true
        controller = PlaybackController(spotifyService, talkGeneratorService, ttsService, audioFocusHelper)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `バッファありの場合はSpotify停止→TTS再生→Spotify再開の順に実行される`() = runTest {
        val expectedTalk = "次はTest Artistの「Test Track」です。"
        coEvery { talkGeneratorService.generateTalk(sampleTrack) } returns expectedTalk

        controller.onTrackStarted(sampleTrack)
        advanceUntilIdle()

        controller.onTrackEnded()

        coVerify(exactly = 1) { spotifyService.pause() }
        coVerify(exactly = 1) { ttsService.speak(expectedTalk) }
        coVerify(exactly = 1) { spotifyService.resume() }
    }

    @Test
    fun `バッファなしの場合はSpotify停止せずそのまま通過する`() = runTest {
        controller.onTrackEnded()

        coVerify(exactly = 0) { spotifyService.pause() }
        coVerify(exactly = 0) { spotifyService.resume() }
        coVerify(exactly = 0) { ttsService.speak(any()) }
    }

    @Test
    fun `generateTalkが空文字を返した場合はTTSをスキップする`() = runTest {
        coEvery { talkGeneratorService.generateTalk(sampleTrack) } returns ""

        controller.onTrackStarted(sampleTrack)
        advanceUntilIdle()

        controller.onTrackEnded()

        coVerify(exactly = 0) { spotifyService.pause() }
        coVerify(exactly = 0) { ttsService.speak(any()) }
    }

    @Test
    fun `AudioFocus取得失敗の場合はTTSをスキップする`() = runTest {
        val expectedTalk = "次はTest Artistの「Test Track」です。"
        coEvery { talkGeneratorService.generateTalk(sampleTrack) } returns expectedTalk
        every { audioFocusHelper.requestFocus() } returns false

        controller.onTrackStarted(sampleTrack)
        advanceUntilIdle()

        controller.onTrackEnded()

        coVerify(exactly = 0) { spotifyService.pause() }
        coVerify(exactly = 0) { ttsService.speak(any()) }
        verify(exactly = 0) { audioFocusHelper.abandonFocus() }
    }

    @Test
    fun `バッファありTTS再生後にabandonFocusが呼ばれる`() = runTest {
        val expectedTalk = "次はTest Artistの「Test Track」です。"
        coEvery { talkGeneratorService.generateTalk(sampleTrack) } returns expectedTalk

        controller.onTrackStarted(sampleTrack)
        advanceUntilIdle()

        controller.onTrackEnded()

        verify(exactly = 1) { audioFocusHelper.abandonFocus() }
    }

    @Test
    fun `TTS再生中に例外が発生してもabandonFocusが必ず呼ばれる`() = runTest {
        val expectedTalk = "次はTest Artistの「Test Track」です。"
        coEvery { talkGeneratorService.generateTalk(sampleTrack) } returns expectedTalk
        coEvery { ttsService.speak(any()) } throws RuntimeException("TTS error")

        controller.onTrackStarted(sampleTrack)
        advanceUntilIdle()

        runCatching { controller.onTrackEnded() }

        verify(exactly = 1) { audioFocusHelper.abandonFocus() }
    }
}
