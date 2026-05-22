package io.pocketdj.app.radio

enum class TimePeriod { MORNING, NOON, EVENING, NIGHT }

const val GREETING_MAX_LENGTH = 30

data class RadioSettings(
    val timeCallEnabled: Boolean = true,
    val timeCallIntervalMinutes: Int = 30,
    val greetingEnabled: Boolean = true,
    val morningHour: Int = 6,
    val noonHour: Int = 12,
    val eveningHour: Int = 18,
    val nightHour: Int = 22,
    val morningGreeting: String = "おはようございます。",
    val noonGreeting: String = "こんにちは。",
    val eveningGreeting: String = "こんばんは。今日もお疲れさまでした。",
    val nightGreeting: String = "夜も深まってきましたね。",
) {
    fun periodOf(hour: Int): TimePeriod = when {
        hour >= nightHour || hour < morningHour -> TimePeriod.NIGHT
        hour < noonHour    -> TimePeriod.MORNING
        hour < eveningHour -> TimePeriod.NOON
        else               -> TimePeriod.EVENING
    }
}
