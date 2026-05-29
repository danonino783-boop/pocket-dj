package io.pocketdj.app.radio

import java.util.Calendar

private val TIME_CALL_TEMPLATES: List<(Int, String) -> String> = listOf(
    { hour, minutePart -> "ただいまの時刻は${hour}時${minutePart}です。" },
    { hour, minutePart -> "時刻は${hour}時${minutePart}をお知らせします。" },
    { hour, minutePart -> "ただいまの時刻は${hour}時${minutePart}になります。" },
)

private val ANNIVERSARY_MILESTONE_TEMPLATES: List<(Int, Int) -> String> = listOf(
    { year, years -> "${year}年のリリースからちょうど${years}年になりますね。" },
    { year, years -> "${year}年リリースから、ついに${years}年の節目を迎えました。" },
    { _, years -> "リリースからちょうど${years}年が経ちます。" },
)

private val ANNIVERSARY_REGULAR_TEMPLATES: List<(Int, Int) -> String> = listOf(
    { year, years -> "${year}年リリースから${years}年になりますね。" },
    { _, years -> "リリースからちょうど${years}年の作品です。" },
    { year, years -> "${year}年の作品、リリースから${years}年経ちました。" },
)

private enum class AnniversaryPattern { EVENT, TOP3, RANDOM3 }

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

    open fun currentYear(): Int = Calendar.getInstance().get(Calendar.YEAR)

    fun buildAnnouncement(
        settings: RadioSettings,
        playlistName: String? = null,
        releaseYear: Int? = null,
        musicYearInfo: MusicYearInfo? = null,
    ): String? {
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

        if (settings.anniversaryTalkEnabled && releaseYear != null) {
            val elapsed = currentYear() - releaseYear
            if (elapsed > 0 && elapsed % 5 == 0) {
                val templates = if (elapsed % 10 == 0) ANNIVERSARY_MILESTONE_TEMPLATES else ANNIVERSARY_REGULAR_TEMPLATES
                val baseText = templates.random()(releaseYear, elapsed)
                val suffix = buildAnniversarySuffix(musicYearInfo)
                parts.add(baseText + suffix)
            }
        }

        return parts.joinToString("").takeIf { it.isNotEmpty() }
    }

    private fun buildAnniversarySuffix(info: MusicYearInfo?): String {
        if (info == null) return ""
        return when (AnniversaryPattern.entries.random()) {
            AnniversaryPattern.EVENT -> {
                val event = info.events.randomOrNull() ?: return ""
                "その年、${event}"
            }
            AnniversaryPattern.TOP3 -> {
                val top3 = info.singleRanking.take(3)
                if (top3.isEmpty()) return ""
                val text = top3.joinToString("、") { "${it.rank}位 ${it.artist}「${it.title}」" }
                "その年の年間シングルTOP3は${text}でした。"
            }
            AnniversaryPattern.RANDOM3 -> {
                val songs = info.singleRanking.shuffled().take(3).map { "「${it.title}」" }
                if (songs.isEmpty()) return ""
                "この年のヒット曲には${songs.joinToString("や")}などがありました。"
            }
        }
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
