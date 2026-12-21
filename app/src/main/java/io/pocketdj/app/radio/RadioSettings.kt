package io.pocketdj.app.radio

enum class TimePeriod { MORNING, NOON, EVENING, NIGHT }

enum class DjPersonality(val label: String, val promptStyle: String) {
    NEUTRAL("Clásico", "Usa un tono cálido, natural y cercano, como un locutor de radio FM tradicional."),
    LATE_NIGHT("Nocturno", "Usa un tono pausado, íntimo y relajado, como un programa de radio de madrugada."),
    ENERGETIC("Energético", "Usa un tono alegre, dinámico y entusiasta, como un locutor de programa matutino."),
    CRITIC("Melómano", "Usa un tono de conocedor musical: destaca detalles de producción, época o contexto artístico."),
    SARCASTIC("Sarcástico", "Usa un tono claramente irónico, burlón e ingenioso, con humor ácido ligero y comentarios mordaces sobre la canción, el artista o el oyente, sin groserías."),
}

data class StationReminder(
    val hour: Int,
    val minute: Int,
    val message: String,
)

const val FREE_TALK_INTERVAL_MIN = 5
const val FREE_TALK_INTERVAL_MAX = 120

const val GREETING_MAX_LENGTH = 70
const val STATION_ID_MAX_LENGTH = 90
const val STATION_ID_MAX_ITEMS = 10

val DEFAULT_STATION_ID_TEXTS = listOf(
    "Estás escuchando Pocket DJ, tu estación de música personal.",
    "Gracias por acompañarnos aquí en Pocket DJ.",
    "Esta selección suena especialmente para ti en Pocket DJ.",
    "Pocket DJ, la mejor compañía musical para tu día.",
    "Seguimos en sintonía con más música en Pocket DJ.",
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
    val morningGreeting: String = "Buenos días. ¿Ya despertaste? Empecemos el día con buena música.",
    val noonGreeting: String = "Ya es mediodía. ¿Qué tienes pensado comer hoy?",
    val eveningGreeting: String = "Buenas tardes. Ya va cayendo el día, buen trabajo hoy.",
    val nightGreeting: String = "Buenas noches. Baja un poco el ritmo y disfruta la música.",
    val stationIdEnabled: Boolean = true,
    val stationIdIntervalSongs: Int = 5,
    val stationIdTexts: List<String> = DEFAULT_STATION_ID_TEXTS,
    val featureHourEnabled: Boolean = true,
    val featureHourIntervalSongs: Int = 10,
    val anniversaryTalkEnabled: Boolean = true,
    val freeTalkEnabled: Boolean = false,
    val freeTalkIntervalMinutes: Int = 30,
    val freeTalkBgmEnabled: Boolean = true,
    val weatherLocationKey: String = "agua_prieta",
    val weatherForecastEnabled: Boolean = false,
    val newsEnabled: Boolean = false,
    val newsMorningEnabled: Boolean = true,
    val newsNoonEnabled: Boolean = true,
    val newsEveningEnabled: Boolean = true,
    val newsNightEnabled: Boolean = true,
    val newsCategories: Set<String> = NhkNewsRepository.DEFAULT_CATEGORIES,
    val newsIncludeKeywords: String = "",
    val newsExcludeKeywords: String = NhkNewsRepository.DEFAULT_EXCLUDED_KEYWORDS.joinToString(", "),
    val ttsSpeechRate: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    val ttsVolume: Float = 1.0f,
    val discoveryEnabled: Boolean = false,
    val discoveryPlaylistUri: String? = null,
    val discoveryMainPlaylistUri: String? = null,
    val discoveryFrequency: Int = 2,
    val djPersonality: DjPersonality = DjPersonality.NEUTRAL,
    val audioDuckingEnabled: Boolean = true,
    val reminders: List<StationReminder> = emptyList(),
    val cloudLlmEnabled: Boolean = false,
    val cloudLlmModel: String = "gemini-2.5-flash-lite",
    val kokoroTtsEnabled: Boolean = false,
    val kokoroSpeakerId: Int = 29,
    val kokoroWarmthEnabled: Boolean = true,
) {
    fun periodOf(hour: Int): TimePeriod = when {
        hour >= nightHour || hour < morningHour -> TimePeriod.NIGHT
        hour < noonHour    -> TimePeriod.MORNING
        hour < eveningHour -> TimePeriod.NOON
        else               -> TimePeriod.EVENING
    }
}