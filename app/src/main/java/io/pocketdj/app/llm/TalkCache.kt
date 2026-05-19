package io.pocketdj.app.llm

import io.pocketdj.app.spotify.TrackInfo
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val MAX_SIZE = 5

class TalkCache {
    private val mutex = Mutex()
    private val map = LinkedHashMap<String, String>(8, 0.75f)

    private fun key(track: TrackInfo) =
        track.uri.takeIf { it.isNotBlank() } ?: "${track.title}::${track.artist}"

    suspend fun get(track: TrackInfo): String? = mutex.withLock { map[key(track)] }

    suspend fun put(track: TrackInfo, talk: String) = mutex.withLock {
        val k = key(track)
        if (map.size >= MAX_SIZE && !map.containsKey(k)) {
            map.remove(map.keys.first())
        }
        map[k] = talk
    }

    suspend fun remove(track: TrackInfo) = mutex.withLock { map.remove(key(track)) }

    suspend fun invalidateExcept(validTracks: List<TrackInfo>) = mutex.withLock {
        val validKeys = validTracks.map { key(it) }.toSet()
        map.keys.retainAll(validKeys)
    }
}
