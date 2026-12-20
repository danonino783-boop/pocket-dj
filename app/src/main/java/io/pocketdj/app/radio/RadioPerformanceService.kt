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

internal enum class AnniversaryPattern { EVENT, TOP3, RANDOM3 }

open class RadioPerformanceService(
    store: RadioSettingsStore,
    private val dayCache: AnniversaryDayCache = AnniversaryDayCache(),
) {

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

    /** 時報・挨拶・ステーションID・特集枠を組み立てる。アニバーサリーは含まない。 */
    fun buildAnnouncement(
        settings: RadioSettings,
        playlistName: String? = null,
    ): String? {
        if (!settings.radioFeaturesEnabled) return null
        val (hour, minute) = currentTime()
        val parts = mutableListOf<String>()

        if (settings.greetingEnabled) {
            val currentPeriod = settings.periodOf(hour)
            if (currentPeriod != lastAnnouncedPeriod) {
                lastAnnouncedPeriod = currentPeriod
                if (isWithinGreetingWindow(hour, currentPeriod, settings)) {
                    parts.add(greetingText(currentPeriod, settings))
                }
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

        if (settings.featureHourEnabled) {
            featureHourSongCount++
            if (featureHourSongCount >= settings.featureHourIntervalSongs) {
                featureHourSongCount = 0
                val featureText = if (!playlistName.isNullOrBlank()) {
                    "この時間帯は${playlistName}のプレイリストからお届けしています。"
                } else {
                    "この時間はSpotifyのオススメ音楽をお届けしています。"
                }
                parts.add(featureText)
            }
        }

        if (settings.stationIdEnabled && settings.stationIdTexts.isNotEmpty()) {
            stationIdSongCount++
            if (stationIdSongCount >= settings.stationIdIntervalSongs) {
                stationIdSongCount = 0
                parts.add(settings.stationIdTexts.random())
            }
        }
        
        if (settings.newsEnabled) {
            val titulares = NewsSyncWorker.leerCacheDeNoticias()
            if (titulares.isNotEmpty()) {
                parts.add("Últimas noticias: ${titulares.take(2).joinToString(". ")}. ")
            }
        }

        return parts.joinToString("").takeIf { it.isNotEmpty() }
    }

    /**
     * アニバーサリーテキストを組み立てる。
     * 5年周年以外・設定無効・musicYearInfoがnullの場合は null を返す。
     */
    fun buildAnniversaryText(
        settings: RadioSettings,
        releaseYear: Int,
        elapsed: Int,
        musicYearInfo: MusicYearInfo?,
    ): String? {
        if (!settings.anniversaryTalkEnabled) return null
        if (elapsed <= 0 || elapsed % 5 != 0) return null
        val templates = if (elapsed % 10 == 0) ANNIVERSARY_MILESTONE_TEMPLATES else ANNIVERSARY_REGULAR_TEMPLATES
        val baseText = templates.random()(releaseYear, elapsed)
        val suffix = buildAnniversarySuffix(releaseYear, musicYearInfo)
        return baseText + suffix
    }

    private fun buildAnniversarySuffix(year: Int, info: MusicYearInfo?): String {
        if (info == null) return ""
        val pattern = dayCache.availablePatterns(year).random()
        dayCache.markPatternUsed(year, pattern)
        return when (pattern) {
            AnniversaryPattern.EVENT -> {
                val event = dayCache.availableEvents(year, info.events).randomOrNull() ?: return ""
                dayCache.markEventUsed(year, event)
                "その年、${event}と、いう出来事がありました。"
            }
            AnniversaryPattern.TOP3 -> {
                val top3 = info.singleRanking.take(3)
                if (top3.isEmpty()) return ""
                dayCache.markSongsUsed(year, top3.map { it.title })
                val text = top3.joinToString("、") { "${it.rank}位 ${it.artist}「${it.title}」" }
                "その年の年間シングルTOP3は${text}でした。"
            }
            AnniversaryPattern.RANDOM3 -> {
                val available = dayCache.availableSongs(year, info.singleRanking)
                val songs = available.shuffled().take(3)
                if (songs.isEmpty()) return ""
                dayCache.markSongsUsed(year, songs.map { it.title })
                "この年のヒット曲には${songs.joinToString("や") { "${it.artist}「${it.title}」" }}などがありました。"
            }
        }
    }

    private fun greetingText(period: TimePeriod, settings: RadioSettings): String = when (period) {
        TimePeriod.MORNING -> settings.morningGreeting
        TimePeriod.NOON    -> settings.noonGreeting
        TimePeriod.EVENING -> settings.eveningGreeting
        TimePeriod.NIGHT   -> settings.nightGreeting
    }

    private fun isWithinGreetingWindow(hour: Int, period: TimePeriod, settings: RadioSettings): Boolean {
        val startHour = when (period) {
            TimePeriod.MORNING -> settings.morningHour
            TimePeriod.NOON    -> settings.noonHour
            TimePeriod.EVENING -> settings.eveningHour
            TimePeriod.NIGHT   -> settings.nightHour
        }
        // NIGHT は深夜0時以降（折り返し後）は開始から大きく外れているのでスキップ
        if (period == TimePeriod.NIGHT && hour < settings.morningHour) return false
        return hour < startHour + 1
    }
}

internal fun computeSlot(hour: Int, minute: Int, intervalMinutes: Int): Int =
    hour * (60 / intervalMinutes) + minute / intervalMinutes
