package io.pocketdj.app.radio

import java.util.Calendar
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AnniversaryDayCache @Inject constructor() {

    private var cachedDay: Int = -1

    private val usedPatterns = mutableMapOf<Int, MutableSet<AnniversaryPattern>>()
    private val usedEvents   = mutableMapOf<Int, MutableSet<String>>()
    private val usedSongs    = mutableMapOf<Int, MutableSet<String>>()

    private fun resetIfNewDay() {
        val today = Calendar.getInstance().get(Calendar.DAY_OF_YEAR)
        if (today != cachedDay) {
            cachedDay = today
            usedPatterns.clear()
            usedEvents.clear()
            usedSongs.clear()
        }
    }

    internal fun availablePatterns(year: Int): List<AnniversaryPattern> {
        resetIfNewDay()
        val used = usedPatterns[year] ?: emptySet()
        val available = AnniversaryPattern.entries.filter { it !in used }
        return available.ifEmpty {
            usedPatterns.remove(year)
            AnniversaryPattern.entries
        }
    }

    internal fun markPatternUsed(year: Int, pattern: AnniversaryPattern) {
        resetIfNewDay()
        usedPatterns.getOrPut(year) { mutableSetOf() }.add(pattern)
    }

    fun availableEvents(year: Int, all: List<String>): List<String> {
        resetIfNewDay()
        val used = usedEvents[year] ?: emptySet()
        val available = all.filter { it !in used }
        return available.ifEmpty {
            usedEvents.remove(year)
            all
        }
    }

    fun markEventUsed(year: Int, event: String) {
        resetIfNewDay()
        usedEvents.getOrPut(year) { mutableSetOf() }.add(event)
    }

    fun availableSongs(year: Int, all: List<RankedTrack>): List<RankedTrack> {
        resetIfNewDay()
        val used = usedSongs[year] ?: emptySet()
        val available = all.filter { it.title !in used }
        return available.ifEmpty {
            usedSongs.remove(year)
            all
        }
    }

    fun markSongsUsed(year: Int, titles: List<String>) {
        resetIfNewDay()
        usedSongs.getOrPut(year) { mutableSetOf() }.addAll(titles)
    }
}
