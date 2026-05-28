package io.pocketdj.app.radio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherForecastTest {

    private fun makeInfo(
        isToday: Boolean,
        precipMm: Float,
        condition: String = "晴れ",
        maxTemp: Float = 24f,
        minTemp: Float = 14f,
    ) = WeatherForecastInfo(
        cityName = "京都",
        regionName = "近畿",
        conditionLabel = condition,
        tempMaxCelsius = maxTemp,
        tempMinCelsius = minTemp,
        precipitationMm = precipMm,
        isToday = isToday,
    )

    @Test
    fun `toScriptText today contains region and today label`() {
        val text = makeInfo(isToday = true, precipMm = 0f).toScriptText()
        assertTrue(text.contains("近畿"))
        assertTrue(text.contains("今日"))
        assertFalse(text.contains("明日"))
    }

    @Test
    fun `toScriptText tomorrow contains tomorrow label`() {
        val text = makeInfo(isToday = false, precipMm = 0f).toScriptText()
        assertTrue(text.contains("明日"))
        assertFalse(text.contains("今日"))
    }

    @Test
    fun `toScriptText contains city and temperature`() {
        val text = makeInfo(isToday = true, precipMm = 0f, maxTemp = 24f, minTemp = 14f).toScriptText()
        assertTrue(text.contains("京都"))
        assertTrue(text.contains("24"))
        assertTrue(text.contains("14"))
    }

    @Test
    fun `toScriptText with rain adds umbrella message`() {
        val text = makeInfo(isToday = true, precipMm = 5f).toScriptText()
        assertTrue(text.contains("傘"))
    }

    @Test
    fun `toScriptText without rain has no umbrella message`() {
        val text = makeInfo(isToday = true, precipMm = 0f).toScriptText()
        assertFalse(text.contains("傘"))
    }

    @Test
    fun `toScriptText borderline precipitation under 1mm has no umbrella`() {
        val text = makeInfo(isToday = true, precipMm = 0.9f).toScriptText()
        assertFalse(text.contains("傘"))
    }

    @Test
    fun `toScriptText borderline precipitation exactly 1mm has umbrella`() {
        val text = makeInfo(isToday = true, precipMm = 1.0f).toScriptText()
        assertTrue(text.contains("傘"))
    }
}
