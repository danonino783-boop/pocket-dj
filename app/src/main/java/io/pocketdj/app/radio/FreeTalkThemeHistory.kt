package io.pocketdj.app.radio

import android.content.Context
import android.content.SharedPreferences

private const val PREFS_NAME = "free_talk_theme_history"
private const val KEY_DATE = "date"
private const val KEY_USED_THEMES = "used_themes"
private const val KEY_USED_MUSIC_RADIO_ANGLES = "used_music_radio_angles"
private const val KEY_USED_DAILY_LIFE_ANGLES = "used_daily_life_angles"
private const val KEY_USED_SEASON_ANGLES = "used_season_angles"
private const val KEY_USED_FOOD_ANGLES = "used_food_angles"
private const val KEY_USED_GENRE_ANGLES = "used_genre_angles"
private const val KEY_USED_HABIT_ANGLES = "used_habit_angles"
private const val KEY_USED_SOCIAL_OBS_ANGLES = "used_social_obs_angles"
private const val KEY_USED_PLAYLIST_CURATION_ANGLES = "used_playlist_curation_angles"
private const val KEY_USED_MUSIC_MEMORY_ANGLES = "used_music_memory_angles"
private const val KEY_USED_SOLAR_TERMS_ANGLES = "used_solar_terms_angles"
private const val KEY_USED_WEATHER_MOOD_ANGLES = "used_weather_mood_angles"
private const val KEY_TALK_SNIPPET_HISTORY = "talk_snippet_history"  // 改行区切り最大3件・日次リセット対象外

class FreeTalkThemeHistory(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun todayString(): String {
        val cal = java.util.Calendar.getInstance()
        return "${cal.get(java.util.Calendar.YEAR)}-${cal.get(java.util.Calendar.DAY_OF_YEAR)}"
    }

    private fun currentMonth(): Int =
        java.util.Calendar.getInstance().get(java.util.Calendar.MONTH) + 1

    private fun resetIfNewDay() {
        val today = todayString()
        if (prefs.getString(KEY_DATE, null) != today) {
            prefs.edit()
                .putString(KEY_DATE, today)
                .remove(KEY_USED_THEMES)
                .remove(KEY_USED_MUSIC_RADIO_ANGLES)
                .remove(KEY_USED_DAILY_LIFE_ANGLES)
                .remove(KEY_USED_SEASON_ANGLES)
                .remove(KEY_USED_FOOD_ANGLES)
                .remove(KEY_USED_GENRE_ANGLES)
                .remove(KEY_USED_HABIT_ANGLES)
                .remove(KEY_USED_SOCIAL_OBS_ANGLES)
                .remove(KEY_USED_PLAYLIST_CURATION_ANGLES)
                .remove(KEY_USED_MUSIC_MEMORY_ANGLES)
                .remove(KEY_USED_SOLAR_TERMS_ANGLES)
                .remove(KEY_USED_WEATHER_MOOD_ANGLES)
                .apply()
        }
    }

    private fun loadSet(key: String): MutableSet<String> =
        prefs.getStringSet(key, null)?.toMutableSet() ?: mutableSetOf()

    fun getAvailableThemes(): List<FreeTalkTheme> {
        resetIfNewDay()
        val used = loadSet(KEY_USED_THEMES)
        val allThemes = FreeTalkTheme.values().toList()
        val available = allThemes.filter { it.name !in used }
        return available.ifEmpty {
            prefs.edit().remove(KEY_USED_THEMES).apply()
            allThemes
        }
    }

    fun getAvailableAngles(theme: FreeTalkTheme): List<String> {
        val month = currentMonth()
        val (allAngles, key) = when (theme) {
            FreeTalkTheme.MUSIC_RADIO -> MUSIC_RADIO_ANGLES to KEY_USED_MUSIC_RADIO_ANGLES
            FreeTalkTheme.DAILY_LIFE  -> DAILY_LIFE_ANGLES  to KEY_USED_DAILY_LIFE_ANGLES
            FreeTalkTheme.SEASON      -> seasonAngles(month) to KEY_USED_SEASON_ANGLES
            FreeTalkTheme.FOOD        -> foodAngles(month)   to KEY_USED_FOOD_ANGLES
            FreeTalkTheme.GENRE              -> GENRE_ANGLES              to KEY_USED_GENRE_ANGLES
            FreeTalkTheme.HABIT              -> HABIT_ANGLES              to KEY_USED_HABIT_ANGLES
            FreeTalkTheme.SOCIAL_OBSERVATION -> SOCIAL_OBSERVATION_ANGLES to KEY_USED_SOCIAL_OBS_ANGLES
            FreeTalkTheme.PLAYLIST_CURATION  -> PLAYLIST_CURATION_ANGLES  to KEY_USED_PLAYLIST_CURATION_ANGLES
            FreeTalkTheme.MUSIC_MEMORY       -> MUSIC_MEMORY_ANGLES       to KEY_USED_MUSIC_MEMORY_ANGLES
            FreeTalkTheme.SOLAR_TERMS        -> solarTermsAngles(month)   to KEY_USED_SOLAR_TERMS_ANGLES
            FreeTalkTheme.WEATHER_MOOD       -> WEATHER_MOOD_ANGLES       to KEY_USED_WEATHER_MOOD_ANGLES
            else -> return emptyList()
        }
        val used = loadSet(key)
        val available = allAngles.filter { it !in used }
        return available.ifEmpty {
            prefs.edit().remove(key).apply()
            allAngles
        }
    }

    fun getLastTalkSnippets(): List<String> {
        val raw = prefs.getString(KEY_TALK_SNIPPET_HISTORY, null) ?: return emptyList()
        return raw.split("\n").filter { it.isNotBlank() }
    }

    fun recordTheme(themeNameOrLabel: String, angle: String?, textSnippet: String? = null) {
        // ラベル ("最近かけたアーティストの話") でも enum 名 ("ARTIST") でも受け付け、内部は enum 名で統一
        val enumName = FreeTalkTheme.entries.find {
            it.name == themeNameOrLabel || it.label == themeNameOrLabel
        }?.name ?: themeNameOrLabel
        val used = loadSet(KEY_USED_THEMES).also { it.add(enumName) }
        val edit = prefs.edit().putStringSet(KEY_USED_THEMES, used)
        if (angle != null) {
            val theme = FreeTalkTheme.entries.find { it.name == enumName }
            val angleKey = when (theme) {
                FreeTalkTheme.MUSIC_RADIO -> KEY_USED_MUSIC_RADIO_ANGLES
                FreeTalkTheme.DAILY_LIFE  -> KEY_USED_DAILY_LIFE_ANGLES
                FreeTalkTheme.SEASON      -> KEY_USED_SEASON_ANGLES
                FreeTalkTheme.FOOD        -> KEY_USED_FOOD_ANGLES
                FreeTalkTheme.GENRE              -> KEY_USED_GENRE_ANGLES
                FreeTalkTheme.HABIT              -> KEY_USED_HABIT_ANGLES
                FreeTalkTheme.SOCIAL_OBSERVATION -> KEY_USED_SOCIAL_OBS_ANGLES
                FreeTalkTheme.PLAYLIST_CURATION  -> KEY_USED_PLAYLIST_CURATION_ANGLES
                FreeTalkTheme.MUSIC_MEMORY       -> KEY_USED_MUSIC_MEMORY_ANGLES
                FreeTalkTheme.SOLAR_TERMS        -> KEY_USED_SOLAR_TERMS_ANGLES
                FreeTalkTheme.WEATHER_MOOD       -> KEY_USED_WEATHER_MOOD_ANGLES
                else -> null
            }
            if (angleKey != null) {
                val usedAngles = loadSet(angleKey).also { it.add(angle) }
                edit.putStringSet(angleKey, usedAngles)
            }
        }
        if (textSnippet != null) {
            val existing = getLastTalkSnippets()
            val newHistory = (listOf(textSnippet.take(50)) + existing).take(3)
            edit.putString(KEY_TALK_SNIPPET_HISTORY, newHistory.joinToString("\n"))
        }
        edit.apply()
    }
}
