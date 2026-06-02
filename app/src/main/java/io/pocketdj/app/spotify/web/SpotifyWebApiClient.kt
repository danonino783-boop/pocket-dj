package io.pocketdj.app.spotify.web

import android.util.Log
import io.pocketdj.app.spotify.QueueData
import io.pocketdj.app.spotify.TrackInfo
import io.pocketdj.app.spotify.auth.TokenProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

private const val TAG = "SpotifyWebApiClient"
private const val DEFAULT_QUEUE_URL = "https://api.spotify.com/v1/me/player/queue"
private const val DEFAULT_PLAYER_URL = "https://api.spotify.com/v1/me/player"

class SpotifyWebApiClient(
    private val httpClient: OkHttpClient,
    private val tokenProvider: TokenProvider,
    private val queueUrl: String = DEFAULT_QUEUE_URL,
    private val playerUrl: String = DEFAULT_PLAYER_URL,
) {

    /**
     * このデバイスで Spotify が再生中かどうかを返す。
     * API 失敗時は true（フェイルオープン: 誤抑制より誤通過を選ぶ）。
     */
    suspend fun isActiveDevice(): Boolean = withContext(Dispatchers.IO) {
        val token = tokenProvider.getValidAccessToken() ?: return@withContext true
        fetchIsActiveDevice(token) ?: run {
            val refreshed = tokenProvider.refreshAccessToken()
            if (!refreshed) return@withContext true
            val newToken = tokenProvider.getValidAccessToken() ?: return@withContext true
            fetchIsActiveDevice(newToken) ?: true
        }
    }

    private fun fetchIsActiveDevice(token: String): Boolean? {
        return try {
            val request = Request.Builder()
                .url(playerUrl)
                .header("Authorization", "Bearer $token")
                .build()
            val response = httpClient.newCall(request).execute()
            when {
                response.code == 204 -> false  // 再生なし
                response.code == 401 -> null   // リトライが必要
                !response.isSuccessful -> {
                    Log.w(TAG, "isActiveDevice: HTTP ${response.code}")
                    true  // フェイルオープン
                }
                else -> {
                    val body = response.body?.string() ?: return true
                    val root = JSONObject(body)
                    val deviceObj = root.optJSONObject("device")
                    val deviceType = deviceObj?.optString("type", "") ?: ""
                    val deviceName = deviceObj?.optString("name", "?") ?: "?"
                    // type=Smartphone のときのみこのデバイスで再生中と判定する
                    val isThisDevice = deviceType.equals("Smartphone", ignoreCase = true)
                    Log.d(TAG, "isActiveDevice: name=$deviceName type=$deviceType → isThisDevice=$isThisDevice")
                    isThisDevice
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "isActiveDevice 例外", e)
            null
        }
    }

    /** 現在再生中コンテキストのプレイリスト名を取得する。取得不可の場合は null を返す。 */
    suspend fun getCurrentPlaylistName(): String? = withContext(Dispatchers.IO) {
        val token = tokenProvider.getValidAccessToken() ?: return@withContext null
        try {
            val request = Request.Builder()
                .url(playerUrl)
                .header("Authorization", "Bearer $token")
                .build()
            val response = httpClient.newCall(request).execute()
            if (!response.isSuccessful) {
                Log.d(TAG, "getCurrentPlaylistName: player API 失敗 (${response.code})")
                return@withContext null
            }
            val body = response.body?.string() ?: return@withContext null
            val root = org.json.JSONObject(body)
            val context = root.optJSONObject("context")
            if (context == null) {
                Log.d(TAG, "getCurrentPlaylistName: context なし (プレイリスト外再生)")
                return@withContext null
            }
            val contextUri = context.optString("uri", "") // e.g. "spotify:playlist:XXXX"
            if (contextUri.isBlank()) return@withContext null
            Log.d(TAG, "getCurrentPlaylistName: context.uri=$contextUri")
            // playlist URI からプレイリスト名を取得
            val playlistId = contextUri.removePrefix("spotify:playlist:")
            if (playlistId == contextUri) {
                Log.d(TAG, "getCurrentPlaylistName: プレイリスト以外のコンテキスト、スキップ")
                return@withContext null
            }
            val name = fetchPlaylistName(token, playlistId)
            Log.d(TAG, "getCurrentPlaylistName: playlistName=$name")
            name
        } catch (e: Exception) {
            Log.e(TAG, "getCurrentPlaylistName 例外", e)
            null
        }
    }

    private fun fetchPlaylistName(token: String, playlistId: String): String? {
        return try {
            val request = Request.Builder()
                .url("https://api.spotify.com/v1/playlists/$playlistId?fields=name")
                .header("Authorization", "Bearer $token")
                .header("Accept-Language", "ja")
                .build()
            val response = httpClient.newCall(request).execute()
            if (!response.isSuccessful) {
                Log.d(TAG, "fetchPlaylistName: API 失敗 (${response.code})")
                return null
            }
            val body = response.body?.string() ?: return null
            org.json.JSONObject(body).optString("name").takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            Log.e(TAG, "fetchPlaylistName 例外", e)
            null
        }
    }

    /** キュー全体を取得する。取得不可の場合は空リストを返す。 */
    suspend fun getQueue(): List<TrackInfo> = getQueueData().queue

    /** currently_playing を含むキューデータを取得する。 */
    suspend fun getQueueData(): QueueData = withContext(Dispatchers.IO) {
        val token = tokenProvider.getValidAccessToken() ?: run {
            Log.d(TAG, "アクセストークンなし: キュー取得スキップ")
            return@withContext QueueData(null, null, emptyList())
        }
        fetchQueueData(token) ?: run {
            Log.d(TAG, "キュー取得失敗: リフレッシュ後リトライ")
            val refreshed = tokenProvider.refreshAccessToken()
            if (!refreshed) return@withContext QueueData(null, null, emptyList())
            val newToken = tokenProvider.getValidAccessToken() ?: return@withContext QueueData(null, null, emptyList())
            fetchQueueData(newToken) ?: QueueData(null, null, emptyList())
        }
    }

    private suspend fun fetchQueueData(token: String): QueueData? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(queueUrl)
                .header("Authorization", "Bearer $token")
                .header("Accept-Language", "ja")
                .build()
            val response = httpClient.newCall(request).execute()
            when {
                response.code == 401 -> null
                response.code == 429 -> {
                    val retryAfterSec = response.header("Retry-After")?.toLongOrNull() ?: 10L
                    Log.w(TAG, "キュー取得失敗: HTTP 429 - ${retryAfterSec}秒後にリトライ")
                    delay(retryAfterSec * 1_000L)
                    val retryRequest = Request.Builder()
                        .url(queueUrl)
                        .header("Authorization", "Bearer $token")
                        .header("Accept-Language", "ja")
                        .build()
                    val retryResponse = httpClient.newCall(retryRequest).execute()
                    val retryBody = retryResponse.body?.string()
                    if (!retryResponse.isSuccessful || retryBody == null) {
                        Log.w(TAG, "キュー取得失敗 (リトライ後): HTTP ${retryResponse.code}")
                        QueueData(null, null, emptyList())
                    } else {
                        parseQueueData(retryBody)
                    }
                }
                !response.isSuccessful || response.body == null -> {
                    Log.w(TAG, "キュー取得失敗: HTTP ${response.code}")
                    QueueData(null, null, emptyList())
                }
                else -> parseQueueData(response.body!!.string())
            }
        } catch (e: Exception) {
            Log.e(TAG, "キュー取得例外", e)
            QueueData(null, null, emptyList())
        }
    }

    private fun parseQueueData(json: String): QueueData {
        return try {
            val root = JSONObject(json)
            val currentlyPlaying = root.optJSONObject("currently_playing")
            val currentTitle = currentlyPlaying?.optString("name")?.takeIf { it.isNotBlank() }
            val currentArtist = currentlyPlaying?.optJSONArray("artists")
                ?.let { if (it.length() > 0) it.getJSONObject(0).optString("name") else null }
                ?.takeIf { it.isNotBlank() }
            val currentUri = currentlyPlaying?.optString("uri")?.takeIf { it.isNotBlank() }
            val queueArray = root.optJSONArray("queue") ?: return QueueData(currentTitle, currentArtist, emptyList(), currentUri)
            val tracks = buildList {
                for (i in 0 until queueArray.length()) {
                    try {
                        val track = queueArray.getJSONObject(i)
                        if (track.optString("type") == "episode") continue
                        val title = track.getString("name")
                        val artists = track.getJSONArray("artists")
                        val artist = if (artists.length() > 0) artists.getJSONObject(0).getString("name") else ""
                        val albumObj = track.getJSONObject("album")
                        val album = albumObj.getString("name")
                        val popularity = track.optInt("popularity", 0)
                        val uri = track.optString("uri", "")
                        val images = albumObj.optJSONArray("images")
                        val albumImageUrl = if (images != null && images.length() > 0)
                            images.getJSONObject(images.length() - 1).optString("url").takeIf { it.isNotBlank() }
                        else null
                        val rawReleaseDate = albumObj.optString("release_date").takeIf { it.isNotBlank() }
                        val releaseYear = rawReleaseDate?.takeIf { it.length >= 4 }?.substring(0, 4)?.toIntOrNull()
                        val albumType = albumObj.optString("album_type").takeIf { it.isNotBlank() }
                        add(TrackInfo(title = title, artist = artist, album = album, popularity = popularity, uri = uri, albumImageUrl = albumImageUrl, releaseYear = releaseYear, albumType = albumType, releaseDate = rawReleaseDate))
                    } catch (_: Exception) { /* 個別トラック解析失敗はスキップ */ }
                }
            }
            QueueData(currentTitle, currentArtist, tracks, currentUri)
        } catch (e: Exception) {
            Log.e(TAG, "キューJSON解析エラー", e)
            QueueData(null, null, emptyList())
        }
    }
}
