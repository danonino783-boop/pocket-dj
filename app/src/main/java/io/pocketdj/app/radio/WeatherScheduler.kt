package io.pocketdj.app.radio

import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private const val PREFS_NAME = "weather_scheduler"

enum class WeatherSlot {
    TODAY,    // 6〜11時 → 今日の天気
    TOMORROW, // 18〜23時 → 明日の天気
}

class WeatherScheduler(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    init {
        cleanOldKeys()
    }

    fun currentSlot(): WeatherSlot? =
        currentSlot(Calendar.getInstance().get(Calendar.HOUR_OF_DAY))

    fun currentSlot(hour: Int): WeatherSlot? = when (hour) {
        in 6..11  -> WeatherSlot.TODAY
        in 18..23 -> WeatherSlot.TOMORROW
        else      -> null
    }

    fun isDone(slot: WeatherSlot): Boolean =
        prefs.getBoolean(dateKey(slot), false)

    fun markDone(slot: WeatherSlot) {
        prefs.edit().putBoolean(dateKey(slot), true).apply()
    }

    fun shouldInsert(settings: RadioSettings): WeatherSlot? =
        shouldInsert(settings, Calendar.getInstance().get(Calendar.HOUR_OF_DAY))

    fun shouldInsert(settings: RadioSettings, hour: Int): WeatherSlot? {
        if (!settings.radioFeaturesEnabled) return null
        if (!settings.weatherForecastEnabled) return null
        val slot = currentSlot(hour) ?: return null
        if (isDone(slot)) return null
        return slot
    }

    private fun dateKey(slot: WeatherSlot): String {
        val today = SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date())
        return "${today}_${slot.name}"
    }

    private fun cleanOldKeys() {
        val today = SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date())
        val toDelete = prefs.all.keys.filter { !it.startsWith(today) }
        if (toDelete.isNotEmpty()) {
            prefs.edit().apply { toDelete.forEach { remove(it) } }.apply()
        }
    }
}
