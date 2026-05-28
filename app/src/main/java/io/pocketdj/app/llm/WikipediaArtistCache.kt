package io.pocketdj.app.llm

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

private const val TAG = "WikipediaArtistCache"
private const val FILE_NAME = "wikipedia_artist_cache.json"
private const val TTL_MS = 365L * 24 * 60 * 60 * 1_000  // 1年
private const val MAX_ENTRIES = 500

/**
 * アーティスト Wikipedia コンテキストをアプリ内ファイルに永続化するキャッシュ。
 * TTL=1年、最大500件（超過時は最古エントリを削除）。
 * PersistentTalkCache と同一パターン。
 */
class WikipediaArtistCache(context: Context) {

    private val file = File(context.filesDir, FILE_NAME)
    private val mutex = Mutex()
    private var memCache: MutableMap<String, JSONObject>? = null

    /** キャッシュヒットなら context 文字列を返す。期限切れ・未登録は null。 */
    suspend fun get(artistName: String): String? = mutex.withLock {
        val map = loadMap()
        val entry = map[artistName] ?: return@withLock null
        if (System.currentTimeMillis() - entry.optLong("cachedAt") > TTL_MS) {
            map.remove(artistName)
            return@withLock null
        }
        entry.optString("context").takeIf { it.isNotBlank() }
    }

    /** キャッシュに保存する。 */
    suspend fun put(artistName: String, context: String) = mutex.withLock {
        val map = loadMap()
        map[artistName] = JSONObject().apply {
            put("context", context)
            put("cachedAt", System.currentTimeMillis())
        }
        evict(map)
        saveMap(map)
        Log.d(TAG, "保存: $artistName (計${map.size}件)")
    }

    /** TTL内の全アーティスト名を返す（ARTIST テーマ候補選択用）。 */
    suspend fun getAllArtistNames(): List<String> = mutex.withLock {
        val map = loadMap()
        val now = System.currentTimeMillis()
        map.entries
            .filter { now - it.value.optLong("cachedAt") <= TTL_MS }
            .map { it.key }
    }

    /** 有効なキャッシュエントリが存在するか確認（フェッチスキップ判定用）。 */
    suspend fun contains(artistName: String): Boolean = mutex.withLock {
        val map = loadMap()
        val entry = map[artistName] ?: return@withLock false
        System.currentTimeMillis() - entry.optLong("cachedAt") <= TTL_MS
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
