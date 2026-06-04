package io.pocketdj.app.llm

import io.mockk.mockk
import io.pocketdj.app.spotify.TrackInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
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

    // ─── 重複生成防止 ────────────────────────────────────────────────

    @Test
    fun `同一キーへの並行呼び出しはgenerateTalkを1回のみ実行する`() = runTest(UnconfinedTestDispatcher()) {
        val context = mockk<android.content.Context>(relaxed = true)
        var callCount = 0
        val service = object : TalkGeneratorService(context) {
            override suspend fun generateTalk(
                nextTrack: TrackInfo,
                meta: io.pocketdj.app.music.MusicMeta?,
                richContext: String?,
                musicYearInfo: io.pocketdj.app.radio.MusicYearInfo?,
            ): String {
                delay(10) // 他のコルーチンが pendingGenerations を確認できるよう一時停止
                callCount++
                return "generated: ${nextTrack.title}"
            }
        }

        val key = "spotify:track:test123"
        val results = (1..3).map {
            async { service.generateTalkDeduped(key, sampleTrack) }
        }.awaitAll()

        assertEquals("生成は1回のみ", 1, callCount)
        assertTrue("全ての呼び出しが同じ結果を受け取る", results.all { it == "generated: Bohemian Rhapsody" })
    }

    @Test
    fun `異なるキーは独立して生成される`() = runTest {
        val context = mockk<android.content.Context>(relaxed = true)
        var callCount = 0
        val service = object : TalkGeneratorService(context) {
            override suspend fun generateTalk(
                nextTrack: TrackInfo,
                meta: io.pocketdj.app.music.MusicMeta?,
                richContext: String?,
                musicYearInfo: io.pocketdj.app.radio.MusicYearInfo?,
            ): String {
                callCount++
                return "generated: ${nextTrack.title}"
            }
        }

        service.generateTalkDeduped("key1", sampleTrack)
        service.generateTalkDeduped("key2", sampleTrack.copy(title = "Another Song"))

        assertEquals("キーが異なれば各々1回生成", 2, callCount)
    }
}
