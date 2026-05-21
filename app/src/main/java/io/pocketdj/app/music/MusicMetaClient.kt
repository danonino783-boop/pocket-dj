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

    suspend fun fetch(title: String, artist: String, knownReleaseYear: Int? = null): MusicMeta? = withContext(Dispatchers.IO) {
        try {
            // knownReleaseYear が提供されている場合は recording 検索をスキップしてアーティスト情報のみ取得する
            if (knownReleaseYear != null) {
                Log.d(TAG, "Spotifyからリリース年取得済み ($knownReleaseYear): recording検索スキップ → $title / $artist")
                val encoded = URLEncoder.encode("\"$artist\"", "UTF-8")
                val artistSearchJson = get("$baseUrl/artist?query=$encoded&fmt=json&limit=1")
                val artists = artistSearchJson?.optJSONArray("artists")
                val artistMbid = if (artists != null && artists.length() > 0)
                    artists.getJSONObject(0).optString("id").takeIf { it.isNotEmpty() }
                else null
                if (artistMbid == null) {
                    return@withContext MusicMeta(releaseYear = knownReleaseYear, artistCountry = null, tags = emptyList())
                }
                delay(RATE_LIMIT_DELAY_MS)
                val artistJson = get("$baseUrl/artist/$artistMbid?fmt=json&inc=aliases")
                val country = artistJson?.optString("country")?.takeIf { it.isNotEmpty() }
                val artistJaName = extractJaName(artistJson)
                Log.d(TAG, "取得完了(skip recording): $title / $artist → year=$knownReleaseYear, country=$country, jaName=$artistJaName")
                return@withContext MusicMeta(releaseYear = knownReleaseYear, artistCountry = country, tags = emptyList(), artistJaName = artistJaName)
            }

            val query = URLEncoder.encode("recording:\"$title\" AND artist:\"$artist\"", "UTF-8")
            val recordingJson = get("$baseUrl/recording?query=$query&fmt=json&limit=1")
                ?: return@withContext null

            val recordings = recordingJson.optJSONArray("recordings")
            if (recordings == null || recordings.length() == 0) {
                Log.d(TAG, "録音情報なし: $title / $artist → アーティスト単独検索にフォールバック")
                val artistJaName = fetchArtistJaName(artist)
                return@withContext if (artistJaName != null)
                    MusicMeta(releaseYear = null, artistCountry = null, tags = emptyList(), artistJaName = artistJaName)
                else null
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

            val artistJson = get("$baseUrl/artist/$artistMbid?fmt=json&inc=aliases")
            val country = artistJson?.optString("country")?.takeIf { it.isNotEmpty() }
            val artistJaName = extractJaName(artistJson)

            Log.d(TAG, "取得完了: $title / $artist → year=$releaseYear, country=$country, jaName=$artistJaName, tags=$tags")
            MusicMeta(releaseYear = releaseYear, artistCountry = country, tags = tags, artistJaName = artistJaName)
        } catch (e: Exception) {
            Log.w(TAG, "MusicBrainz取得失敗 ($title / $artist): ${e.message}")
            null
        }
    }

    private suspend fun fetchArtistJaName(artist: String): String? {
        return try {
            val encoded = URLEncoder.encode("\"$artist\"", "UTF-8")
            val json = get("$baseUrl/artist?query=$encoded&fmt=json&limit=1")
            if (json == null) { Log.w(TAG, "アーティスト検索: HTTPエラーまたはbodynull: $artist"); return null }
            val artists = json.optJSONArray("artists")
            if (artists == null || artists.length() == 0) { Log.d(TAG, "アーティスト検索: 0件: $artist"); return null }
            val firstArtist = artists.getJSONObject(0)
            val mbid = firstArtist.optString("id").takeIf { it.isNotEmpty() }
            Log.d(TAG, "アーティスト検索ヒット: ${firstArtist.optString("name")} mbid=$mbid")
            if (mbid == null) return null
            delay(RATE_LIMIT_DELAY_MS)
            val artistJson = get("$baseUrl/artist/$mbid?fmt=json&inc=aliases")
            if (artistJson == null) { Log.w(TAG, "アーティスト詳細: HTTPエラー: $mbid"); return null }
            val aliases = artistJson.optJSONArray("aliases")
            Log.d(TAG, "aliases件数: ${aliases?.length() ?: 0}")
            extractJaName(artistJson).also { Log.d(TAG, "アーティスト単独検索: $artist → $it") }
        } catch (e: Exception) {
            Log.w(TAG, "アーティスト単独検索失敗: $artist: ${e.message}")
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

    private fun extractJaAlias(artistJson: JSONObject?): String? {
        val aliases = artistJson?.optJSONArray("aliases") ?: return null
        for (i in 0 until aliases.length()) {
            val alias = aliases.getJSONObject(i)
            val locale = alias.optString("locale")
            val name = alias.optString("name").takeIf { it.isNotEmpty() } ?: continue
            if (locale == "ja") return name
        }
        return null
    }

    // aliases に ja locale がない場合、メインのアーティスト名が日本語ならそれを返す
    private fun extractJaName(artistJson: JSONObject?): String? {
        extractJaAlias(artistJson)?.let { return it }
        val mainName = artistJson?.optString("name")?.takeIf { it.isNotEmpty() } ?: return null
        return mainName.takeIf { name -> name.any { c -> c in '぀'..'鿿' } }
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
