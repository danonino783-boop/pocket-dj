package io.pocketdj.app.spotify.auth

interface TokenStore {
    fun saveTokens(accessToken: String, refreshToken: String, expiresInSeconds: Int)
    fun getAccessToken(): String?
    fun getRefreshToken(): String?
    fun isAccessTokenValid(): Boolean
    fun clearTokens()
}
