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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
    fun `isReady が false のとき generateTalk はフォールバック定型文を返す`() = runTest {
        val context = mockk<android.content.Context>(relaxed = true)
        val service = TalkGeneratorService(context)

        val result = service.generateTalk(sampleTrack)

        assertTrue("フォールバックにアーティスト名を含む", result.contains("Queen"))
        assertTrue("フォールバックに曲名を含む", result.contains("Bohemian Rhapsody"))
    }

    @Test
    fun `close() を呼んでも isReady は false のまま`() {
        val context = mockk<android.content.Context>(relaxed = true)
        val service = TalkGeneratorService(context)
        service.close()
        assertFalse(service.isReady)
    }

    @Test
    fun `albumType が album のとき フォールバックにアルバム名と アルバムより を含む`() = runTest {
        val context = mockk<android.content.Context>(relaxed = true)
        val service = TalkGeneratorService(context)
        val track = sampleTrack.copy(albumType = "album")

        // albumType バリアントが選ばれるまで複数回試行（ランダム選択のため）
        val results = (1..30).map { service.generateTalk(track) }
        val hasAlbumVariant = results.any {
            it.contains("アルバム『A Night at the Opera』より")
        }
        assertTrue("album タイプのとき アルバム名入りバリアントが生成される", hasAlbumVariant)
    }

    @Test
    fun `albumType が single のとき フォールバックに シングルより を含む`() = runTest {
        val context = mockk<android.content.Context>(relaxed = true)
        val service = TalkGeneratorService(context)
        val track = sampleTrack.copy(albumType = "single")

        val results = (1..30).map { service.generateTalk(track) }
        val hasSingleVariant = results.any { it.contains("シングルより") }
        assertTrue("single タイプのとき シングルより バリアントが生成される", hasSingleVariant)
    }

    @Test
    fun `albumType が null のとき フォールバックはアーティスト名と曲名を含む`() = runTest {
        val context = mockk<android.content.Context>(relaxed = true)
        val service = TalkGeneratorService(context)

        val result = service.generateTalk(sampleTrack)
        assertTrue(result.contains("Queen"))
        assertTrue(result.contains("Bohemian Rhapsody"))
    }
}
