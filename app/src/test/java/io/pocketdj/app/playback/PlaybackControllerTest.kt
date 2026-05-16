package io.pocketdj.app.playback

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.pocketdj.app.llm.TalkGeneratorService
import io.pocketdj.app.spotify.SpotifyService
import io.pocketdj.app.spotify.TrackInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackControllerTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var spotifyService: SpotifyService
    private lateinit var talkGeneratorService: TalkGeneratorService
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
        controller = PlaybackController(spotifyService, talkGeneratorService)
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

        val playedTalks = mutableListOf<String>()
        controller.onTrackEnded { talk -> playedTalks.add(talk) }

        coVerify(exactly = 1) { spotifyService.pause() }
        coVerify(exactly = 1) { spotifyService.resume() }
        assertEquals(listOf(expectedTalk), playedTalks)
    }

    @Test
    fun `バッファなしの場合はSpotify停止せずそのまま通過する`() = runTest {
        val playedTalks = mutableListOf<String>()
        controller.onTrackEnded { talk -> playedTalks.add(talk) }

        coVerify(exactly = 0) { spotifyService.pause() }
        coVerify(exactly = 0) { spotifyService.resume() }
        assertEquals(emptyList<String>(), playedTalks)
    }

    @Test
    fun `generateTalkが空文字を返した場合はTTSをスキップする`() = runTest {
        coEvery { talkGeneratorService.generateTalk(sampleTrack) } returns ""

        controller.onTrackStarted(sampleTrack)
        advanceUntilIdle()

        val playedTalks = mutableListOf<String>()
        controller.onTrackEnded { talk -> playedTalks.add(talk) }

        coVerify(exactly = 0) { spotifyService.pause() }
        assertEquals(emptyList<String>(), playedTalks)
    }
}
