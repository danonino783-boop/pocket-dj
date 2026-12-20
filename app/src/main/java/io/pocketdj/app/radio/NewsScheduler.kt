package io.pocketdj.app.radio

import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

const val NEWS_OUTRO = "Hasta aquí el resumen de noticias. Seguimos con la música."

private const val PREFS_NAME = "news_scheduler"

enum class NewsSlot(val intro: String) {
    MORNING("Buenos días. Estas son las noticias de la mañana."),
    NOON("Buenas tardes. Vamos con el resumen informativo del mediodía."),
    EVENING("Es momento de revisar las noticias de la tarde."),
    NIGHT("Antes de seguir con la música, te comparto las noticias de la noche."),
}

class NewsScheduler(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    init {
        cleanOldKeys()
    }

    fun currentSlot(): NewsSlot? {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when (hour) {
            in 6..10  -> NewsSlot.MORNING
            in 12..14 -> NewsSlot.NOON
            in 17..19 -> NewsSlot.EVENING
            in 21..23 -> NewsSlot.NIGHT
            else      -> null
        }
    }

    fun isDone(slot: NewsSlot): Boolean {
        val key = dateKey(slot)
        return prefs.getBoolean(key, false)
    }

    fun markDone(slot: NewsSlot) {
        prefs.edit().putBoolean(dateKey(slot), true).apply()
    }

    fun shouldInsert(settings: RadioSettings): NewsSlot? {
        if (!settings.radioFeaturesEnabled) return null
        if (!settings.newsEnabled) return null
        val slot = currentSlot() ?: return null
        val slotEnabled = when (slot) {
            NewsSlot.MORNING -> settings.newsMorningEnabled
            NewsSlot.NOON    -> settings.newsNoonEnabled
            NewsSlot.EVENING -> settings.newsEveningEnabled
            NewsSlot.NIGHT   -> settings.newsNightEnabled
        }
        if (!slotEnabled) return null
        if (isDone(slot)) return null
        return slot
    }

    private fun dateKey(slot: NewsSlot): String {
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