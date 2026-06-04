package io.pocketdj.app.radio

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "MusicYearRepository"
private const val ASSET_FILE = "music_year_data.json"

@Singleton
class MusicYearRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private val data: Map<Int, MusicYearInfo> by lazy { load() }

    fun get(year: Int): MusicYearInfo? = data[year]

    private fun load(): Map<Int, MusicYearInfo> {
        return try {
            val json = context.assets.open(ASSET_FILE).bufferedReader().readText()
            val root = JSONObject(json)
            val result = mutableMapOf<Int, MusicYearInfo>()
            root.keys().forEach { key ->
                val year = key.toIntOrNull() ?: return@forEach
                val obj = root.optJSONObject(key) ?: return@forEach
                val events = obj.optJSONArray("events")?.let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
                } ?: emptyList()
                val ranking = obj.optJSONArray("ranking")?.let { arr ->
                    (0 until arr.length()).mapNotNull { i ->
                        val t = arr.optJSONObject(i) ?: return@mapNotNull null
                        RankedTrack(
                            rank = t.optInt("rank", i + 1),
                            artist = t.optString("artist"),
                            title = t.optString("title"),
                        )
                    }
                } ?: emptyList()
                result[year] = MusicYearInfo(events = events, singleRanking = ranking)
            }
            Log.d(TAG, "読み込み完了: ${result.size}年分")
            result
        } catch (e: Exception) {
            Log.w(TAG, "読み込み失敗: ${e.message}")
            emptyMap()
        }
    }
}
