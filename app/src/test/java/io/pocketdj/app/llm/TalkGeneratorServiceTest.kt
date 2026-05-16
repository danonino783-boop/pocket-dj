package io.pocketdj.app.llm

import io.mockk.mockk
import io.pocketdj.app.spotify.TrackInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TalkGeneratorServiceTest {

    private val testDispatcher = StandardTestDispatcher()

    private val sampleTrack = TrackInfo(
        title = "Bohemian Rhapsody",
        artist = "Queen",
        album = "A Night at the Opera",
        genre = "Rock",
        popularity = 95,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `初期状態では isReady が false`() {
        val context = mockk<android.content.Context>(relaxed = true)
        val service = TalkGeneratorService(context)
        assertFalse(service.isReady)
    }

    @Test
    fun `isReady が false のとき generateTalk は空文字を返す`() = runTest {
        val context = mockk<android.content.Context>(relaxed = true)
        val service = TalkGeneratorService(context)

        val result = service.generateTalk(sampleTrack)

        assertEquals("", result)
    }

    @Test
    fun `close() を呼んでも isReady は false のまま`() {
        val context = mockk<android.content.Context>(relaxed = true)
        val service = TalkGeneratorService(context)
        service.close()
        assertFalse(service.isReady)
    }
}
