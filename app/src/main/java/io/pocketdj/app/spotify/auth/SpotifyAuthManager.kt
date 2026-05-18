package io.pocketdj.app.spotify.auth

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

private const val TAG = "SpotifyAuthManager"
private const val PREFS_PKCE = "pkce_prefs"
private const val KEY_CODE_VERIFIER = "code_verifier"

private const val ACCOUNTS_BASE = "https://accounts.spotify.com"
private const val AUTH_ENDPOINT = "$ACCOUNTS_BASE/authorize"
private const val TOKEN_ENDPOINT = "$ACCOUNTS_BASE/api/token"

class SpotifyAuthManager(
    context: Context,
    private val clientId: String,
    private val redirectUri: String,
    private val tokenStore: TokenStore,
    private val httpClient: OkHttpClient,
) : TokenProvider {

    private val pkcePrefs: SharedPreferences =
        context.getSharedPreferences(PREFS_PKCE, Context.MODE_PRIVATE)

    fun buildAuthUrl(): String {
        val verifier = PkceHelper.generateCodeVerifier()
        pkcePrefs.edit().putString(KEY_CODE_VERIFIER, verifier).apply()
        val challenge = PkceHelper.generateCodeChallenge(verifier)
        return Uri.parse(AUTH_ENDPOINT).buildUpon()
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("redirect_uri", redirectUri)
            .appendQueryParameter("scope", "user-read-playback-state")
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", challenge)
            .build()
            .toString()
    }

    suspend fun exchangeCode(code: String): Boolean = withContext(Dispatchers.IO) {
        val verifier = pkcePrefs.getString(KEY_CODE_VERIFIER, null) ?: run {
            Log.e(TAG, "code_verifier が見つかりません")
            return@withContext false
        }
        val body = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("code", code)
            .add("redirect_uri", redirectUri)
            .add("client_id", clientId)
            .add("code_verifier", verifier)
            .build()
        requestToken(body)
    }

    override suspend fun refreshAccessToken(): Boolean = withContext(Dispatchers.IO) {
        val refreshToken = tokenStore.getRefreshToken() ?: return@withContext false
        val body = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .add("client_id", clientId)
            .build()
        requestToken(body)
    }

    override suspend fun getValidAccessToken(): String? {
        if (tokenStore.isAccessTokenValid()) return tokenStore.getAccessToken()
        return if (refreshAccessToken()) tokenStore.getAccessToken() else null
    }

    private fun requestToken(body: FormBody): Boolean {
        return try {
            val request = Request.Builder()
                .url(TOKEN_ENDPOINT)
                .post(body)
                .build()
            val response = httpClient.newCall(request).execute()
            val responseBody = response.body?.string()
            if (!response.isSuccessful || responseBody == null) {
                Log.e(TAG, "トークン取得失敗: HTTP ${response.code}")
                return false
            }
            val json = JSONObject(responseBody)
            val accessToken = json.getString("access_token")
            val refreshToken = json.optString("refresh_token").ifBlank {
                tokenStore.getRefreshToken() ?: ""
            }
            val expiresIn = json.getInt("expires_in")
            tokenStore.saveTokens(accessToken, refreshToken, expiresIn)
            Log.i(TAG, "トークン取得成功 (expires_in=${expiresIn}s)")
            true
        } catch (e: Exception) {
            Log.e(TAG, "トークン取得例外", e)
            false
        }
    }
}
