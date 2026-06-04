package io.pocketdj.app.llm

import io.pocketdj.app.spotify.TrackInfo
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class TalkCacheTest {

    private val track = TrackInfo(uri = "spotify:track:abc", title = "Test Song", artist = "Test Artist", album = "Test Album")
    private val talk = "次はTest Artistの「Test Song」です。"

    @Test
    fun `put後にgetで取得できる`() = runTest {
        val cache = TalkCache()
        cache.put(track, talk)
        assertEquals(talk, cache.get(track))
    }

    @Test
    fun `存在しないキーはnullを返す`() = runTest {
        val cache = TalkCache()
        assertNull(cache.get(track))
    }

    @Test
    fun `remove後はnullを返す`() = runTest {
        val cache = TalkCache()
        cache.put(track, talk)
        cache.remove(track)
        assertNull(cache.get(track))
    }

    @Test
    fun `MAX_SIZE超過時に古いエントリが削除される`() = runTest {
        val cache = TalkCache()
        val tracks = (1..6).map { i ->
            TrackInfo(uri = "spotify:track:$i", title = "Song $i", artist = "Artist", album = "Album")
        }
        tracks.forEach { cache.put(it, "talk for ${it.title}") }
        // 1番目（最古）は削除されているはず
        assertNull(cache.get(tracks[0]))
        // 2〜6番目は残っているはず
        for (i in 1..5) assertNotNull(cache.get(tracks[i]))
    }

    @Test
    fun `uriが空の場合はtitle+artistをキーとして使用する`() = runTest {
        val cache = TalkCache()
        val noUri = TrackInfo(uri = "", title = "No URI Song", artist = "Some Artist", album = "Album")
        cache.put(noUri, talk)
        assertEquals(talk, cache.get(noUri))
    }

    @Test
    fun `keysFlowにはput済みのキーが含まれる`() = runTest {
        val cache = TalkCache()
        cache.put(track, talk)
        val key = cache.key(track)
        assert(cache.keysFlow.value.contains(key))
    }

    @Test
    fun `getByKeyで指定キーが取得できる`() = runTest {
        val cache = TalkCache()
        cache.put(track, talk)
        val key = cache.key(track)
        assertEquals(talk, cache.getByKey(key))
    }
}
