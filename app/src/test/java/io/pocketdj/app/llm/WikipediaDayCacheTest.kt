package io.pocketdj.app.llm

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class WikipediaDayCacheTest {

    @get:Rule
    val tmpDir = TemporaryFolder()

    private lateinit var cache: WikipediaDayCache

    @Before
    fun setUp() {
        cache = WikipediaDayCache(tmpDir.root)
    }

    @Test
    fun `put後にgetで同じ文字列を返す`() = runBlocking {
        cache.put(5, 29, "5月29日の記念日テキスト")
        assertEquals("5月29日の記念日テキスト", cache.get(5, 29))
    }

    @Test
    fun `未登録の月日はnullを返す`() = runBlocking {
        assertNull(cache.get(12, 31))
    }

    @Test
    fun `異なる月日は別キーとして保存される`() = runBlocking {
        cache.put(1, 1, "元旦テキスト")
        cache.put(12, 25, "クリスマステキスト")
        assertEquals("元旦テキスト", cache.get(1, 1))
        assertEquals("クリスマステキスト", cache.get(12, 25))
        assertNull(cache.get(1, 2))
    }

    @Test
    fun `アプリ再起動後もデータが永続する`() = runBlocking {
        cache.put(5, 29, "永続テスト")

        val reloaded = WikipediaDayCache(tmpDir.root)
        assertEquals("永続テスト", reloaded.get(5, 29))
    }

    @Test
    fun `TTL期限切れのエントリはnullを返す`() = runBlocking {
        cache.put(5, 29, "テキスト")

        val expiredFile = File(tmpDir.root, "wikipedia_day_cache.json")
        val json = expiredFile.readText()
            .replace(Regex("\"cachedAt\":\\d+"), "\"cachedAt\":1")
        expiredFile.writeText(json)

        val freshCache = WikipediaDayCache(tmpDir.root)
        assertNull(freshCache.get(5, 29))
    }
}
