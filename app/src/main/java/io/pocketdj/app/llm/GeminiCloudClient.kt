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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

private const val TAG = "GeminiCloudClient"
private const val PREFS_NAME = "pocket_dj_cloud_llm_secure"
private const val FALLBACK_PREFS_NAME = "pocket_dj_cloud_llm_fallback"
private const val KEY_API_KEY = "gemini_api_key"
private const val JSON_MEDIA = "application/json; charset=utf-8"

class GeminiCloudClient(private val context: Context) {

    sealed interface CloudResult {
        data class Success(
            val text: String,
            val elapsedMs: Long,
            val modelUsed: String = DEFAULT_MODEL,
        ) : CloudResult
        data class Error(val message: String, val httpCode: Int? = null) : CloudResult
    }

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()

    // Si un modelo configurado da 404, guarda el modelo válido detectado para esa clave
    private val resolvedModelCache = ConcurrentHashMap<String, String>()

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
        resolvedModelCache.clear()
        securePrefs.edit().putString(KEY_API_KEY, clean).apply()
    }

    fun clearApiKey() {
        resolvedModelCache.clear()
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
        allowAutoDiscover: Boolean = true,
    ): CloudResult = withContext(Dispatchers.IO) {
        val apiKey = getApiKey()
        if (apiKey.isBlank()) {
            return@withContext CloudResult.Error("No hay API key de Gemini configurada")
        }
        if (!isOnline()) {
            return@withContext CloudResult.Error("Sin conexión a internet")
        }

        val requestedModel = model.trim().removePrefix("models/").ifBlank { DEFAULT_MODEL }
        val effectiveModel = resolvedModelCache[requestedModel] ?: requestedModel
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$effectiveModel:generateContent"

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

                if (resp.code == 404 && allowAutoDiscover) {
                    val available = fetchAvailableTextModels(apiKey)
                    val replacement = pickBestFlashModel(available, exclude = effectiveModel)
                    if (replacement != null) {
                        Log.i(TAG, "Modelo $effectiveModel no disponible; usando $replacement automáticamente")
                        resolvedModelCache[requestedModel] = replacement
                        return@withContext generate(
                            prompt = prompt,
                            model = replacement,
                            maxOutputTokens = maxOutputTokens,
                            temperature = temperature,
                            allowAutoDiscover = false,
                        )
                    }
                    val availPreview = if (available.isNotEmpty()) {
                        " (disponibles: ${available.take(4).joinToString(", ")})"
                    } else ""
                    return@withContext CloudResult.Error("Modelo no encontrado: $effectiveModel$availPreview", 404)
                }

                if (!resp.isSuccessful) {
                    val apiMsg = parseApiError(bodyStr)
                    val friendly = when (resp.code) {
                        400 -> "Clave o modelo inválido ($apiMsg)"
                        401, 403 -> "API key rechazada ($apiMsg)"
                        404 -> "Modelo no encontrado: $effectiveModel"
                        429 -> "Límite temporal alcanzado (429). Intenta en unos segundos."
                        else -> "HTTP ${resp.code}: $apiMsg"
                    }
                    Log.w(TAG, "Error Gemini API ($effectiveModel): $friendly")
                    return@withContext CloudResult.Error(friendly, resp.code)
                }

                val extracted = parseGeneratedText(bodyStr)
                if (extracted.isNullOrBlank()) {
                    return@withContext CloudResult.Error("Gemini devolvió una respuesta vacía", resp.code)
                }
                CloudResult.Success(extracted, elapsedMs, effectiveModel)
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
            allowAutoDiscover = true,
        )
    }

    private fun fetchAvailableTextModels(apiKey: String): List<String> {
        return runCatching {
            val req = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models")
                .header("x-goog-api-key", apiKey)
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val body = resp.body?.string().orEmpty()
                val arr = JSONObject(body).optJSONArray("models") ?: return emptyList()
                val excludedTokens = listOf(
                    "embedding", "aqa", "imagen", "veo", "tts",
                    "audio", "image", "live", "robotics", "computer-use", "gemma"
                )
                val valid = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val rawName = obj.optString("name", "").removePrefix("models/")
                    if (!rawName.startsWith("gemini")) continue
                    if (excludedTokens.any { rawName.contains(it, ignoreCase = true) }) continue
                    val methods = obj.optJSONArray("supportedGenerationMethods") ?: continue
                    var supportsGenerate = false
                    for (j in 0 until methods.length()) {
                        if (methods.optString(j) == "generateContent") {
                            supportsGenerate = true
                            break
                        }
                    }
                    if (supportsGenerate) valid.add(rawName)
                }
                valid
            }
        }.getOrDefault(emptyList())
    }

    private fun pickBestFlashModel(models: List<String>, exclude: String): String? {
        val candidates = models.filter { it != exclude }
        if (candidates.isEmpty()) return null
        return candidates.sortedWith(
            compareBy<String>(
                { name ->
                    when {
                        name.contains("flash-lite") && !name.contains("preview") && !name.contains("exp") -> 0
                        name.contains("flash-lite") -> 1
                        name.contains("flash") && !name.contains("preview") && !name.contains("exp") -> 2
                        name.contains("flash") -> 3
                        else -> 4
                    }
                },
                { name -> -extractVersionScore(name) },
                { it }
            )
        ).firstOrNull()
    }

    private fun extractVersionScore(name: String): Int {
        val match = Regex("gemini-(\\d+)(?:\\.(\\d+))?").find(name) ?: return 0
        val major = match.groupValues[1].toIntOrNull() ?: 0
        val minor = match.groupValues[2].toIntOrNull() ?: 0
        return major * 100 + minor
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
        const val DEFAULT_MODEL = "gemini-2.5-flash-lite"

        val MODEL_OPTIONS: List<Pair<String, String>> = listOf(
            "gemini-2.5-flash-lite" to "2.5 Flash-Lite",
            "gemini-2.5-flash" to "2.5 Flash",
            "gemini-flash-latest" to "Flash Latest",
        )
    }
}