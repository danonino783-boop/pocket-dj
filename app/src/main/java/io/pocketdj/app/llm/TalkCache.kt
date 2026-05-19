package io.pocketdj.app.llm

import io.pocketdj.app.spotify.TrackInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val MAX_SIZE = 5

class TalkCache {
    private val mutex = Mutex()
    private val map = LinkedHashMap<String, String>(8, 0.75f)

    private val _keysFlow = MutableStateFlow<Set<String>>(emptySet())
    val keysFlow: StateFlow<Set<String>> = _keysFlow.asStateFlow()

    fun key(track: TrackInfo) =
        track.uri.takeIf { it.isNotBlank() } ?: "${track.title}::${track.artist}"

    suspend fun get(track: TrackInfo): String? = mutex.withLock { map[key(track)] }

    suspend fun getByKey(key: String): String? = mutex.withLock { map[key] }

    suspend fun put(track: TrackInfo, talk: String) = mutex.withLock {
        val k = key(track)
        if (map.size >= MAX_SIZE && !map.containsKey(k)) {
            map.remove(map.keys.first())
        }
        map[k] = talk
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
