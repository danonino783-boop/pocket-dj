package io.pocketdj.app.llm

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

private const val TAG = "PersistentTalkCache"
private const val FILE_NAME = "talk_cache.json"
private const val TTL_MS = 30L * 24 * 60 * 60 * 1_000  // 30日
private const val MAX_ENTRIES = 200

/**
 * LLM生成済みDJトークをアプリ内ファイル（filesDir/talk_cache.json）に永続化するキャッシュ。
 * フォールバックテキストは保存しない。TTL=30日、最大200件（超過時は最古エントリを削除）。
 * 初回ロード後はオンメモリコピーを使うためファイルI/Oは put 時のみ発生する。
 */
class PersistentTalkCache(context: Context) {

    private val file = File(context.filesDir, FILE_NAME)
    private val mutex = Mutex()
    private var memCache: MutableMap<String, JSONObject>? = null

    suspend fun get(key: String): String? = mutex.withLock {
        val map = loadMap()
        val entry = map[key] ?: return@withLock null
        if (System.currentTimeMillis() - entry.optLong("generatedAt") > TTL_MS) {
            map.remove(key)
            return@withLock null
        }
        entry.optString("talk").takeIf { it.isNotBlank() }
    }

    suspend fun put(key: String, talk: String) = mutex.withLock {
        val map = loadMap()
        map[key] = JSONObject().apply {
            put("talk", talk)
            put("generatedAt", System.currentTimeMillis())
        }
        evict(map)
        saveMap(map)
        Log.d(TAG, "保存: $key (計${map.size}件)")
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
            .sortedBy { it.value.optLong("generatedAt") }
            .take(map.size - MAX_ENTRIES)
        toRemove.forEach { map.remove(it.key) }
        Log.d(TAG, "古いエントリを${toRemove.size}件削除")
    }
}
