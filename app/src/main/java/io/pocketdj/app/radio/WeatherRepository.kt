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
private const val FORECAST_CACHE_TTL_MS = 60 * 60 * 1_000L  // 1 hora

// Códigos WMO -> etiquetas en español
private val WEATHER_CODE_LABEL = mapOf(
    0 to "despejado",
    1 to "mayormente despejado", 2 to "parcialmente nublado", 3 to "nublado",
    45 to "con neblina", 48 to "con neblina",
    51 to "llovizna ligera", 53 to "llovizna", 55 to "llovizna fuerte",
    61 to "lluvia ligera", 63 to "lluvia", 65 to "lluvia fuerte",
    71 to "nevada ligera", 73 to "nieve", 75 to "nevada fuerte",
    80 to "chubascos ligeros", 81 to "chubascos", 82 to "chubascos fuertes",
    85 to "chubascos de nieve", 86 to "nevada intensa",
    95 to "tormenta eléctrica", 96 to "tormenta eléctrica", 99 to "tormenta fuerte",
)

data class WeatherInfo(
    val cityName: String,
    val tempCelsius: Float,
    val conditionLabel: String,
    val precipitationMm: Float,
    val pressureHpa: Float? = null,
)

/** Convierte la presión atmosférica en sensación física natural para el locutor. */
private fun Float.pressureBodyFeeling(): String? = when {
    this < 1000 -> "con la presión bastante baja, de esos días en los que el cuerpo se siente un poco pesado"
    this < 1005 -> "con la presión algo baja"
    this > 1025 -> "con la presión alta y un ambiente muy estable"
    else        -> null
}

fun WeatherInfo.toMaterialText(): String {
    val pressurePart = pressureHpa?.pressureBodyFeeling()?.let { ", $it" } ?: ""
    return "En $cityName el cielo está $conditionLabel y la temperatura ronda los ${tempCelsius.roundToInt()} grados$pressurePart."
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
    "Este es el clima de hoy para %s.",
    "Así pinta el tiempo hoy en %s.",
    "Vamos con el pronóstico de hoy para %s.",
    "Revisamos cómo estará el clima hoy en %s.",
)

private val REGION_SCRIPT_HEADERS_TOMORROW = listOf(
    "Este es el clima de mañana para %s.",
    "Así pinta el tiempo mañana en %s.",
    "Vamos con el pronóstico de mañana para %s.",
    "Revisamos cómo estará el clima mañana en %s.",
)

private val SUNNY_CONDITIONS = setOf("despejado", "mayormente despejado", "parcialmente nublado")

private fun tempRange(temps: List<Float>): String {
    val lo = temps.minOf { it }.roundToInt()
    val hi = temps.maxOf { it }.roundToInt()
    return if (lo == hi) "$lo" else "entre $lo y $hi"
}

fun List<WeatherForecastInfo>.toRegionScriptText(): String {
    if (isEmpty()) return ""
    val first = first()
    val regionName = first.regionName
    val isToday = first.isToday
    val timeLabel = if (isToday) "Hoy" else "Mañana"

    val headerTemplate = if (isToday) REGION_SCRIPT_HEADERS_TODAY.random()
                         else REGION_SCRIPT_HEADERS_TOMORROW.random()
    val header = headerTemplate.format(regionName)

    val indexMap = mapIndexed { i, info -> info to i }.toMap()
    val grouped = groupBy { it.conditionLabel }
        .entries
        .sortedBy { (_, cities) -> indexMap[cities.first()] ?: Int.MAX_VALUE }
    val cityLines = grouped.joinToString(" ") { (condition, cities) ->
        val names = cities.joinToString(", ") { it.cityName }
        val maxRange = tempRange(cities.map { it.tempMaxCelsius })
        val minRange = tempRange(cities.map { it.tempMinCelsius })
        "En $names se espera un cielo $condition, con máxima de $maxRange grados y mínima de $minRange."
    }

    val rainyInfos = filter { it.precipitationMm >= 1f }
    val summary = when {
        rainyInfos.size == size -> {
            "$timeLabel conviene llevar paraguas en toda la zona de $regionName."
        }
        rainyInfos.isNotEmpty() -> {
            val rainyNames = rainyInfos.joinToString(", ") { it.cityName }
            "Si andas por $rainyNames, no olvides el paraguas."
        }
        all { it.conditionLabel in SUNNY_CONDITIONS } -> {
            "$timeLabel se espera muy buen tiempo en general."
        }
        else -> ""
    }

    return listOf(header, cityLines, summary).filter { it.isNotBlank() }.joinToString(" ")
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
                "&timezone=auto&forecast_days=2"
            val call = httpClient.newBuilder()
                .callTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                .build()
                .newCall(Request.Builder().url(url).build())
            val body = call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.w(TAG, "Error al obtener pronóstico: ${resp.code}")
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
                conditionLabel = WEATHER_CODE_LABEL[codes.getInt(dayOffset)] ?: "nublado",
                tempMaxCelsius = maxTemps.getDouble(dayOffset).toFloat(),
                tempMinCelsius = minTemps.getDouble(dayOffset).toFloat(),
                precipitationMm = precips.getDouble(dayOffset).toFloat(),
                isToday        = dayOffset == 0,
            )
            forecastCacheMap = forecastCacheMap + (cacheKey to ForecastCacheEntry(System.currentTimeMillis(), info))
            info.also { Log.d(TAG, "Pronóstico obtenido ($cityName day=$dayOffset): $it") }
        } catch (e: Exception) {
            Log.w(TAG, "Excepción al obtener pronóstico: ${e.message}")
            null
        }
    }

    suspend fun fetchCurrent(lat: Double, lon: Double, cityName: String): WeatherInfo? = withContext(Dispatchers.IO) {
        try {
            val url = "$BASE_URL?latitude=$lat&longitude=$lon" +
                "&current=temperature_2m,weather_code,precipitation,surface_pressure" +
                "&timezone=auto"
            val call = httpClient.newBuilder()
                .callTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                .build()
                .newCall(Request.Builder().url(url).build())
            val body = call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.w(TAG, "Error al obtener clima actual: ${resp.code}")
                    return@withContext null
                }
                resp.body?.string() ?: return@withContext null
            }
            val current = JSONObject(body).getJSONObject("current")
            val temp = current.getDouble("temperature_2m").toFloat()
            val code = if (current.has("weather_code")) current.getInt("weather_code")
                       else current.getInt("weathercode")
            val precip = current.getDouble("precipitation").toFloat()
            val pressure = if (current.has("surface_pressure")) current.getDouble("surface_pressure").toFloat() else null
            val label = WEATHER_CODE_LABEL[code] ?: "nublado"
            WeatherInfo(cityName = cityName, tempCelsius = temp, conditionLabel = label, precipitationMm = precip, pressureHpa = pressure)
                .also { Log.d(TAG, "Clima actual obtenido ($cityName): $it") }
        } catch (e: Exception) {
            Log.w(TAG, "Excepción al obtener clima actual: ${e.message}")
            null
        }
    }
}