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
            it.contains("アルバム『A Night at the Opera』より、")
        }
        assertTrue("album タイプのとき アルバム名入りバリアントが生成される", hasAlbumVariant)
    }

    @Test
    fun `albumType が single のとき フォールバックに シングルより を含む`() = runTest {
        val context = mockk<android.content.Context>(relaxed = true)
        val service = TalkGeneratorService(context)
        val track = sampleTrack.copy(albumType = "single")

        val results = (1..30).map { service.generateTalk(track) }
        val hasSingleVariant = results.any { it.contains("シングル") }
        assertTrue("single タイプのとき シングル バリアントが生成される", hasSingleVariant)
    }

    @Test
    fun `albumType が null のとき フォールバックはアーティスト名と曲名を含む`() = runTest {
        val context = mockk<android.content.Context>(relaxed = true)
        val service = TalkGeneratorService(context)

        val result = service.generateTalk(sampleTrack)
        assertTrue(result.contains("Queen"))
        assertTrue(result.contains("Bohemian Rhapsody"))
    }

    @Test
    fun `出身地がMusicMetaに含まれてもフォールバックに出身地情報は含まれない`() = runTest {
        val context = mockk<android.content.Context>(relaxed = true)
        val service = TalkGeneratorService(context)
        val meta = io.pocketdj.app.music.MusicMeta(
            releaseYear = 1975,
            artistCountry = "GB",
            tags = emptyList(),
        )

        val results = (1..30).map { service.generateTalk(sampleTrack, meta) }
        assertFalse("出身地情報が含まれない", results.any { it.contains("イギリス") })
    }

    @Test
    fun `当年リリースのトラックはフォールバックに年月が含まれることがある`() = runTest {
        val context = mockk<android.content.Context>(relaxed = true)
        val service = TalkGeneratorService(context)
        val currentYear = java.time.LocalDate.now().year
        val currentMonth = java.time.LocalDate.now().monthValue
        val track = sampleTrack.copy(releaseDate = "$currentYear-${"%02d".format(currentMonth)}-01")

        val results = (1..50).map { service.generateTalk(track) }
        val hasRecentVariant = results.any { it.contains("${currentYear}年${currentMonth}月") }
        assertTrue("当年リリースのとき年月入りバリアントが生成される", hasRecentVariant)
    }

    @Test
    fun `6ヶ月以上前のリリースは年月付き定型文が生成されない`() = runTest {
        val context = mockk<android.content.Context>(relaxed = true)
        val service = TalkGeneratorService(context)
        val oldDate = java.time.LocalDate.now().minusMonths(7)
        val track = sampleTrack.copy(releaseDate = oldDate.toString())

        val results = (1..50).map { service.generateTalk(track) }
        val year = oldDate.year
        val month = oldDate.monthValue
        assertFalse("7ヶ月以上前のリリースは年月入りバリアントが生成されない", results.any { it.contains("${year}年${month}月") })
    }
}
