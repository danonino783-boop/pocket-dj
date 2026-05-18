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
        controller = PlaybackController(spotifyService, talkGeneratorService, ttsService)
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
    fun `getNextTrackがnullを返した場合はcurrentTrackでフォールバックしてトークを生成する`() = runTest {
        val fallbackTalk = "現在再生中: Current Track"
        coEvery { spotifyService.getNextTrack() } returns null
        coEvery { talkGeneratorService.generateTalk(currentTrack) } returns fallbackTalk

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        controller.onTrackEnded()

        coVerify(exactly = 1) { talkGeneratorService.generateTalk(currentTrack) }
        coVerify(exactly = 1) { ttsService.speak(fallbackTalk) }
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
    fun `TTS再生前にSpotifyをpauseしTTS完了後にresumeする`() = runTest {
        val expectedTalk = "次はNext Artistの「Next Track」です。"
        coEvery { spotifyService.getNextTrack() } returns nextTrack
        coEvery { talkGeneratorService.generateTalk(nextTrack) } returns expectedTalk

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        controller.onTrackEnded()

        coVerify(exactly = 1) { spotifyService.pause() }
        coVerify(exactly = 1) { spotifyService.resume() }
    }

    @Test
    fun `TTS再生中に例外が発生してもresumeが必ず呼ばれる`() = runTest {
        val expectedTalk = "次はNext Artistの「Next Track」です。"
        coEvery { spotifyService.getNextTrack() } returns nextTrack
        coEvery { talkGeneratorService.generateTalk(nextTrack) } returns expectedTalk
        coEvery { ttsService.speak(any()) } throws RuntimeException("TTS error")

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        runCatching { controller.onTrackEnded() }

        coVerify(exactly = 1) { spotifyService.resume() }
    }
}
