package io.pocketdj.app.radio

enum class TimePeriod { MORNING, NOON, EVENING, NIGHT }

data class RadioSettings(
    val timeCallEnabled: Boolean = true,
    val timeCallIntervalMinutes: Int = 30,
    val greetingEnabled: Boolean = true,
    val morningHour: Int = 6,
    val noonHour: Int = 12,
    val eveningHour: Int = 18,
    val nightHour: Int = 22,
) {
    fun periodOf(hour: Int): TimePeriod = when {
        hour >= nightHour || hour < morningHour -> TimePeriod.NIGHT
        hour < noonHour    -> TimePeriod.MORNING
        hour < eveningHour -> TimePeriod.NOON
        else               -> TimePeriod.EVENING
    }
}
