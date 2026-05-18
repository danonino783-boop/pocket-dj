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
        audioFocusHelper = mockk(relaxed = true)
        every { audioFocusHelper.requestFocus() } returns true
        controller = PlaybackController(spotifyService, talkGeneratorService, ttsService, audioFocusHelper)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `次曲情報を取得してトークを生成し再生時に読み上げる`() = runTest {
        val expectedTalk = "次はNext Artistの「Next Track」です。"
        coEvery { spotifyService.getNextTrack() } returns nextTrack
        coEvery { talkGeneratorService.generateTalk(nextTrack) } returns expectedTalk

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        controller.onTrackEnded()

        coVerify(exactly = 1) { spotifyService.getNextTrack() }
        coVerify(exactly = 1) { talkGeneratorService.generateTalk(nextTrack) }
        coVerify(exactly = 1) { ttsService.speak(expectedTalk) }
    }

    @Test
    fun `getNextTrackがnullを返した場合はトーク生成をスキップする`() = runTest {
        coEvery { spotifyService.getNextTrack() } returns null

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        controller.onTrackEnded()

        coVerify(exactly = 0) { talkGeneratorService.generateTalk(any()) }
        coVerify(exactly = 0) { ttsService.speak(any()) }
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
        coEvery { spotifyService.getNextTrack() } returns nextTrack
        coEvery { talkGeneratorService.generateTalk(nextTrack) } returns ""

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        controller.onTrackEnded()

        coVerify(exactly = 0) { spotifyService.pause() }
        coVerify(exactly = 0) { ttsService.speak(any()) }
    }

    @Test
    fun `AudioFocus取得失敗の場合はTTSをスキップする`() = runTest {
        val expectedTalk = "次はNext Artistの「Next Track」です。"
        coEvery { spotifyService.getNextTrack() } returns nextTrack
        coEvery { talkGeneratorService.generateTalk(nextTrack) } returns expectedTalk
        every { audioFocusHelper.requestFocus() } returns false

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        controller.onTrackEnded()

        coVerify(exactly = 0) { ttsService.speak(any()) }
        verify(exactly = 0) { audioFocusHelper.abandonFocus() }
    }

    @Test
    fun `TTS再生後にabandonFocusが呼ばれる`() = runTest {
        val expectedTalk = "次はNext Artistの「Next Track」です。"
        coEvery { spotifyService.getNextTrack() } returns nextTrack
        coEvery { talkGeneratorService.generateTalk(nextTrack) } returns expectedTalk

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        controller.onTrackEnded()

        verify(exactly = 1) { audioFocusHelper.abandonFocus() }
    }

    @Test
    fun `TTS再生中に例外が発生してもabandonFocusが必ず呼ばれる`() = runTest {
        val expectedTalk = "次はNext Artistの「Next Track」です。"
        coEvery { spotifyService.getNextTrack() } returns nextTrack
        coEvery { talkGeneratorService.generateTalk(nextTrack) } returns expectedTalk
        coEvery { ttsService.speak(any()) } throws RuntimeException("TTS error")

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        runCatching { controller.onTrackEnded() }

        verify(exactly = 1) { audioFocusHelper.abandonFocus() }
    }
}
