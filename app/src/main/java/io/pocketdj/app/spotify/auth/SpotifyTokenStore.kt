package io.pocketdj.app.spotify.auth

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import javax.inject.Inject
import javax.inject.Singleton

private const val PREFS_NAME = "spotify_tokens"
private const val KEY_ACCESS_TOKEN = "access_token"
private const val KEY_REFRESH_TOKEN = "refresh_token"
private const val KEY_EXPIRES_AT_MS = "expires_at_ms"

@Singleton
class SpotifyTokenStore @Inject constructor(context: Context) : TokenStore {

    private val prefs: SharedPreferences by lazy {
        val masterKeyAlias = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
        EncryptedSharedPreferences.create(
            PREFS_NAME,
            masterKeyAlias,
            context,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    override fun saveTokens(accessToken: String, refreshToken: String, expiresInSeconds: Int) {
        prefs.edit()
            .putString(KEY_ACCESS_TOKEN, accessToken)
            .putString(KEY_REFRESH_TOKEN, refreshToken)
            .putLong(KEY_EXPIRES_AT_MS, System.currentTimeMillis() + expiresInSeconds * 1000L - 60_000L)
            .apply()
    }

    override fun getAccessToken(): String? = prefs.getString(KEY_ACCESS_TOKEN, null)

    override fun getRefreshToken(): String? = prefs.getString(KEY_REFRESH_TOKEN, null)

    override fun isAccessTokenValid(): Boolean {
        val token = getAccessToken() ?: return false
        val expiresAt = prefs.getLong(KEY_EXPIRES_AT_MS, 0L)
        return token.isNotBlank() && System.currentTimeMillis() < expiresAt
    }

    override fun clearTokens() {
        prefs.edit().clear().apply()
    }
}
