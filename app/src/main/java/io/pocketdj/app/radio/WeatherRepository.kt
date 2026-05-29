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
private const val FORECAST_CACHE_TTL_MS = 60 * 60 * 1_000L  // 1時間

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
    val pressureHpa: Float? = null,
)

/** 気圧を「低め／普通／高め」の3段階ラベルに変換 */
private fun Float.pressureLabel(): String = when {
    this < 1005 -> "低め（${this.roundToInt()}hPa）"
    this > 1020 -> "高め（${this.roundToInt()}hPa）"
    else        -> "普通（${this.roundToInt()}hPa）"
}

fun WeatherInfo.toMaterialText(): String {
    val pressurePart = pressureHpa?.let { "、気圧${it.pressureLabel()}" } ?: ""
    return "${cityName}は${conditionLabel}で、気温${tempCelsius.roundToInt()}度ほどです${pressurePart}。"
}

data class WeatherForecastInfo(
    val cityName: String,
    val regionName: String,
    val conditionLabel: String,
    val tempMaxCelsius: Float,
    val tempMinCelsius: Float,
    val precipitationMm: Float,
    val isToday: Boolean,
)

fun List<WeatherForecastInfo>.toRegionScriptText(): String {
    if (isEmpty()) return ""
    val first = first()
    val timeLabel = if (first.isToday) "今日" else "明日"
    val header = "${first.regionName}の${timeLabel}の天気予報です。"
    val cities = joinToString("") { info ->
        "${info.cityName}は${info.conditionLabel}で、最高${info.tempMaxCelsius.roundToInt()}度、最低${info.tempMinCelsius.roundToInt()}度。"
    }
    val rain = if (any { it.precipitationMm >= 1f }) "傘をお持ちください。" else ""
    return "$header$cities$rain"
}

class WeatherRepository(private val httpClient: OkHttpClient) {

    private data class ForecastCacheKey(val lat: Double, val lon: Double, val dayOffset: Int)
    private data class ForecastCacheEntry(val ts: Long, val info: WeatherForecastInfo)
    @Volatile private var forecastCacheMap: Map<ForecastCacheKey, ForecastCacheEntry> = emptyMap()

    suspend fun fetchForecast(
        lat: Double, lon: Double,
        cityName: String,
        regionName: String,
        dayOffset: Int,
    ): WeatherForecastInfo? = withContext(Dispatchers.IO) {
        val cacheKey = ForecastCacheKey(lat, lon, dayOffset)
        forecastCacheMap[cacheKey]?.takeIf {
            System.currentTimeMillis() - it.ts < FORECAST_CACHE_TTL_MS
        }?.let { return@withContext it.info }

        try {
            val url = "$BASE_URL?latitude=$lat&longitude=$lon" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum" +
                "&timezone=Asia%2FTokyo&forecast_days=2"
            val call = httpClient.newBuilder()
                .callTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                .build()
                .newCall(Request.Builder().url(url).build())
            val body = call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.w(TAG, "天気予報取得失敗: ${resp.code}")
                    return@withContext null
                }
                resp.body?.string() ?: return@withContext null
            }
            val daily = JSONObject(body).getJSONObject("daily")
            val codes    = daily.getJSONArray("weather_code")
            val maxTemps = daily.getJSONArray("temperature_2m_max")
            val minTemps = daily.getJSONArray("temperature_2m_min")
            val precips  = daily.getJSONArray("precipitation_sum")
            val info = WeatherForecastInfo(
                cityName       = cityName,
                regionName     = regionName,
                conditionLabel = WEATHER_CODE_LABEL[codes.getInt(dayOffset)] ?: "曇り",
                tempMaxCelsius = maxTemps.getDouble(dayOffset).toFloat(),
                tempMinCelsius = minTemps.getDouble(dayOffset).toFloat(),
                precipitationMm = precips.getDouble(dayOffset).toFloat(),
                isToday        = dayOffset == 0,
            )
            forecastCacheMap = forecastCacheMap + (cacheKey to ForecastCacheEntry(System.currentTimeMillis(), info))
            info.also { Log.d(TAG, "天気予報取得($cityName day=$dayOffset): $it") }
        } catch (e: Exception) {
            Log.w(TAG, "天気予報取得例外: ${e.message}")
            null
        }
    }

    suspend fun fetchCurrent(lat: Double, lon: Double, cityName: String): WeatherInfo? = withContext(Dispatchers.IO) {
        try {
            val url = "$BASE_URL?latitude=$lat&longitude=$lon" +
                "&current=temperature_2m,weather_code,precipitation,surface_pressure" +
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
            val pressure = if (current.has("surface_pressure")) current.getDouble("surface_pressure").toFloat() else null
            val label = WEATHER_CODE_LABEL[code] ?: "曇り"
            WeatherInfo(cityName = cityName, tempCelsius = temp, conditionLabel = label, precipitationMm = precip, pressureHpa = pressure)
                .also { Log.d(TAG, "天気取得($cityName): $it") }
        } catch (e: Exception) {
            Log.w(TAG, "天気取得例外: ${e.message}")
            null
        }
    }
}
