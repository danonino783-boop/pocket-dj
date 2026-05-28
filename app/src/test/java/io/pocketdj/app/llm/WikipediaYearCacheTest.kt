package io.pocketdj.app.llm

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class WikipediaYearCacheTest {

    @get:Rule
    val tmpDir = TemporaryFolder()

    private lateinit var cache: WikipediaYearCache

    @Before
    fun setUp() {
        cache = WikipediaYearCache(tmpDir.root)
    }

    @Test
    fun `put後にgetで同じ文字列を返す`() = runBlocking {
        cache.put(1990, "1990年の出来事テキスト")
        assertEquals("1990年の出来事テキスト", cache.get(1990))
    }

    @Test
    fun `未登録の年はnullを返す`() = runBlocking {
        assertNull(cache.get(1990))
    }

    @Test
    fun `異なる年は別キーとして保存される`() = runBlocking {
        cache.put(1990, "1990年テキスト")
        cache.put(2000, "2000年テキスト")
        assertEquals("1990年テキスト", cache.get(1990))
        assertEquals("2000年テキスト", cache.get(2000))
    }

    @Test
    fun `アプリ再起動後もデータが永続する`() = runBlocking {
        cache.put(1990, "永続テスト")

        val reloaded = WikipediaYearCache(tmpDir.root)
        assertEquals("永続テスト", reloaded.get(1990))
    }

    @Test
    fun `TTL期限切れのエントリはnullを返す`() = runBlocking {
        cache.put(1990, "テキスト")

        val expiredFile = File(tmpDir.root, "wikipedia_year_cache.json")
        val json = expiredFile.readText()
            .replace(Regex("\"cachedAt\":\\d+"), "\"cachedAt\":1")
        expiredFile.writeText(json)

        val freshCache = WikipediaYearCache(tmpDir.root)
        assertNull(freshCache.get(1990))
    }
}
