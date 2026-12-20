package io.pocketdj.app.radio

import java.util.Calendar

private val ANNIVERSARY_MILESTONE_TEMPLATES: List<(Int, Int) -> String> = listOf(
    { year, years -> "Se cumplen exactamente $years años desde su estreno en $year." },
    { year, years -> "Un gran aniversario: ya pasaron $years años desde que salió en $year." },
    { _, years -> "Esta canción cumple nada menos que $years años desde su lanzamiento." },
)

private val ANNIVERSARY_REGULAR_TEMPLATES: List<(Int, Int) -> String> = listOf(
    { year, years -> "Ya han pasado $years años desde que se lanzó en $year." },
    { _, years -> "Un tema que cumple $years años desde su estreno." },
    { year, years -> "Salió en $year, hace ya $years años." },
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
    private var lastReminderDay = -1
    private val announcedReminders = mutableSetOf<String>()

    internal fun setLastSlot(slot: Int) { lastAnnouncedSlot = slot }
    internal fun setLastPeriod(period: TimePeriod) { lastAnnouncedPeriod = period }

    open fun currentTime(): Pair<Int, Int> {
        val cal = Calendar.getInstance()
        return cal.get(Calendar.HOUR_OF_DAY) to cal.get(Calendar.MINUTE)
    }

    open fun currentYear(): Int = Calendar.getInstance().get(Calendar.YEAR)

    /** Arma los anuncios de hora, saludo, ID de estación, bloque especial y noticias en caché. */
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
                parts.add(buildTimeCall(hour, minute))
            }
        }

        if (settings.featureHourEnabled) {
            featureHourSongCount++
            if (featureHourSongCount >= settings.featureHourIntervalSongs) {
                featureHourSongCount = 0
                val featureText = if (!playlistName.isNullOrBlank()) {
                    "En este bloque estamos escuchando la playlist $playlistName."
                } else {
                    "Seguimos disfrutando de la selección musical en Spotify."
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
                parts.add("Últimas noticias: ${titulares.take(2).joinToString(". ")}.")
            }
        }

        if (settings.reminders.isNotEmpty()) {
            val today = Calendar.getInstance().get(Calendar.DAY_OF_YEAR)
            if (today != lastReminderDay) {
                lastReminderDay = today
                announcedReminders.clear()
            }
            val nowTotalMin = hour * 60 + minute
            settings.reminders.forEach { r ->
                val targetMin = r.hour * 60 + r.minute
                val key = "${r.hour}:${r.minute}:${r.message}"
                if (nowTotalMin in targetMin..(targetMin + 60) && key !in announcedReminders) {
                    announcedReminders.add(key)
                    parts.add("Antes de seguir con la música, un recordatorio para ti: ${r.message}.")
                }
            }
        }

        return parts.joinToString(" ").takeIf { it.isNotEmpty() }
    }

    private fun buildTimeCall(hour: Int, minute: Int): String {
        val hour12 = when {
            hour == 0 -> 12
            hour > 12 -> hour - 12
            else -> hour
        }
        val isOne = hour12 == 1
        val verb = if (isOne) "Es" else "Son"
        val article = if (isOne) "la" else "las"
        val hourWord = if (isOne) "una" else "$hour12"
        val minutePart = when (minute) {
            0 -> "en punto"
            15 -> "y cuarto"
            30 -> "y media"
            else -> "con $minute minutos"
        }
        val timePhrase = "$article $hourWord $minutePart"
        return listOf(
            "$verb $timePhrase.",
            "En este momento ${verb.lowercase()} $timePhrase.",
            "Te damos la hora: ${verb.lowercase()} $timePhrase.",
        ).random()
    }

    /**
     * Arma el comentario de aniversario cada 5 años desde el lanzamiento.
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
                " En ese mismo año ocurrió algo destacado: $event."
            }
            AnniversaryPattern.TOP3 -> {
                val top3 = info.singleRanking.take(3)
                if (top3.isEmpty()) return ""
                dayCache.markSongsUsed(year, top3.map { it.title })
                val text = top3.joinToString(", ") { "en el puesto ${it.rank}, ${it.title} de ${it.artist}" }
                " Los tres éxitos principales de ese año fueron: $text."
            }
            AnniversaryPattern.RANDOM3 -> {
                val available = dayCache.availableSongs(year, info.singleRanking)
                val songs = available.shuffled().take(3)
                if (songs.isEmpty()) return ""
                dayCache.markSongsUsed(year, songs.map { it.title })
                val text = songs.joinToString(", ") { "${it.title} de ${it.artist}" }
                " Entre las canciones más sonadas de ese año también estuvieron $text."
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
        if (period == TimePeriod.NIGHT && hour < settings.morningHour) return false
        return hour < startHour + 1
    }
}

internal fun computeSlot(hour: Int, minute: Int, intervalMinutes: Int): Int =
    hour * (60 / intervalMinutes) + minute / intervalMinutes