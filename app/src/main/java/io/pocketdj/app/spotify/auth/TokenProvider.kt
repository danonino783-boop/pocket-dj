package io.pocketdj.app.spotify.auth

interface TokenProvider {
    suspend fun getValidAccessToken(): String?
    suspend fun refreshAccessToken(): Boolean
}
