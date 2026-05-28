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
    fun `toRegionScriptText today contains region and today label`() {
        val text = listOf(makeInfo(isToday = true, precipMm = 0f)).toRegionScriptText()
        assertTrue(text.contains("近畿"))
        assertTrue(text.contains("今日"))
        assertFalse(text.contains("明日"))
    }

    @Test
    fun `toRegionScriptText tomorrow contains tomorrow label`() {
        val text = listOf(makeInfo(isToday = false, precipMm = 0f)).toRegionScriptText()
        assertTrue(text.contains("明日"))
        assertFalse(text.contains("今日"))
    }

    @Test
    fun `toRegionScriptText contains city and temperature`() {
        val text = listOf(makeInfo(isToday = true, precipMm = 0f, maxTemp = 24f, minTemp = 14f)).toRegionScriptText()
        assertTrue(text.contains("京都"))
        assertTrue(text.contains("24"))
        assertTrue(text.contains("14"))
    }

    @Test
    fun `toRegionScriptText with rain adds umbrella message`() {
        val text = listOf(makeInfo(isToday = true, precipMm = 5f)).toRegionScriptText()
        assertTrue(text.contains("傘"))
    }

    @Test
    fun `toRegionScriptText without rain has no umbrella message`() {
        val text = listOf(makeInfo(isToday = true, precipMm = 0f)).toRegionScriptText()
        assertFalse(text.contains("傘"))
    }

    @Test
    fun `toRegionScriptText borderline precipitation under 1mm has no umbrella`() {
        val text = listOf(makeInfo(isToday = true, precipMm = 0.9f)).toRegionScriptText()
        assertFalse(text.contains("傘"))
    }

    @Test
    fun `toRegionScriptText borderline precipitation exactly 1mm has umbrella`() {
        val text = listOf(makeInfo(isToday = true, precipMm = 1.0f)).toRegionScriptText()
        assertTrue(text.contains("傘"))
    }

    @Test
    fun `toRegionScriptText multiple cities all listed`() {
        val cities = listOf(
            makeInfo(isToday = true, precipMm = 0f).copy(cityName = "大津", regionName = "近畿"),
            makeInfo(isToday = true, precipMm = 0f).copy(cityName = "京都", regionName = "近畿"),
            makeInfo(isToday = true, precipMm = 0f).copy(cityName = "大阪", regionName = "近畿"),
        )
        val text = cities.toRegionScriptText()
        assertTrue(text.contains("大津"))
        assertTrue(text.contains("京都"))
        assertTrue(text.contains("大阪"))
    }

    @Test
    fun `toRegionScriptText umbrella if any city has rain`() {
        val cities = listOf(
            makeInfo(isToday = true, precipMm = 0f),
            makeInfo(isToday = true, precipMm = 3f).copy(cityName = "大阪"),
        )
        assertTrue(cities.toRegionScriptText().contains("傘"))
    }

    @Test
    fun `toRegionScriptText empty list returns empty string`() {
        assertTrue(emptyList<WeatherForecastInfo>().toRegionScriptText().isEmpty())
    }
}
