package io.pocketdj.app.llm

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

private const val TAG = "WikipediaDayCache"
private const val FILE_NAME = "wikipedia_day_cache.json"
private const val TTL_MS = 24L * 60 * 60 * 1_000  // 1日
private const val MAX_ENTRIES = 366

/**
 * 月日Wikipediaコンテキスト（記念日・できごと）をディスクに永続化するキャッシュ。
 * キー: "month_day"（例: "5_29"）。TTL=1日、最大366件。
 * 前年の新規記念日情報が記事に追記されるため、毎日再取得する。
 */
class WikipediaDayCache internal constructor(
    private val cacheDir: File,
    private val ttlMs: Long = TTL_MS,
) {
    constructor(context: Context) : this(context.filesDir)

    private val file = File(cacheDir, FILE_NAME)
    private val mutex = Mutex()
    private var memCache: MutableMap<String, JSONObject>? = null

    private fun key(month: Int, day: Int) = "${month}_${day}"

    suspend fun get(month: Int, day: Int): String? = mutex.withLock {
        val map = loadMap()
        val entry = map[key(month, day)] ?: return@withLock null
        if (System.currentTimeMillis() - entry.optLong("cachedAt") > ttlMs) {
            map.remove(key(month, day))
            return@withLock null
        }
        entry.optString("text").takeIf { it.isNotBlank() }
    }

    suspend fun put(month: Int, day: Int, text: String) = mutex.withLock {
        val map = loadMap()
        map[key(month, day)] = JSONObject().apply {
            put("text", text)
            put("cachedAt", System.currentTimeMillis())
        }
        evict(map)
        saveMap(map)
        Log.d(TAG, "保存: ${month}月${day}日 (計${map.size}件)")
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
        if (map.size <= MAX_ENTRIES) return
        val toRemove = map.entries
            .sortedBy { it.value.optLong("cachedAt") }
            .take(map.size - MAX_ENTRIES)
        toRemove.forEach { map.remove(it.key) }
        Log.d(TAG, "古いエントリを${toRemove.size}件削除")
    }
}
