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

/** 気圧を体感語に変換（DJトークで自然に使える表現・数値は出さない） */
private fun Float.pressureBodyFeeling(): String? = when {
    this < 1000 -> "気圧がかなり低く、体が重く感じやすい"
    this < 1005 -> "気圧が低めで、体への影響が出やすい"
    this > 1025 -> "気圧が高めで、体が軽く感じやすい"
    else        -> null  // 安定域は言及しない
}

fun WeatherInfo.toMaterialText(): String {
    val pressurePart = pressureHpa?.pressureBodyFeeling()?.let { "、$it" } ?: ""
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

private val REGION_SCRIPT_HEADERS_TODAY = listOf(
    "%sの今日のお天気です。",
    "今日の%s地方、天気をお伝えします。",
    "%s地方、今日の天気予報をどうぞ。",
    "今日の%s、天気をチェックしてみましょう。",
    "%sの天気情報です。今日はどんな空模様でしょうか。",
)

private val REGION_SCRIPT_HEADERS_TOMORROW = listOf(
    "%sの明日のお天気です。",
    "明日の%s地方、天気をお伝えします。",
    "%s地方、明日の天気予報をどうぞ。",
    "明日の%s、天気をチェックしてみましょう。",
)

private val SUNNY_CONDITIONS = setOf("快晴", "晴れ", "晴れのち曇り")

private fun tempRange(temps: List<Float>): String {
    val lo = temps.minOf { it }.roundToInt()
    val hi = temps.maxOf { it }.roundToInt()
    return if (lo == hi) "$lo" else "$lo〜$hi"
}

fun List<WeatherForecastInfo>.toRegionScriptText(): String {
    if (isEmpty()) return ""
    val first = first()
    val regionName = first.regionName
    val isToday = first.isToday
    val timeLabel = if (isToday) "今日" else "明日"

    // 案2: ヘッダーをランダム選択
    val headerTemplate = if (isToday) REGION_SCRIPT_HEADERS_TODAY.random()
                         else REGION_SCRIPT_HEADERS_TOMORROW.random()
    val header = headerTemplate.format(regionName)

    // 案1: 同じ天気の都市をグループ化（元リスト順を維持）
    val indexMap = mapIndexed { i, info -> info to i }.toMap()
    val grouped = groupBy { it.conditionLabel }
        .entries
        .sortedBy { (_, cities) -> indexMap[cities.first()] ?: Int.MAX_VALUE }
    val cityLines = grouped.joinToString("") { (condition, cities) ->
        val names = cities.joinToString("、") { it.cityName }
        val maxRange = tempRange(cities.map { it.tempMaxCelsius })
        val minRange = tempRange(cities.map { it.tempMinCelsius })
        "${names}は${condition}で、最高${maxRange}度、最低${minRange}度。"
    }

    // 案3: 天気サマリーコメント
    val rainyInfos = filter { it.precipitationMm >= 1f }
    val summary = when {
        rainyInfos.size == size -> {
            // 全域雨
            "${timeLabel}は${regionName}全域で傘が必要になりそうです。"
        }
        rainyInfos.isNotEmpty() -> {
            // 一部雨：具体都市名を挙げる
            val rainyNames = rainyInfos.joinToString("、") { it.cityName }
            "${rainyNames}では傘をお持ちください。"
        }
        all { it.conditionLabel in SUNNY_CONDITIONS } -> {
            // 全域晴れ
            "${timeLabel}は良いお天気が続きそうです。"
        }
        else -> ""
    }

    return "$header$cityLines$summary"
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
