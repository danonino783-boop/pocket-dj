package io.pocketdj.app.llm

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val TAG = "GeminiCloudClient"
private const val PREFS_NAME = "pocket_dj_cloud_llm_secure"
private const val FALLBACK_PREFS_NAME = "pocket_dj_cloud_llm_fallback"
private const val KEY_API_KEY = "gemini_api_key"
private const val JSON_MEDIA = "application/json; charset=utf-8"

class GeminiCloudClient(private val context: Context) {

    sealed interface CloudResult {
        data class Success(val text: String, val elapsedMs: Long) : CloudResult
        data class Error(val message: String, val httpCode: Int? = null) : CloudResult
    }

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()

    private val securePrefs: SharedPreferences by lazy {
        runCatching {
            val masterKeyAlias = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
            EncryptedSharedPreferences.create(
                PREFS_NAME,
                masterKeyAlias,
                context,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }.getOrElse { e ->
            Log.w(TAG, "EncryptedSharedPreferences no disponible, usando respaldo privado: ${e.message}")
            context.getSharedPreferences(FALLBACK_PREFS_NAME, Context.MODE_PRIVATE)
        }
    }

    fun getApiKey(): String = securePrefs.getString(KEY_API_KEY, "").orEmpty().trim()

    fun hasApiKey(): Boolean = getApiKey().isNotBlank()

    fun saveApiKey(rawKey: String) {
        val clean = rawKey.trim()
        securePrefs.edit().putString(KEY_API_KEY, clean).apply()
    }

    fun clearApiKey() {
        securePrefs.edit().remove(KEY_API_KEY).apply()
    }

    fun getMaskedApiKey(): String {
        val key = getApiKey()
        if (key.isEmpty()) return ""
        return if (key.length <= 8) "••••••••" else "${key.take(4)}••••••${key.takeLast(4)}"
    }

    fun isOnline(): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return true
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
        }.getOrDefault(true)
    }

    suspend fun generate(
        prompt: String,
        model: String = DEFAULT_MODEL,
        maxOutputTokens: Int = 1024,
        temperature: Double = 0.8,
    ): CloudResult = withContext(Dispatchers.IO) {
        val apiKey = getApiKey()
        if (apiKey.isBlank()) {
            return@withContext CloudResult.Error("No hay API key de Gemini configurada")
        }
        if (!isOnline()) {
            return@withContext CloudResult.Error("Sin conexión a internet")
        }

        val cleanModel = model.trim().ifBlank { DEFAULT_MODEL }
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent"

        val payload = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", prompt))
                    )
                )
            )
            put(
                "generationConfig",
                JSONObject().apply {
                    put("temperature", temperature)
                    put("maxOutputTokens", maxOutputTokens)
                }
            )
        }

        val request = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .header("x-goog-api-key", apiKey)
            .post(payload.toString().toRequestBody(JSON_MEDIA.toMediaType()))
            .build()

        val startMs = System.currentTimeMillis()
        try {
            httpClient.newCall(request).execute().use { resp ->
                val elapsedMs = System.currentTimeMillis() - startMs
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val apiMsg = parseApiError(bodyStr)
                    val friendly = when (resp.code) {
                        400 -> "Clave o modelo inválido ($apiMsg)"
                        401, 403 -> "API key rechazada ($apiMsg)"
                        404 -> "Modelo no encontrado: $cleanModel"
                        429 -> "Límite temporal alcanzado (429). Intenta en unos segundos."
                        else -> "HTTP ${resp.code}: $apiMsg"
                    }
                    Log.w(TAG, "Error Gemini API ($cleanModel): $friendly")
                    return@withContext CloudResult.Error(friendly, resp.code)
                }

                val extracted = parseGeneratedText(bodyStr)
                if (extracted.isNullOrBlank()) {
                    return@withContext CloudResult.Error("Gemini devolvió una respuesta vacía", resp.code)
                }
                CloudResult.Success(extracted, elapsedMs)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Excepción al llamar Gemini API: ${e.message}")
            CloudResult.Error("Error de red: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    suspend fun testConnection(model: String = DEFAULT_MODEL): CloudResult {
        return generate(
            prompt = "Responde únicamente con esta frase exacta en español, sin comillas ni texto extra: Conexión con Gemini lista en Pocket DJ.",
            model = model,
            maxOutputTokens = 64,
            temperature = 0.2,
        )
    }

    private fun parseGeneratedText(bodyStr: String): String? {
        return runCatching {
            val root = JSONObject(bodyStr)
            val candidates = root.optJSONArray("candidates") ?: return null
            if (candidates.length() == 0) return null
            val content = candidates.getJSONObject(0).optJSONObject("content") ?: return null
            val parts = content.optJSONArray("parts") ?: return null
            val sb = StringBuilder()
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                if (part.optBoolean("thought", false)) continue
                val text = part.optString("text", "")
                if (text.isNotEmpty()) sb.append(text)
            }
            sb.toString().trim().takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun parseApiError(bodyStr: String): String {
        return runCatching {
            JSONObject(bodyStr)
                .optJSONObject("error")
                ?.optString("message")
                ?.takeIf { it.isNotBlank() }
        }.getOrNull() ?: bodyStr.take(140).ifBlank { "sin detalle" }
    }

    companion object {
        const val DEFAULT_MODEL = "gemini-3.5-flash-lite"

        val MODEL_OPTIONS: List<Pair<String, String>> = listOf(
            "gemini-3.5-flash-lite" to "3.5 Flash-Lite",
            "gemini-3.8-flash" to "3.8 Flash",
            "gemini-flash-latest" to "Flash Latest",
        )
    }
}