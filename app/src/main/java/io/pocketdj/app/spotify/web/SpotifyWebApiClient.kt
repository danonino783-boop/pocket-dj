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

    /** キュー全体を取得する。取得不可の場合は空リストを返す。 */
    suspend fun getQueue(): List<TrackInfo> = withContext(Dispatchers.IO) {
        val token = tokenProvider.getValidAccessToken() ?: run {
            Log.d(TAG, "アクセストークンなし: キュー取得スキップ")
            return@withContext emptyList()
        }
        fetchQueue(token) ?: run {
            Log.d(TAG, "キュー取得失敗: リフレッシュ後リトライ")
            val refreshed = tokenProvider.refreshAccessToken()
            if (!refreshed) return@withContext emptyList()
            val newToken = tokenProvider.getValidAccessToken() ?: return@withContext emptyList()
            fetchQueue(newToken) ?: emptyList()
        }
    }

    private fun fetchQueue(token: String): List<TrackInfo>? {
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
                return emptyList()
            }
            parseQueue(body)
        } catch (e: Exception) {
            Log.e(TAG, "キュー取得例外", e)
            emptyList()
        }
    }

    private fun parseQueue(json: String): List<TrackInfo> {
        return try {
            val root = JSONObject(json)
            val queue = root.optJSONArray("queue") ?: return emptyList()
            buildList {
                for (i in 0 until queue.length()) {
                    try {
                        val track = queue.getJSONObject(i)
                        val title = track.getString("name")
                        val artists = track.getJSONArray("artists")
                        val artist = if (artists.length() > 0) artists.getJSONObject(0).getString("name") else ""
                        val album = track.getJSONObject("album").getString("name")
                        val popularity = track.optInt("popularity", 0)
                        add(TrackInfo(title = title, artist = artist, album = album, popularity = popularity))
                    } catch (_: Exception) { /* 個別トラック解析失敗はスキップ */ }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "キューJSON解析エラー", e)
            emptyList()
        }
    }
}
