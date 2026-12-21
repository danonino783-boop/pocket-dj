package io.pocketdj.app.radio

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val PREFS_NAME = "radio_settings"
private const val KEY_TIME_CALL_ENABLED = "time_call_enabled"
private const val KEY_TIME_CALL_INTERVAL = "time_call_interval"
private const val KEY_GREETING_ENABLED = "greeting_enabled"
private const val KEY_MORNING_HOUR = "morning_hour"
private const val KEY_NOON_HOUR = "noon_hour"
private const val KEY_EVENING_HOUR = "evening_hour"
private const val KEY_NIGHT_HOUR = "night_hour"
private const val KEY_MORNING_GREETING = "morning_greeting"
private const val KEY_NOON_GREETING = "noon_greeting"
private const val KEY_EVENING_GREETING = "evening_greeting"
private const val KEY_NIGHT_GREETING = "night_greeting"
private const val KEY_STATION_ID_ENABLED = "station_id_enabled"
private const val KEY_STATION_ID_INTERVAL = "station_id_interval"
private const val KEY_STATION_ID_TEXTS = "station_id_texts"
private const val KEY_FEATURE_HOUR_ENABLED = "feature_hour_enabled"
private const val KEY_FEATURE_HOUR_INTERVAL = "feature_hour_interval"
private const val KEY_ANNIVERSARY_TALK_ENABLED = "anniversary_talk_enabled"
private const val KEY_FREE_TALK_ENABLED    = "free_talk_enabled"
private const val KEY_FREE_TALK_FREQUENCY  = "free_talk_frequency"
private const val KEY_FREE_TALK_BGM_ENABLED = "free_talk_bgm_enabled"
private const val KEY_WEATHER_LOCATION           = "weather_location"
private const val KEY_WEATHER_FORECAST_ENABLED   = "weather_forecast_enabled"
private const val KEY_TTS_SPEECH_RATE = "tts_speech_rate"
private const val KEY_TTS_PITCH       = "tts_pitch"
private const val KEY_TTS_VOLUME      = "tts_volume"
private const val KEY_NEWS_ENABLED          = "news_enabled"
private const val KEY_NEWS_MORNING_ENABLED  = "news_morning_enabled"
private const val KEY_NEWS_NOON_ENABLED     = "news_noon_enabled"
private const val KEY_NEWS_EVENING_ENABLED  = "news_evening_enabled"
private const val KEY_NEWS_NIGHT_ENABLED    = "news_night_enabled"
private const val KEY_NEWS_CATEGORIES       = "news_categories"
private const val KEY_NEWS_INCLUDE_KEYWORDS = "news_include_keywords"
private const val KEY_NEWS_EXCLUDE_KEYWORDS = "news_exclude_keywords"
private const val KEY_RADIO_FEATURES_ENABLED = "radio_features_enabled"
private const val KEY_DISCOVERY_ENABLED      = "discovery_enabled"
private const val KEY_DISCOVERY_MAIN_PLAYLIST_URI = "discovery_main_playlist_uri"
private const val KEY_DISCOVERY_PLAYLIST_URI = "discovery_playlist_uri"
private const val KEY_DISCOVERY_FREQUENCY    = "discovery_frequency"
private const val KEY_DJ_PERSONALITY = "dj_personality"
private const val KEY_AUDIO_DUCKING_ENABLED = "audio_ducking_enabled"
private const val KEY_REMINDERS = "station_reminders"
private const val KEY_CLOUD_LLM_ENABLED = "cloud_llm_enabled"
private const val KEY_CLOUD_LLM_MODEL = "cloud_llm_model"
private const val KEY_KOKORO_TTS_ENABLED = "kokoro_tts_enabled"
private const val KEY_KOKORO_SPEAKER_ID = "kokoro_speaker_id"
private const val KEY_KOKORO_WARMTH_ENABLED = "kokoro_warmth_enabled"

class RadioSettingsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settingsFlow = MutableStateFlow(load())
    val settingsFlow: StateFlow<RadioSettings> = _settingsFlow.asStateFlow()

    val settings: RadioSettings get() = _settingsFlow.value

    fun update(settings: RadioSettings) {
        prefs.edit()
            .putBoolean(KEY_RADIO_FEATURES_ENABLED, settings.radioFeaturesEnabled)
            .putBoolean(KEY_TIME_CALL_ENABLED, settings.timeCallEnabled)
            .putInt(KEY_TIME_CALL_INTERVAL, settings.timeCallIntervalMinutes)
            .putBoolean(KEY_GREETING_ENABLED, settings.greetingEnabled)
            .putInt(KEY_MORNING_HOUR, settings.morningHour)
            .putInt(KEY_NOON_HOUR, settings.noonHour)
            .putInt(KEY_EVENING_HOUR, settings.eveningHour)
            .putInt(KEY_NIGHT_HOUR, settings.nightHour)
            .putString(KEY_MORNING_GREETING, settings.morningGreeting)
            .putString(KEY_NOON_GREETING, settings.noonGreeting)
            .putString(KEY_EVENING_GREETING, settings.eveningGreeting)
            .putString(KEY_NIGHT_GREETING, settings.nightGreeting)
            .putBoolean(KEY_STATION_ID_ENABLED, settings.stationIdEnabled)
            .putInt(KEY_STATION_ID_INTERVAL, settings.stationIdIntervalSongs)
            .putString(KEY_STATION_ID_TEXTS, settings.stationIdTexts.joinToString("\n"))
            .putBoolean(KEY_FEATURE_HOUR_ENABLED, settings.featureHourEnabled)
            .putInt(KEY_FEATURE_HOUR_INTERVAL, settings.featureHourIntervalSongs)
            .putBoolean(KEY_ANNIVERSARY_TALK_ENABLED, settings.anniversaryTalkEnabled)
            .putBoolean(KEY_FREE_TALK_ENABLED, settings.freeTalkEnabled)
            .putInt(KEY_FREE_TALK_FREQUENCY, settings.freeTalkIntervalMinutes)
            .putBoolean(KEY_FREE_TALK_BGM_ENABLED, settings.freeTalkBgmEnabled)
            .putString(KEY_WEATHER_LOCATION, settings.weatherLocationKey)
            .putBoolean(KEY_WEATHER_FORECAST_ENABLED, settings.weatherForecastEnabled)
            .putFloat(KEY_TTS_SPEECH_RATE, settings.ttsSpeechRate)
            .putFloat(KEY_TTS_PITCH,       settings.ttsPitch)
            .putFloat(KEY_TTS_VOLUME,      settings.ttsVolume)
            .putBoolean(KEY_NEWS_ENABLED,         settings.newsEnabled)
            .putBoolean(KEY_NEWS_MORNING_ENABLED, settings.newsMorningEnabled)
            .putBoolean(KEY_NEWS_NOON_ENABLED,    settings.newsNoonEnabled)
            .putBoolean(KEY_NEWS_EVENING_ENABLED, settings.newsEveningEnabled)
            .putBoolean(KEY_NEWS_NIGHT_ENABLED,   settings.newsNightEnabled)
            .putString(KEY_NEWS_CATEGORIES,       settings.newsCategories.joinToString(","))
            .putString(KEY_NEWS_INCLUDE_KEYWORDS, settings.newsIncludeKeywords)
            .putString(KEY_NEWS_EXCLUDE_KEYWORDS, settings.newsExcludeKeywords)
            .putBoolean(KEY_DISCOVERY_ENABLED,      settings.discoveryEnabled)
            .putString(KEY_DISCOVERY_PLAYLIST_URI,  settings.discoveryPlaylistUri)
            .putString(KEY_DISCOVERY_MAIN_PLAYLIST_URI, settings.discoveryMainPlaylistUri)
            .putInt(KEY_DISCOVERY_FREQUENCY,        settings.discoveryFrequency)
            .putString(KEY_DJ_PERSONALITY, settings.djPersonality.name)
            .putBoolean(KEY_AUDIO_DUCKING_ENABLED, settings.audioDuckingEnabled)
            .putString(
                KEY_REMINDERS,
                settings.reminders.joinToString("\n") { "${it.hour}|${it.minute}|${it.message.replace("\n", " ")}" }
            )
            .putBoolean(KEY_CLOUD_LLM_ENABLED, settings.cloudLlmEnabled)
            .putString(KEY_CLOUD_LLM_MODEL, settings.cloudLlmModel)
            .putBoolean(KEY_KOKORO_TTS_ENABLED, settings.kokoroTtsEnabled)
            .putInt(KEY_KOKORO_SPEAKER_ID, settings.kokoroSpeakerId)
            .putBoolean(KEY_KOKORO_WARMTH_ENABLED, settings.kokoroWarmthEnabled)
            .apply()
        _settingsFlow.value = settings
    }

    private fun load(): RadioSettings {
        val defaults = RadioSettings()
        val stationIdTextsRaw = prefs.getString(KEY_STATION_ID_TEXTS, null)
        val stationIdTexts = stationIdTextsRaw
            ?.split("\n")
            ?.filter { it.isNotBlank() }
            ?.map { it.replace("無限ラジオ", "Pocket DJ") }
            ?.takeIf { it.isNotEmpty() }
            ?: defaults.stationIdTexts
        val newsCategories = prefs.getString(KEY_NEWS_CATEGORIES, null)
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it in NhkNewsRepository.CATEGORY_FEEDS }
            ?.toSet()
            ?.takeIf { it.isNotEmpty() }
            ?: defaults.newsCategories
        return RadioSettings(
            radioFeaturesEnabled = prefs.getBoolean(KEY_RADIO_FEATURES_ENABLED, true),
            timeCallEnabled = prefs.getBoolean(KEY_TIME_CALL_ENABLED, true),
            timeCallIntervalMinutes = prefs.getInt(KEY_TIME_CALL_INTERVAL, 30),
            greetingEnabled = prefs.getBoolean(KEY_GREETING_ENABLED, true),
            morningHour = prefs.getInt(KEY_MORNING_HOUR, 6),
            noonHour = prefs.getInt(KEY_NOON_HOUR, 12),
            eveningHour = prefs.getInt(KEY_EVENING_HOUR, 18),
            nightHour = prefs.getInt(KEY_NIGHT_HOUR, 22),
            morningGreeting = prefs.getString(KEY_MORNING_GREETING, defaults.morningGreeting)!!,
            noonGreeting = prefs.getString(KEY_NOON_GREETING, defaults.noonGreeting)!!,
            eveningGreeting = prefs.getString(KEY_EVENING_GREETING, defaults.eveningGreeting)!!,
            nightGreeting = prefs.getString(KEY_NIGHT_GREETING, defaults.nightGreeting)!!,
            stationIdEnabled = prefs.getBoolean(KEY_STATION_ID_ENABLED, true),
            stationIdIntervalSongs = prefs.getInt(KEY_STATION_ID_INTERVAL, defaults.stationIdIntervalSongs),
            stationIdTexts = stationIdTexts,
            featureHourEnabled = prefs.getBoolean(KEY_FEATURE_HOUR_ENABLED, true),
            featureHourIntervalSongs = prefs.getInt(KEY_FEATURE_HOUR_INTERVAL, defaults.featureHourIntervalSongs),
            anniversaryTalkEnabled = prefs.getBoolean(KEY_ANNIVERSARY_TALK_ENABLED, true),
            freeTalkEnabled = prefs.getBoolean(KEY_FREE_TALK_ENABLED, false),
            freeTalkIntervalMinutes = run {
                val raw = prefs.all[KEY_FREE_TALK_FREQUENCY]
                when {
                    raw is Int && raw > 0 -> raw
                    raw is String -> when (raw) { "LOW" -> 60; "HIGH" -> 5; else -> 30 }
                    else -> 30
                }
            },
            freeTalkBgmEnabled = prefs.getBoolean(KEY_FREE_TALK_BGM_ENABLED, true),
            weatherLocationKey = prefs.getString(KEY_WEATHER_LOCATION, "agua_prieta") ?: "agua_prieta",
            weatherForecastEnabled = prefs.getBoolean(KEY_WEATHER_FORECAST_ENABLED, false),
            ttsSpeechRate = prefs.getFloat(KEY_TTS_SPEECH_RATE, 1.0f),
            ttsPitch      = prefs.getFloat(KEY_TTS_PITCH,       1.0f),
            ttsVolume     = prefs.getFloat(KEY_TTS_VOLUME,      1.0f),
            newsEnabled         = prefs.getBoolean(KEY_NEWS_ENABLED,         false),
            newsMorningEnabled  = prefs.getBoolean(KEY_NEWS_MORNING_ENABLED, true),
            newsNoonEnabled     = prefs.getBoolean(KEY_NEWS_NOON_ENABLED,    true),
            newsEveningEnabled  = prefs.getBoolean(KEY_NEWS_EVENING_ENABLED, true),
            newsNightEnabled    = prefs.getBoolean(KEY_NEWS_NIGHT_ENABLED,   true),
            newsCategories      = newsCategories,
            newsIncludeKeywords = prefs.getString(KEY_NEWS_INCLUDE_KEYWORDS, defaults.newsIncludeKeywords) ?: defaults.newsIncludeKeywords,
            newsExcludeKeywords = prefs.getString(KEY_NEWS_EXCLUDE_KEYWORDS, defaults.newsExcludeKeywords) ?: defaults.newsExcludeKeywords,
            discoveryEnabled     = prefs.getBoolean(KEY_DISCOVERY_ENABLED,      defaults.discoveryEnabled),
            discoveryPlaylistUri = prefs.getString(KEY_DISCOVERY_PLAYLIST_URI,  defaults.discoveryPlaylistUri),
            discoveryMainPlaylistUri = prefs.getString(KEY_DISCOVERY_MAIN_PLAYLIST_URI, defaults.discoveryMainPlaylistUri),
            discoveryFrequency   = prefs.getInt(KEY_DISCOVERY_FREQUENCY,        defaults.discoveryFrequency),
            djPersonality = runCatching {
                DjPersonality.valueOf(prefs.getString(KEY_DJ_PERSONALITY, null) ?: "")
            }.getOrDefault(defaults.djPersonality),
            audioDuckingEnabled = prefs.getBoolean(KEY_AUDIO_DUCKING_ENABLED, defaults.audioDuckingEnabled),
            reminders = prefs.getString(KEY_REMINDERS, null)
                ?.split("\n")
                ?.mapNotNull { line ->
                    val parts = line.split("|", limit = 3)
                    if (parts.size == 3) {
                        val h = parts[0].toIntOrNull()
                        val m = parts[1].toIntOrNull()
                        val msg = parts[2].trim()
                        if (h != null && m != null && msg.isNotEmpty()) StationReminder(h, m, msg) else null
                    } else null
                } ?: emptyList(),
        
        cloudLlmEnabled = prefs.getBoolean(KEY_CLOUD_LLM_ENABLED, defaults.cloudLlmEnabled),
        cloudLlmModel = run {
             val saved = prefs.getString(KEY_CLOUD_LLM_MODEL, defaults.cloudLlmModel)
             val valid = io.pocketdj.app.llm.GeminiCloudClient.MODEL_OPTIONS.map { it.first }.toSet()
             if (saved in valid) saved!! else defaults.cloudLlmModel
         },

        kokoroTtsEnabled = prefs.getBoolean(KEY_KOKORO_TTS_ENABLED, defaults.kokoroTtsEnabled),
            kokoroSpeakerId = prefs.getInt(KEY_KOKORO_SPEAKER_ID, defaults.kokoroSpeakerId),
            kokoroWarmthEnabled = prefs.getBoolean(KEY_KOKORO_WARMTH_ENABLED, defaults.kokoroWarmthEnabled),

        )
    }
}