package io.pocketdj.app.spotify.web

import android.util.Log
import io.pocketdj.app.spotify.TrackInfo
import io.pocketdj.app.spotify.auth.TokenProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

private const val TAG = "SpotifyWebApiClient"
private const val DEFAULT_QUEUE_URL = "https://api.spotify.com/v1/me/player/queue"

class SpotifyWebApiClient(
    private val httpClient: OkHttpClient,
    private val tokenProvider: TokenProvider,
    private val queueUrl: String = DEFAULT_QUEUE_URL,
) {

    /** キュー先頭（次の曲）を取得する。取得不可の場合は null を返す。 */
    suspend fun getNextTrack(): TrackInfo? = withContext(Dispatchers.IO) {
        val token = tokenProvider.getValidAccessToken() ?: run {
            Log.d(TAG, "アクセストークンなし: 次曲取得スキップ")
            return@withContext null
        }
        fetchQueue(token) ?: run {
            // 401 の場合はリフレッシュしてリトライ
            Log.d(TAG, "次曲取得失敗: リフレッシュ後リトライ")
            val refreshed = tokenProvider.refreshAccessToken()
            if (!refreshed) return@withContext null
            val newToken = tokenProvider.getValidAccessToken() ?: return@withContext null
            fetchQueue(newToken)
        }
    }

    private fun fetchQueue(token: String): TrackInfo? {
        return try {
            val request = Request.Builder()
                .url(queueUrl)
                .header("Authorization", "Bearer $token")
                .build()
            val response = httpClient.newCall(request).execute()
            if (response.code == 401) return null
            val body = response.body?.string()
            if (!response.isSuccessful || body == null) {
                Log.w(TAG, "キュー取得失敗: HTTP ${response.code}")
                return null
            }
            parseNextTrack(body)
        } catch (e: Exception) {
            Log.e(TAG, "キュー取得例外", e)
            null
        }
    }

    private fun parseNextTrack(json: String): TrackInfo? {
        return try {
            val root = JSONObject(json)
            val queue = root.optJSONArray("queue") ?: return null
            if (queue.length() == 0) return null
            val track = queue.getJSONObject(0)
            val title = track.getString("name")
            val artists = track.getJSONArray("artists")
            val artist = if (artists.length() > 0) artists.getJSONObject(0).getString("name") else ""
            val album = track.getJSONObject("album").getString("name")
            val popularity = track.optInt("popularity", 0)
            TrackInfo(title = title, artist = artist, album = album, popularity = popularity)
        } catch (e: Exception) {
            Log.e(TAG, "キューJSON解析エラー", e)
            null
        }
    }
}
