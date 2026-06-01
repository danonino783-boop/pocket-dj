package io.pocketdj.app.radio

import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RadioPerformanceServiceTest {

    private lateinit var store: RadioSettingsStore
    private val defaultSettings = RadioSettings(
        timeCallEnabled = true,
        timeCallIntervalMinutes = 30,
        greetingEnabled = true,
    )

    @Before
    fun setUp() {
        store = mockk()
        every { store.settings } returns defaultSettings
    }

    // ─── computeSlot ──────────────────────────────────────────────────

    @Test
    fun `computeSlot with 30min interval`() {
        assert(computeSlot(12, 0, 30) == 24)
        assert(computeSlot(12, 29, 30) == 24)
        assert(computeSlot(12, 30, 30) == 25)
        assert(computeSlot(12, 59, 30) == 25)
    }

    @Test
    fun `computeSlot with 60min interval`() {
        assert(computeSlot(6, 0, 60) == 6)
        assert(computeSlot(6, 59, 60) == 6)
        assert(computeSlot(7, 0, 60) == 7)
    }

    @Test
    fun `computeSlot with 15min interval`() {
        assert(computeSlot(12, 0, 15) == 48)
        assert(computeSlot(12, 14, 15) == 48)
        assert(computeSlot(12, 15, 15) == 49)
    }

    // ─── Time call announcement ───────────────────────────────────────

    @Test
    fun `buildAnnouncement returns time call text when slot changes`() {
        val service = makeServiceAt(hour = 12, minute = 5, intervalMinutes = 30, lastSlot = 99)
        val result = service.buildAnnouncement(defaultSettings.copy(greetingEnabled = false))
        assertNotNull(result)
        assertTrue(result!!.contains("12"))
        assertTrue(result.contains("5分"))
    }

    @Test
    fun `buildAnnouncement uses ちょうど when minute is 0`() {
        val service = makeServiceAt(hour = 9, minute = 0, intervalMinutes = 30, lastSlot = 99)
        val result = service.buildAnnouncement(defaultSettings.copy(greetingEnabled = false))
        assertNotNull(result)
        assertTrue(result!!.contains("ちょうど"))
    }

    @Test
    fun `buildAnnouncement returns null when same slot called twice`() {
        val slot = computeSlot(12, 5, 30)
        val service = makeServiceAt(hour = 12, minute = 5, intervalMinutes = 30, lastSlot = slot)
        val result = service.buildAnnouncement(defaultSettings.copy(greetingEnabled = false))
        assertNull(result)
    }

    @Test
    fun `buildAnnouncement returns null when time call disabled`() {
        val service = makeServiceAt(hour = 12, minute = 5, intervalMinutes = 30, lastSlot = 99)
        val result = service.buildAnnouncement(defaultSettings.copy(timeCallEnabled = false, greetingEnabled = false))
        assertNull(result)
    }

    // ─── Greeting announcement ────────────────────────────────────────

    @Test
    fun `buildAnnouncement returns greeting when period changes`() {
        val settings = defaultSettings.copy(timeCallEnabled = false)
        val service = makeServiceAt(
            hour = 12, minute = 0, intervalMinutes = 30,
            lastSlot = computeSlot(12, 0, 30),
            lastPeriod = TimePeriod.MORNING,
        )
        val result = service.buildAnnouncement(settings)
        assertNotNull(result)
        assertTrue(result!!.contains(defaultSettings.noonGreeting))
    }

    @Test
    fun `buildAnnouncement returns null when period has not changed`() {
        val settings = defaultSettings.copy(timeCallEnabled = false)
        val service = makeServiceAt(
            hour = 8, minute = 0, intervalMinutes = 30,
            lastSlot = computeSlot(8, 0, 30),
            lastPeriod = TimePeriod.MORNING,
        )
        val result = service.buildAnnouncement(settings)
        assertNull(result)
    }

    @Test
    fun `buildAnnouncement fires greeting at exact start hour`() {
        val settings = defaultSettings.copy(timeCallEnabled = false, morningHour = 6)
        val service = makeServiceAt(
            hour = 6, minute = 30, intervalMinutes = 30,
            lastSlot = computeSlot(6, 30, 30),
            lastPeriod = TimePeriod.NIGHT,
        )
        val result = service.buildAnnouncement(settings)
        assertNotNull(result)
        assertTrue(result!!.contains(settings.morningGreeting))
    }

    @Test
    fun `buildAnnouncement skips greeting when period change detected 1 hour after start`() {
        val settings = defaultSettings.copy(timeCallEnabled = false, morningHour = 6)
        val service = makeServiceAt(
            hour = 7, minute = 0, intervalMinutes = 30,
            lastSlot = computeSlot(7, 0, 30),
            lastPeriod = TimePeriod.NIGHT,
        )
        val result = service.buildAnnouncement(settings)
        assertNull(result)
    }

    @Test
    fun `buildAnnouncement skips greeting when period change detected well after start`() {
        val settings = defaultSettings.copy(timeCallEnabled = false, morningHour = 6)
        val service = makeServiceAt(
            hour = 9, minute = 0, intervalMinutes = 30,
            lastSlot = computeSlot(9, 0, 30),
            lastPeriod = TimePeriod.NIGHT,
        )
        val result = service.buildAnnouncement(settings)
        assertNull(result)
    }

    @Test
    fun `buildAnnouncement skips night greeting past midnight`() {
        val settings = defaultSettings.copy(timeCallEnabled = false, nightHour = 22)
        val service = makeServiceAt(
            hour = 0, minute = 0, intervalMinutes = 30,
            lastSlot = computeSlot(0, 0, 30),
            lastPeriod = TimePeriod.EVENING,
        )
        val result = service.buildAnnouncement(settings)
        assertNull(result)
    }

    @Test
    fun `buildAnnouncement returns null when greeting disabled`() {
        val settings = defaultSettings.copy(timeCallEnabled = false, greetingEnabled = false)
        val service = makeServiceAt(
            hour = 12, minute = 0, intervalMinutes = 30,
            lastSlot = computeSlot(12, 0, 30),
            lastPeriod = TimePeriod.MORNING,
        )
        val result = service.buildAnnouncement(settings)
        assertNull(result)
    }

    // ─── Combined announcement ────────────────────────────────────────

    @Test
    fun `buildAnnouncement puts greeting before time call when both trigger`() {
        val service = makeServiceAt(
            hour = 12, minute = 5, intervalMinutes = 30,
            lastSlot = 99,
            lastPeriod = TimePeriod.MORNING,
        )
        val result = service.buildAnnouncement(defaultSettings)
        assertNotNull(result)
        val greetingSnippet = defaultSettings.noonGreeting.take(6)
        val greetingIdx = result!!.indexOf(greetingSnippet)
        val timeIdx = result.indexOf("12")
        assertTrue(greetingIdx >= 0)
        assertTrue(timeIdx >= 0)
        assertTrue("greeting should come before time call", greetingIdx < timeIdx)
    }

    // ─── Station ID ───────────────────────────────────────────────────

    @Test
    fun `buildAnnouncement inserts station ID on Nth song`() {
        val settings = baseSettings.copy(stationIdEnabled = true, stationIdIntervalSongs = 3,
            stationIdTexts = listOf("Pocket DJ です"))
        val service = makeServiceAt(hour = 9, minute = 0, intervalMinutes = 30,
            lastSlot = computeSlot(9, 0, 30), lastPeriod = TimePeriod.MORNING)
        service.stationIdSongCount = 2  // 次の呼び出しが3曲目

        val result = service.buildAnnouncement(settings)
        assertNotNull(result)
        assertTrue(result!!.contains("Pocket DJ です"))
    }

    @Test
    fun `buildAnnouncement does not insert station ID before Nth song`() {
        val settings = baseSettings.copy(stationIdEnabled = true, stationIdIntervalSongs = 3,
            stationIdTexts = listOf("Pocket DJ です"))
        val service = makeServiceAt(hour = 9, minute = 0, intervalMinutes = 30,
            lastSlot = computeSlot(9, 0, 30), lastPeriod = TimePeriod.MORNING)
        service.stationIdSongCount = 1  // 次の呼び出しが2曲目

        val result = service.buildAnnouncement(settings)
        assertNull(result)
    }

    @Test
    fun `buildAnnouncement resets station ID counter after insertion`() {
        val settings = baseSettings.copy(stationIdEnabled = true, stationIdIntervalSongs = 3,
            stationIdTexts = listOf("Pocket DJ です"))
        val service = makeServiceAt(hour = 9, minute = 0, intervalMinutes = 30,
            lastSlot = computeSlot(9, 0, 30), lastPeriod = TimePeriod.MORNING)
        service.stationIdSongCount = 2

        service.buildAnnouncement(settings)  // 挿入 → リセット
        assert(service.stationIdSongCount == 0)

        val result = service.buildAnnouncement(settings)
        assertNull(result)  // リセット後は1曲目なので挿入されない
    }

    @Test
    fun `buildAnnouncement does not insert station ID when disabled`() {
        val settings = baseSettings.copy(stationIdEnabled = false,
            stationIdTexts = listOf("Pocket DJ です"))
        val service = makeServiceAt(hour = 9, minute = 0, intervalMinutes = 30,
            lastSlot = computeSlot(9, 0, 30), lastPeriod = TimePeriod.MORNING)
        service.stationIdSongCount = 99

        val result = service.buildAnnouncement(settings)
        assertNull(result)
    }

    @Test
    fun `buildAnnouncement does not insert station ID when text list is empty`() {
        val settings = baseSettings.copy(stationIdEnabled = true, stationIdIntervalSongs = 1,
            stationIdTexts = emptyList())
        val service = makeServiceAt(hour = 9, minute = 0, intervalMinutes = 30,
            lastSlot = computeSlot(9, 0, 30), lastPeriod = TimePeriod.MORNING)

        val result = service.buildAnnouncement(settings)
        assertNull(result)
    }

    // ─── Feature Hour ─────────────────────────────────────────────────

    @Test
    fun `buildAnnouncement inserts feature hour on Nth song with playlist name`() {
        val settings = baseSettings.copy(featureHourEnabled = true, featureHourIntervalSongs = 5)
        val service = makeServiceAt(hour = 9, minute = 0, intervalMinutes = 30,
            lastSlot = computeSlot(9, 0, 30), lastPeriod = TimePeriod.MORNING)
        service.featureHourSongCount = 4

        val result = service.buildAnnouncement(settings, playlistName = "朝のジャズ")
        assertNotNull(result)
        assertTrue(result!!.contains("朝のジャズ"))
    }

    @Test
    fun `buildAnnouncement does not insert feature hour before Nth song`() {
        val settings = baseSettings.copy(featureHourEnabled = true, featureHourIntervalSongs = 5)
        val service = makeServiceAt(hour = 9, minute = 0, intervalMinutes = 30,
            lastSlot = computeSlot(9, 0, 30), lastPeriod = TimePeriod.MORNING)
        service.featureHourSongCount = 3

        val result = service.buildAnnouncement(settings, playlistName = "朝のジャズ")
        assertNull(result)
    }

    @Test
    fun `buildAnnouncement does not insert feature hour when disabled`() {
        val settings = baseSettings.copy(featureHourEnabled = false, featureHourIntervalSongs = 1)
        val service = makeServiceAt(hour = 9, minute = 0, intervalMinutes = 30,
            lastSlot = computeSlot(9, 0, 30), lastPeriod = TimePeriod.MORNING)
        service.featureHourSongCount = 99

        val result = service.buildAnnouncement(settings, playlistName = "朝のジャズ")
        assertNull(result)
    }

    @Test
    fun `buildAnnouncement inserts fallback text when playlistName is null`() {
        val settings = baseSettings.copy(featureHourEnabled = true, featureHourIntervalSongs = 1)
        val service = makeServiceAt(hour = 9, minute = 0, intervalMinutes = 30,
            lastSlot = computeSlot(9, 0, 30), lastPeriod = TimePeriod.MORNING)
        service.featureHourSongCount = 0

        val result = service.buildAnnouncement(settings, playlistName = null)
        assertNotNull(result)
        assertTrue(result!!.contains("Spotifyのオススメ"))
    }

    @Test
    fun `buildAnnouncement inserts fallback text when playlistName is blank`() {
        val settings = baseSettings.copy(featureHourEnabled = true, featureHourIntervalSongs = 1)
        val service = makeServiceAt(hour = 9, minute = 0, intervalMinutes = 30,
            lastSlot = computeSlot(9, 0, 30), lastPeriod = TimePeriod.MORNING)
        service.featureHourSongCount = 0

        val result = service.buildAnnouncement(settings, playlistName = "  ")
        assertNotNull(result)
        assertTrue(result!!.contains("Spotifyのオススメ"))
    }

    // ─── Anniversary Talk ──────────────────────────────────────────────

    @Test
    fun `buildAnniversaryText returns text when elapsed is multiple of 5`() {
        val settings = baseSettings.copy(anniversaryTalkEnabled = true)
        val service = makeServiceAt(hour = 9, minute = 0, intervalMinutes = 30,
            lastSlot = computeSlot(9, 0, 30), lastPeriod = TimePeriod.MORNING, year = 2026)
        val result = service.buildAnniversaryText(settings, releaseYear = 2021, elapsed = 5, musicYearInfo = null)
        assertNotNull(result)
        assertTrue(result!!.contains("5年"))
    }

    @Test
    fun `buildAnniversaryText returns milestone text when elapsed is multiple of 10`() {
        val settings = baseSettings.copy(anniversaryTalkEnabled = true)
        val service = makeServiceAt(hour = 9, minute = 0, intervalMinutes = 30,
            lastSlot = computeSlot(9, 0, 30), lastPeriod = TimePeriod.MORNING, year = 2026)
        val result = service.buildAnniversaryText(settings, releaseYear = 2016, elapsed = 10, musicYearInfo = null)
        assertNotNull(result)
        assertTrue(result!!.contains("10年"))
    }

    @Test
    fun `buildAnniversaryText returns null when elapsed is not multiple of 5`() {
        val settings = baseSettings.copy(anniversaryTalkEnabled = true)
        val service = makeServiceAt(hour = 9, minute = 0, intervalMinutes = 30,
            lastSlot = computeSlot(9, 0, 30), lastPeriod = TimePeriod.MORNING, year = 2026)
        assertNull(service.buildAnniversaryText(settings, releaseYear = 2023, elapsed = 3, musicYearInfo = null))
    }

    @Test
    fun `buildAnniversaryText returns null when elapsed is 0 or negative`() {
        val settings = baseSettings.copy(anniversaryTalkEnabled = true)
        val service = makeServiceAt(hour = 9, minute = 0, intervalMinutes = 30,
            lastSlot = computeSlot(9, 0, 30), lastPeriod = TimePeriod.MORNING, year = 2026)
        assertNull(service.buildAnniversaryText(settings, releaseYear = 2026, elapsed = 0, musicYearInfo = null))
        assertNull(service.buildAnniversaryText(settings, releaseYear = 2030, elapsed = -4, musicYearInfo = null))
    }

    @Test
    fun `buildAnniversaryText returns null when anniversaryTalkEnabled is false`() {
        val settings = baseSettings.copy(anniversaryTalkEnabled = false)
        val service = makeServiceAt(hour = 9, minute = 0, intervalMinutes = 30,
            lastSlot = computeSlot(9, 0, 30), lastPeriod = TimePeriod.MORNING, year = 2026)
        assertNull(service.buildAnniversaryText(settings, releaseYear = 2016, elapsed = 10, musicYearInfo = null))
    }

    @Test
    fun `buildAnniversaryText includes musicYearInfo suffix when provided`() {
        val settings = baseSettings.copy(anniversaryTalkEnabled = true)
        val service = makeServiceAt(hour = 9, minute = 0, intervalMinutes = 30,
            lastSlot = computeSlot(9, 0, 30), lastPeriod = TimePeriod.MORNING, year = 2026)
        val info = io.pocketdj.app.radio.MusicYearInfo(
            events = listOf("SPEEDがデビューした年でもあります"),
            singleRanking = listOf(
                io.pocketdj.app.radio.RankedTrack(1, "SPEED", "Body & Soul"),
                io.pocketdj.app.radio.RankedTrack(2, "Globe", "Departures"),
                io.pocketdj.app.radio.RankedTrack(3, "安室奈美恵", "Can You Celebrate?"),
            ),
        )
        val results = (1..20).map {
            service.buildAnniversaryText(settings, releaseYear = 2016, elapsed = 10, musicYearInfo = info)
        }
        assertTrue(results.any { it?.contains("SPEED") == true || it?.contains("Body & Soul") == true })
        assertNotNull(results.first())
    }

    @Test
    fun `buildAnniversaryText RANDOM3 includes artist name with song title`() {
        val settings = baseSettings.copy(anniversaryTalkEnabled = true)
        val service = makeServiceAt(hour = 9, minute = 0, intervalMinutes = 30,
            lastSlot = computeSlot(9, 0, 30), lastPeriod = TimePeriod.MORNING, year = 2026)
        val info = io.pocketdj.app.radio.MusicYearInfo(
            events = emptyList(),
            singleRanking = listOf(
                io.pocketdj.app.radio.RankedTrack(1, "SPEED", "Body & Soul"),
                io.pocketdj.app.radio.RankedTrack(2, "Globe", "Departures"),
                io.pocketdj.app.radio.RankedTrack(3, "安室奈美恵", "Can You Celebrate?"),
                io.pocketdj.app.radio.RankedTrack(4, "SMAP", "夜空ノムコウ"),
                io.pocketdj.app.radio.RankedTrack(5, "モーニング娘。", "LOVEマシーン"),
            ),
        )
        // RANDOM3 パターンが選ばれるまで繰り返す（ヒット曲には〜という文言で判定）
        val results = (1..50).mapNotNull {
            service.buildAnniversaryText(settings, releaseYear = 2016, elapsed = 10, musicYearInfo = info)
        }
        val random3Results = results.filter { it.contains("ヒット曲には") }
        if (random3Results.isNotEmpty()) {
            // RANDOM3 が選ばれた場合、アーティスト名が含まれていること
            random3Results.forEach { result ->
                assertTrue(
                    "RANDOM3テキストにアーティスト名が含まれていない: $result",
                    listOf("SPEED", "Globe", "安室奈美恵", "SMAP", "モーニング娘。").any { artist -> result.contains(artist) }
                )
            }
        }
    }

    @Test
    fun `buildAnnouncement does not include anniversary text`() {
        // buildAnnouncement はアニバーサリーを含まない
        val settings = baseSettings.copy(anniversaryTalkEnabled = true)
        val service = makeServiceAt(hour = 9, minute = 0, intervalMinutes = 30,
            lastSlot = computeSlot(9, 0, 30), lastPeriod = TimePeriod.MORNING, year = 2026)
        val result = service.buildAnnouncement(settings)
        assertNull(result)
    }

    // ─── Helpers ──────────────────────────────────────────────────────

    private val baseSettings = defaultSettings.copy(
        stationIdEnabled = false,
        featureHourEnabled = false,
        anniversaryTalkEnabled = false,
    )

    private fun makeServiceAt(
        hour: Int,
        minute: Int,
        intervalMinutes: Int,
        lastSlot: Int,
        lastPeriod: TimePeriod = TimePeriod.NIGHT,
        year: Int = 2026,
    ): RadioPerformanceService {
        every { store.settings } returns defaultSettings.copy(timeCallIntervalMinutes = intervalMinutes)
        return object : RadioPerformanceService(store) {
            init {
                setLastSlot(lastSlot)
                setLastPeriod(lastPeriod)
            }
            override fun currentTime(): Pair<Int, Int> = hour to minute
            override fun currentYear(): Int = year
        }
    }
}
