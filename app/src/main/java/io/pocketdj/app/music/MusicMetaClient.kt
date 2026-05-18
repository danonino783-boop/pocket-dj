package io.pocketdj.app.music

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder

private const val TAG = "MusicMetaClient"
private const val USER_AGENT = "PocketDJ/1.0 (io.pocketdj.app)"
private const val RATE_LIMIT_DELAY_MS = 1_100L

class MusicMetaClient(
    private val httpClient: OkHttpClient,
    private val baseUrl: String = "https://musicbrainz.org/ws/2",
) {

    suspend fun fetch(title: String, artist: String): MusicMeta? = withContext(Dispatchers.IO) {
        try {
            val query = URLEncoder.encode("recording:\"$title\" AND artist:\"$artist\"", "UTF-8")
            val recordingJson = get("$baseUrl/recording?query=$query&fmt=json&limit=1")
                ?: return@withContext null

            val recordings = recordingJson.optJSONArray("recordings")
            if (recordings == null || recordings.length() == 0) {
                Log.d(TAG, "録音情報なし: $title / $artist")
                return@withContext null
            }

            val recording = recordings.getJSONObject(0)
            val releaseYear = extractReleaseYear(recording)
            val tags = extractTags(recording)
            val artistMbid = recording
                .optJSONArray("artist-credit")
                ?.optJSONObject(0)
                ?.optJSONObject("artist")
                ?.optString("id")
                ?.takeIf { it.isNotEmpty() }

            if (artistMbid == null) {
                return@withContext MusicMeta(releaseYear = releaseYear, artistCountry = null, tags = tags)
            }

            delay(RATE_LIMIT_DELAY_MS)

            val artistJson = get("$baseUrl/artist/$artistMbid?fmt=json")
            val country = artistJson?.optString("country")?.takeIf { it.isNotEmpty() }

            Log.d(TAG, "取得完了: $title / $artist → year=$releaseYear, country=$country, tags=$tags")
            MusicMeta(releaseYear = releaseYear, artistCountry = country, tags = tags)
        } catch (e: Exception) {
            Log.w(TAG, "MusicBrainz取得失敗 ($title / $artist): ${e.message}")
            null
        }
    }

    private fun extractReleaseYear(recording: JSONObject): Int? {
        val releases = recording.optJSONArray("releases") ?: return null
        for (i in 0 until releases.length()) {
            val date = releases.getJSONObject(i).optString("date")
            if (date.length >= 4) return date.substring(0, 4).toIntOrNull()
        }
        return null
    }

    private fun extractTags(recording: JSONObject): List<String> {
        val tagsArray = recording.optJSONArray("tags") ?: return emptyList()
        return (0 until tagsArray.length())
            .map { tagsArray.getJSONObject(it).optString("name") }
            .filter { it.isNotEmpty() }
            .take(5)
    }

    private fun get(url: String): JSONObject? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()
        val response = httpClient.newCall(request).execute()
        if (!response.isSuccessful) {
            Log.w(TAG, "HTTPエラー: ${response.code} - $url")
            return null
        }
        val body = response.body?.string() ?: return null
        return JSONObject(body)
    }
}
