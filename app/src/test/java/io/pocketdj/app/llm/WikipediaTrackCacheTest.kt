package io.pocketdj.app.llm

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class WikipediaTrackCacheTest {

    @get:Rule
    val tmpDir = TemporaryFolder()

    private lateinit var cache: WikipediaTrackCache

    @Before
    fun setUp() {
        cache = WikipediaTrackCache(tmpDir.root)
    }

    @Test
    fun `put後にgetで同じ文字列を返す`() = runBlocking {
        cache.put("夜に駆ける", "YOASOBI", "夜に駆けるの解説テキスト")
        assertEquals("夜に駆けるの解説テキスト", cache.get("夜に駆ける", "YOASOBI"))
    }

    @Test
    fun `未登録キーはnullを返す`() = runBlocking {
        assertNull(cache.get("存在しない曲", "存在しないアーティスト"))
    }

    @Test
    fun `TTL期限切れのエントリはnullを返す`() = runBlocking {
        cache.put("夜に駆ける", "YOASOBI", "テキスト")

        val expiredFile = File(tmpDir.root, "wikipedia_track_cache.json")
        val json = expiredFile.readText()
            .replace(Regex("\"cachedAt\":\\d+"), "\"cachedAt\":1")
        expiredFile.writeText(json)

        val freshCache = WikipediaTrackCache(tmpDir.root)
        assertNull(freshCache.get("夜に駆ける", "YOASOBI"))
    }

    @Test
    fun `異なるアーティストの同名曲は別キーとして保存される`() = runBlocking {
        cache.put("Yesterday", "Beatles", "Beatles版解説")
        cache.put("Yesterday", "Other Artist", "その他版解説")
        assertEquals("Beatles版解説", cache.get("Yesterday", "Beatles"))
        assertEquals("その他版解説", cache.get("Yesterday", "Other Artist"))
    }

    @Test
    fun `アプリ再起動後もデータが永続する`() = runBlocking {
        cache.put("夜に駆ける", "YOASOBI", "永続テスト")

        val reloaded = WikipediaTrackCache(tmpDir.root)
        assertEquals("永続テスト", reloaded.get("夜に駆ける", "YOASOBI"))
    }

    @Test
    fun `MAX_ENTRIES超過時に古いエントリが削除される`() = runBlocking {
        val smallCache = WikipediaTrackCache(tmpDir.root, maxEntries = 2)
        smallCache.put("曲A", "artist", "textA")
        smallCache.put("曲B", "artist", "textB")
        smallCache.put("曲C", "artist", "textC")

        assertNull(smallCache.get("曲A", "artist"))
        assertEquals("textB", smallCache.get("曲B", "artist"))
        assertEquals("textC", smallCache.get("曲C", "artist"))
    }
}
