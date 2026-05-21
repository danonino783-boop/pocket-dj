package io.pocketdj.app.llm

import io.pocketdj.app.spotify.TrackInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val MAX_SIZE = 5
// トラック遷移は通常3〜5分以内に発生する。それ以上経過した DJ トークは
// 再接続後の誤再生（Spotify 自動再生・長時間停止後の復帰）を防ぐため破棄する
private const val TTL_MS = 5 * 60 * 1_000L

class TalkCache {
    private val mutex = Mutex()
    private data class Entry(val talk: String, val createdAt: Long = System.currentTimeMillis())
    private val map = LinkedHashMap<String, Entry>(8, 0.75f)

    private val _keysFlow = MutableStateFlow<Set<String>>(emptySet())
    val keysFlow: StateFlow<Set<String>> = _keysFlow.asStateFlow()

    fun key(track: TrackInfo) =
        track.uri.takeIf { it.isNotBlank() } ?: "${track.title}::${track.artist}"

    suspend fun get(track: TrackInfo): String? = mutex.withLock {
        val entry = map[key(track)] ?: return@withLock null
        if (System.currentTimeMillis() - entry.createdAt > TTL_MS) {
            map.remove(key(track))
            _keysFlow.value = map.keys.toSet()
            return@withLock null
        }
        entry.talk
    }

    suspend fun getByKey(key: String): String? = mutex.withLock {
        val entry = map[key] ?: return@withLock null
        if (System.currentTimeMillis() - entry.createdAt > TTL_MS) {
            map.remove(key)
            _keysFlow.value = map.keys.toSet()
            return@withLock null
        }
        entry.talk
    }

    suspend fun put(track: TrackInfo, talk: String) = mutex.withLock {
        val k = key(track)
        if (map.size >= MAX_SIZE && !map.containsKey(k)) {
            map.remove(map.keys.first())
        }
        map[k] = Entry(talk)
        _keysFlow.value = map.keys.toSet()
    }

    suspend fun remove(track: TrackInfo) = mutex.withLock {
        map.remove(key(track))
        _keysFlow.value = map.keys.toSet()
    }

    suspend fun invalidateExcept(validTracks: List<TrackInfo>) = mutex.withLock {
        val validKeys = validTracks.map { key(it) }.toSet()
        map.keys.retainAll(validKeys)
        _keysFlow.value = map.keys.toSet()
    }
}
