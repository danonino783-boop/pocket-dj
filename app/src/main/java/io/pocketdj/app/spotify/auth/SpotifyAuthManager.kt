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

    private val cleanClientId = clientId.trim()
    private val cleanRedirectUri = redirectUri.trim()

    private val pkcePrefs: SharedPreferences =
        context.getSharedPreferences(PREFS_PKCE, Context.MODE_PRIVATE)

    @Volatile
    var lastAuthError: String? = null
        private set

    fun buildAuthUrl(): String {
        val verifier = PkceHelper.generateCodeVerifier()
        pkcePrefs.edit().putString(KEY_CODE_VERIFIER, verifier).commit()
        val challenge = PkceHelper.generateCodeChallenge(verifier)
        return Uri.parse(AUTH_ENDPOINT).buildUpon()
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("client_id", cleanClientId)
            .appendQueryParameter("redirect_uri", cleanRedirectUri)
            .appendQueryParameter("scope", "user-read-playback-state app-remote-control")
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", challenge)
            .build()
            .toString()
    }

    suspend fun exchangeCode(code: String): Boolean = withContext(Dispatchers.IO) {
        lastAuthError = null
        val verifier = pkcePrefs.getString(KEY_CODE_VERIFIER, null) ?: run {
            lastAuthError = "No se encontró code_verifier guardado (PKCE)"
            Log.e(TAG, "code_verifier が見つかりません")
            return@withContext false
        }
        val body = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("code", code)
            .add("redirect_uri", cleanRedirectUri)
            .add("client_id", cleanClientId)
            .add("code_verifier", verifier)
            .build()
        requestToken(body)
    }

    override suspend fun refreshAccessToken(): Boolean = withContext(Dispatchers.IO) {
        val refreshToken = tokenStore.getRefreshToken() ?: return@withContext false
        val body = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .add("client_id", cleanClientId)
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
            httpClient.newCall(request).execute().use { response ->
                val responseBody = response.body?.string()
                if (!response.isSuccessful || responseBody == null) {
                    lastAuthError = "HTTP ${response.code}: ${responseBody ?: "(sin cuerpo)"}"
                    Log.e(TAG, "トークン取得失敗: $lastAuthError")
                    return false
                }
                val json = JSONObject(responseBody)
                val accessToken = json.getString("access_token")
                val refreshToken = json.optString("refresh_token").ifBlank {
                    tokenStore.getRefreshToken() ?: ""
                }
                val expiresIn = json.getInt("expires_in")
                tokenStore.saveTokens(accessToken, refreshToken, expiresIn)
                lastAuthError = null
                Log.i(TAG, "トークン取得成功 (expires_in=${expiresIn}s)")
                true
            }
        } catch (e: Exception) {
            lastAuthError = "${e.javaClass.simpleName}: ${e.message}"
            Log.e(TAG, "トークン取得例外", e)
            false
        }
    }
}