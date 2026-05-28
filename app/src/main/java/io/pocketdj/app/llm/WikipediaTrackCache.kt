package io.pocketdj.app.llm

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

private const val TAG = "WikipediaTrackCache"
private const val FILE_NAME = "wikipedia_track_cache.json"
private const val TTL_MS = 365L * 24 * 60 * 60 * 1_000  // 1年
private const val DEFAULT_MAX_ENTRIES = 500

/**
 * 曲固有のWikipediaコンテキストをディスクに永続化するキャッシュ。
 * キー: "title::artist"。TTL=1年、最大500件。WikipediaArtistCacheと同一パターン。
 */
class WikipediaTrackCache internal constructor(
    private val cacheDir: File,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val ttlMs: Long = TTL_MS,
) {
    constructor(context: Context) : this(context.filesDir)

    private val file = File(cacheDir, FILE_NAME)
    private val mutex = Mutex()
    private var memCache: MutableMap<String, JSONObject>? = null

    private fun key(title: String, artist: String) = "$title::$artist"

    suspend fun get(title: String, artist: String): String? = mutex.withLock {
        val map = loadMap()
        val entry = map[key(title, artist)] ?: return@withLock null
        if (System.currentTimeMillis() - entry.optLong("cachedAt") > ttlMs) {
            map.remove(key(title, artist))
            return@withLock null
        }
        entry.optString("context").takeIf { it.isNotBlank() }
    }

    suspend fun put(title: String, artist: String, context: String) = mutex.withLock {
        val map = loadMap()
        map[key(title, artist)] = JSONObject().apply {
            put("context", context)
            put("cachedAt", System.currentTimeMillis())
        }
        evict(map)
        saveMap(map)
        Log.d(TAG, "保存: $title / $artist (計${map.size}件)")
    }

    private suspend fun loadMap(): MutableMap<String, JSONObject> {
        memCache?.let { return it }
        return withContext(Dispatchers.IO) {
            if (!file.exists()) {
                return@withContext mutableMapOf<String, JSONObject>().also { memCache = it }
            }
            try {
                val root = JSONObject(file.readText())
                val map = mutableMapOf<String, JSONObject>()
                root.keys().forEach { k -> map[k] = root.getJSONObject(k) }
                map.also { memCache = it }
            } catch (e: Exception) {
                Log.w(TAG, "読み込み失敗、空で初期化: ${e.message}")
                mutableMapOf<String, JSONObject>().also { memCache = it }
            }
        }
    }

    private suspend fun saveMap(map: Map<String, JSONObject>) = withContext(Dispatchers.IO) {
        try {
            val root = JSONObject()
            map.forEach { (k, v) -> root.put(k, v) }
            file.writeText(root.toString())
        } catch (e: Exception) {
            Log.w(TAG, "書き込み失敗: ${e.message}")
        }
    }

    private fun evict(map: MutableMap<String, JSONObject>) {
        if (map.size <= maxEntries) return
        val toRemove = map.entries
            .sortedBy { it.value.optLong("cachedAt") }
            .take(map.size - maxEntries)
        toRemove.forEach { map.remove(it.key) }
        Log.d(TAG, "古いエントリを${toRemove.size}件削除")
    }
}
