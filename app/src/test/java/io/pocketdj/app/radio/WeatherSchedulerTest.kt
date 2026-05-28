package io.pocketdj.app.radio

import android.content.Context
import android.content.SharedPreferences
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class WeatherSchedulerTest {

    private lateinit var prefs: SharedPreferences
    private lateinit var editor: SharedPreferences.Editor
    private lateinit var context: Context
    private lateinit var scheduler: WeatherScheduler

    @Before
    fun setUp() {
        editor = mockk(relaxed = true)
        prefs = mockk()
        every { prefs.edit() } returns editor
        every { prefs.all } returns emptyMap()
        every { prefs.getBoolean(any(), any()) } returns false
        context = mockk()
        every { context.getSharedPreferences(any(), any()) } returns prefs
        scheduler = WeatherScheduler(context)
    }

    @Test
    fun `currentSlot returns TODAY in morning hours`() {
        assertEquals(WeatherSlot.TODAY, scheduler.currentSlot(6))
        assertEquals(WeatherSlot.TODAY, scheduler.currentSlot(9))
        assertEquals(WeatherSlot.TODAY, scheduler.currentSlot(11))
    }

    @Test
    fun `currentSlot returns null in afternoon gap`() {
        assertNull(scheduler.currentSlot(12))
        assertNull(scheduler.currentSlot(15))
        assertNull(scheduler.currentSlot(17))
    }

    @Test
    fun `currentSlot returns TOMORROW in evening hours`() {
        assertEquals(WeatherSlot.TOMORROW, scheduler.currentSlot(18))
        assertEquals(WeatherSlot.TOMORROW, scheduler.currentSlot(21))
        assertEquals(WeatherSlot.TOMORROW, scheduler.currentSlot(23))
    }

    @Test
    fun `currentSlot returns null in early morning`() {
        assertNull(scheduler.currentSlot(0))
        assertNull(scheduler.currentSlot(3))
        assertNull(scheduler.currentSlot(5))
    }

    @Test
    fun `shouldInsert returns null when feature is disabled`() {
        val settings = RadioSettings(weatherForecastEnabled = false)
        assertNull(scheduler.shouldInsert(settings, hour = 9))
    }

    @Test
    fun `shouldInsert returns null when slot is null`() {
        val settings = RadioSettings(weatherForecastEnabled = true)
        assertNull(scheduler.shouldInsert(settings, hour = 14))
    }

    @Test
    fun `shouldInsert returns null when slot is already done`() {
        val today = SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date())
        every { prefs.getBoolean("${today}_TODAY", false) } returns true
        val settings = RadioSettings(weatherForecastEnabled = true)
        assertNull(scheduler.shouldInsert(settings, hour = 9))
    }

    @Test
    fun `shouldInsert returns slot when eligible`() {
        val settings = RadioSettings(weatherForecastEnabled = true)
        val result = scheduler.shouldInsert(settings, hour = 9)
        assertNotNull(result)
        assertEquals(WeatherSlot.TODAY, result)
    }

    @Test
    fun `markDone prevents reinsert`() {
        val today = SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date())
        val settings = RadioSettings(weatherForecastEnabled = true)

        every { prefs.getBoolean("${today}_TODAY", false) } returns false
        assertNotNull(scheduler.shouldInsert(settings, hour = 9))

        every { prefs.getBoolean("${today}_TODAY", false) } returns true
        assertNull(scheduler.shouldInsert(settings, hour = 9))
    }
}
