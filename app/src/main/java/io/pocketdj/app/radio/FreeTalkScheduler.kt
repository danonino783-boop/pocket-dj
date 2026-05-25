package io.pocketdj.app.radio

import android.content.Context
import android.content.SharedPreferences

private const val PREFS_NAME = "free_talk_scheduler"
private const val KEY_LAST_INSERT_MS = "last_insert_ms"
private const val KEY_LAST_DATE_MENTION_MS = "last_date_mention_ms"
private const val DATE_MENTION_INTERVAL_MS = 6 * 60 * 60 * 1000L  // 6時間

class FreeTalkScheduler(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun shouldInsert(settings: RadioSettings): Boolean {
        if (!settings.freeTalkEnabled) return false
        return when (settings.freeTalkFrequency) {
            FreeTalkFrequency.HIGH -> true
            FreeTalkFrequency.NORMAL -> elapsedMinutes() >= 30
            FreeTalkFrequency.LOW    -> elapsedMinutes() >= 60
        }
    }

    fun recordInsert() {
        prefs.edit().putLong(KEY_LAST_INSERT_MS, System.currentTimeMillis()).apply()
    }

    fun canMentionDate(): Boolean {
        val last = prefs.getLong(KEY_LAST_DATE_MENTION_MS, 0L)
        if (last == 0L) return true
        return (System.currentTimeMillis() - last) >= DATE_MENTION_INTERVAL_MS
    }

    fun recordDateMention() {
        prefs.edit().putLong(KEY_LAST_DATE_MENTION_MS, System.currentTimeMillis()).apply()
    }

    private fun elapsedMinutes(): Long {
        val last = prefs.getLong(KEY_LAST_INSERT_MS, 0L)
        if (last == 0L) return Long.MAX_VALUE
        return (System.currentTimeMillis() - last) / 60_000L
    }
}
