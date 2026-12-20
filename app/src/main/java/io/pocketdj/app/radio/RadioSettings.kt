package io.pocketdj.app.radio

enum class TimePeriod { MORNING, NOON, EVENING, NIGHT }

const val FREE_TALK_INTERVAL_MIN = 5
const val FREE_TALK_INTERVAL_MAX = 120

const val GREETING_MAX_LENGTH = 30
const val STATION_ID_MAX_LENGTH = 50
const val STATION_ID_MAX_ITEMS = 10

val DEFAULT_STATION_ID_TEXTS = listOf(
    "ここは無限ラジオ、あなただけの音楽ステーションです。",
    "無限ラジオをお聴きいただき、ありがとうございます。",
    "この音楽はあなたのためにお届けしています。無限ラジオでした。",
    "無限ラジオ、あなたの毎日に音楽を。",
    "引き続き無限ラジオでお楽しみください。",
)

data class RadioSettings(
    val radioFeaturesEnabled: Boolean = true,
    val timeCallEnabled: Boolean = true,
    val timeCallIntervalMinutes: Int = 30,
    val greetingEnabled: Boolean = true,
    val morningHour: Int = 6,
    val noonHour: Int = 12,
    val eveningHour: Int = 18,
    val nightHour: Int = 22,
    val morningGreeting: String = "おはようございます。目は覚めてますか？",
    val noonGreeting: String = "お昼になりました。今日のお昼ごはんは何を食べますか？",
    val eveningGreeting: String = "夕方の時間です。今日もお疲れさまでした。",
    val nightGreeting: String = "夜も深まってきましたね。この後も音楽をお楽しみください。",
    val stationIdEnabled: Boolean = true,
    val stationIdIntervalSongs: Int = 5,
    val stationIdTexts: List<String> = DEFAULT_STATION_ID_TEXTS,
    val featureHourEnabled: Boolean = true,
    val featureHourIntervalSongs: Int = 10,
    val anniversaryTalkEnabled: Boolean = true,
    val freeTalkEnabled: Boolean = false,
    val freeTalkIntervalMinutes: Int = 30,
    val freeTalkBgmEnabled: Boolean = true,
    val weatherLocationKey: String = "tokyo",
    val weatherForecastEnabled: Boolean = false,
    val newsEnabled: Boolean = false,
    val newsMorningEnabled: Boolean = true,
    val newsNoonEnabled: Boolean = true,
    val newsEveningEnabled: Boolean = true,
    val newsNightEnabled: Boolean = true,
    val ttsSpeechRate: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    val ttsVolume: Float = 1.0f,
    val discoveryEnabled: Boolean = false,
    val discoveryPlaylistUri: String? = null,
    val discoveryFrequency: Int = 2,
) {
    fun periodOf(hour: Int): TimePeriod = when {
        hour >= nightHour || hour < morningHour -> TimePeriod.NIGHT
        hour < noonHour    -> TimePeriod.MORNING
        hour < eveningHour -> TimePeriod.NOON
        else               -> TimePeriod.EVENING
    }
}
