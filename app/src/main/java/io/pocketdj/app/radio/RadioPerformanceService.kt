package io.pocketdj.app.radio

import java.util.Calendar

private val TIME_CALL_TEMPLATES: List<(Int, String) -> String> = listOf(
    { hour, minutePart -> "ただいまの時刻は${hour}時${minutePart}です。" },
    { hour, minutePart -> "時刻は${hour}時${minutePart}をお知らせします。" },
    { hour, minutePart -> "ただいまの時刻は${hour}時${minutePart}になります。" },
)

open class RadioPerformanceService(store: RadioSettingsStore) {

    private val initialSettings = store.settings
    internal var lastAnnouncedSlot =
        computeSlot(currentTime().first, currentTime().second, initialSettings.timeCallIntervalMinutes)
    internal var lastAnnouncedPeriod: TimePeriod = initialSettings.periodOf(currentTime().first)
    internal var stationIdSongCount = 0
    internal var featureHourSongCount = 0

    internal fun setLastSlot(slot: Int) { lastAnnouncedSlot = slot }
    internal fun setLastPeriod(period: TimePeriod) { lastAnnouncedPeriod = period }

    open fun currentTime(): Pair<Int, Int> {
        val cal = Calendar.getInstance()
        return cal.get(Calendar.HOUR_OF_DAY) to cal.get(Calendar.MINUTE)
    }

    fun buildAnnouncement(settings: RadioSettings, playlistName: String? = null): String? {
        val (hour, minute) = currentTime()
        val parts = mutableListOf<String>()

        if (settings.greetingEnabled) {
            val currentPeriod = settings.periodOf(hour)
            if (currentPeriod != lastAnnouncedPeriod) {
                lastAnnouncedPeriod = currentPeriod
                parts.add(greetingText(currentPeriod, settings))
            }
        }

        if (settings.timeCallEnabled) {
            val currentSlot = computeSlot(hour, minute, settings.timeCallIntervalMinutes)
            if (currentSlot != lastAnnouncedSlot) {
                lastAnnouncedSlot = currentSlot
                val minutePart = if (minute == 0) "ちょうど" else "${minute}分"
                parts.add(TIME_CALL_TEMPLATES.random()(hour, minutePart))
            }
        }

        if (settings.featureHourEnabled && !playlistName.isNullOrBlank()) {
            featureHourSongCount++
            if (featureHourSongCount >= settings.featureHourIntervalSongs) {
                featureHourSongCount = 0
                parts.add("この時間帯は${playlistName}のプレイリストからお届けしています。")
            }
        }

        if (settings.stationIdEnabled && settings.stationIdTexts.isNotEmpty()) {
            stationIdSongCount++
            if (stationIdSongCount >= settings.stationIdIntervalSongs) {
                stationIdSongCount = 0
                parts.add(settings.stationIdTexts.random())
            }
        }

        return parts.joinToString("").takeIf { it.isNotEmpty() }
    }

    private fun greetingText(period: TimePeriod, settings: RadioSettings): String = when (period) {
        TimePeriod.MORNING -> settings.morningGreeting
        TimePeriod.NOON    -> settings.noonGreeting
        TimePeriod.EVENING -> settings.eveningGreeting
        TimePeriod.NIGHT   -> settings.nightGreeting
    }
}

internal fun computeSlot(hour: Int, minute: Int, intervalMinutes: Int): Int =
    hour * (60 / intervalMinutes) + minute / intervalMinutes
