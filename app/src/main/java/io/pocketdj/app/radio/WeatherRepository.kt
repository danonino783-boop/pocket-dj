package io.pocketdj.app.radio

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import kotlin.math.roundToInt

private const val TAG = "WeatherRepository"

private const val BASE_URL = "https://api.open-meteo.com/v1/forecast"

// WMO weather interpretation codes → 日本語ラベル
private val WEATHER_CODE_LABEL = mapOf(
    0 to "快晴",
    1 to "晴れ", 2 to "晴れのち曇り", 3 to "曇り",
    45 to "霧", 48 to "霧",
    51 to "雨模様", 53 to "雨", 55 to "強い雨",
    61 to "雨模様", 63 to "雨", 65 to "強い雨",
    71 to "小雪", 73 to "雪", 75 to "大雪",
    80 to "にわか雨", 81 to "雨", 82 to "強い雨",
    85 to "にわか雪", 86 to "大雪",
    95 to "雷雨", 96 to "雷雨", 99 to "雷雨",
)

data class WeatherInfo(
    val cityName: String,
    val tempCelsius: Float,
    val conditionLabel: String,
    val precipitationMm: Float,
)

fun WeatherInfo.toMaterialText(): String =
    "${cityName}は${conditionLabel}で、気温${tempCelsius.roundToInt()}度ほどです。"

class WeatherRepository(private val httpClient: OkHttpClient) {

    suspend fun fetchCurrent(lat: Double, lon: Double, cityName: String): WeatherInfo? = withContext(Dispatchers.IO) {
        try {
            val url = "$BASE_URL?latitude=$lat&longitude=$lon" +
                "&current=temperature_2m,weather_code,precipitation" +
                "&timezone=Asia%2FTokyo"
            // タイムアウトはコルーチン側の withTimeoutOrNull に加え OkHttp レベルでも設定し
            // IO スレッドを長時間占有しないようにする
            val call = httpClient.newBuilder()
                .callTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                .build()
                .newCall(Request.Builder().url(url).build())
            val body = call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.w(TAG, "天気取得失敗: ${resp.code}")
                    return@withContext null
                }
                resp.body?.string() ?: return@withContext null
            }
            val current = JSONObject(body).getJSONObject("current")
            val temp = current.getDouble("temperature_2m").toFloat()
            // weather_code（Open-Meteo v1 の正式名称）、旧名 weathercode もフォールバックで参照
            val code = if (current.has("weather_code")) current.getInt("weather_code")
                       else current.getInt("weathercode")
            val precip = current.getDouble("precipitation").toFloat()
            val label = WEATHER_CODE_LABEL[code] ?: "曇り"
            WeatherInfo(cityName = cityName, tempCelsius = temp, conditionLabel = label, precipitationMm = precip)
                .also { Log.d(TAG, "天気取得($cityName): $it") }
        } catch (e: Exception) {
            Log.w(TAG, "天気取得例外: ${e.message}")
            null
        }
    }
}
