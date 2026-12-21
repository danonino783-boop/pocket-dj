package io.pocketdj.app.playback

import android.content.Context
import android.content.IntentFilter
import android.media.AudioManager
import android.util.Log
import io.pocketdj.app.llm.TalkGeneratorService
import io.pocketdj.app.radio.DAILY_LIFE_MORNING_ONLY_SEEDS
import io.pocketdj.app.radio.DAILY_LIFE_NIGHT_ONLY_SEEDS
import io.pocketdj.app.radio.DAILY_LIFE_WEEKDAY_SEEDS
import io.pocketdj.app.radio.FreeTalkScheduler
import io.pocketdj.app.radio.FreeTalkTheme
import io.pocketdj.app.radio.FreeTalkThemeHistory
import io.pocketdj.app.radio.HABIT_WEEKDAY_SEEDS
import io.pocketdj.app.radio.MUSIC_RADIO_WEEKDAY_SEEDS
import io.pocketdj.app.radio.NEWS_OUTRO
import io.pocketdj.app.radio.NewsScheduler
import io.pocketdj.app.radio.PREFECTURE_REGION
import io.pocketdj.app.radio.RadioPerformanceService
import io.pocketdj.app.radio.RadioSettingsStore
import io.pocketdj.app.radio.ItunesChartRepository
import io.pocketdj.app.radio.NhkNewsRepository
import io.pocketdj.app.radio.WeatherRepository
import io.pocketdj.app.radio.WeatherScheduler
import io.pocketdj.app.radio.WeatherSlot
import io.pocketdj.app.radio.getTodaySolarTerm
import io.pocketdj.app.radio.prefectureByKey
import io.pocketdj.app.radio.REGION_CITIES
import io.pocketdj.app.radio.timeOfDayAngles
import io.pocketdj.app.radio.toChartMaterialText
import io.pocketdj.app.radio.toMaterialText
import io.pocketdj.app.radio.toRegionScriptText
import io.pocketdj.app.spotify.SpotifyService
import io.pocketdj.app.spotify.TrackInfo
import io.pocketdj.app.tts.TtsService
import java.util.Calendar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.os.Build

private const val TAG = "PlaybackController"

private const val PAUSE_SETTLE_MS = 400L
private const val SPOTIFY_RETRY_DELAY_MS =10_000L

private const val TTS_SHORT_TIMEOUT_MS = 15_000L
private const val TTS_MEDIUM_TIMEOUT_MS = 30_000L
private const val TTS_LONG_TIMEOUT_MS = 300_000L

const val DJ_TALK_BGM_MIN_CHARS = 40

private val WEATHER_INTROS_COMMON = listOf(
    "A continuación, el reporte del clima.",
    "Es momento de revisar el pronóstico del tiempo.",
)

private val WEATHER_INTROS_TODAY = WEATHER_INTROS_COMMON + listOf("Así estará el clima hoy.")
private val WEATHER_INTROS_TOMORROW = WEATHER_INTROS_COMMON + listOf("Este es el pronóstico para mañana.")

private val WEATHER_OUTROS_TODAY = listOf(
    "Ese fue el reporte del clima. Tómalo en cuenta si vas a salir.",
    "Hasta aquí el pronóstico de hoy.",
    "Cuídate del clima y que tengas un excelente día.",
    "Ahora seguimos con más música.",
)

private const val WEATHER_OUTRO_TOMORROW =
    "Tómalo en cuenta para tus planes de mañana. Seguimos con más música."

private val FREE_TALK_OPENINGS = listOf(
    "Hacemos una pequeña pausa para charlar un momento.",
    "Antes de la siguiente canción, te comparto algo breve.",
    "Entre canciones, tomémonos un minuto para conversar.",
    "Es hora de una pequeña pausa hablada aquí en la radio.",
    "Acompáñame un momento en esta pausa antes de seguir con la música.",
)

private const val FREE_TALK_CLOSING =
    "Bueno, volvemos con la música. Seguimos en sintonía."

@Singleton
class PlaybackController @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val spotifyService: SpotifyService,
    private val talkOrchestrator: TalkOrchestrator,
    private val talkGeneratorService: TalkGeneratorService,
    private val ttsService: TtsService,
    private val radioPerformanceService: RadioPerformanceService,
    private val radioSettingsStore: RadioSettingsStore,
    private val freeTalkThemeHistory: FreeTalkThemeHistory,
    private val freeTalkScheduler: FreeTalkScheduler,
    private val freeTalkBgmPlayer: FreeTalkBgmPlayer,
    private val weatherRepository: WeatherRepository,
    private val itunesChartRepository: ItunesChartRepository,
    private val nhkNewsRepository: NhkNewsRepository,
    private val newsScheduler: NewsScheduler,
    private val weatherScheduler: WeatherScheduler,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    @Volatile private var stoppedByNoisy = false
    @Volatile private var isFirstConnection = false
    @Volatile private var stoppedByUser = false
    @Volatile private var latestSeenTrackUri: String? = null
    @Volatile private var latestTrack: TrackInfo? = null

    private val noisyReceiver = NoisyAudioReceiver {
        stoppedByNoisy = true
        ttsService.stopSpeaking()
    }

    init {
        scope.launch {
            radioSettingsStore.settingsFlow.collect { settings ->
                ttsService.setSpeechRate(settings.ttsSpeechRate)
                ttsService.setPitch(settings.ttsPitch)
                ttsService.setVolume(settings.ttsVolume)
                talkGeneratorService.personality = settings.djPersonality
                talkGeneratorService.updateCloudConfig(
                    enabled = settings.cloudLlmEnabled,
                    model = settings.cloudLlmModel,
                )
            }
        }
        @Suppress("UnspecifiedRegisterReceiverFlag")
        context.registerReceiver(noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
    }

    private var pipelineJob: Job? = null
    private var isStaleModeActive = false

    private var nextFreeTalk: TalkGeneratorService.FreeTalkResult? = null
    private var freeTalkJob: Job? = null

    private var nextNewsScript: List<String>? = null
    private var newsJob: Job? = null

    private var nextWeatherScript: String? = null
    private var weatherJob: Job? = null

    private var sleepTimerJob: Job? = null
    private val _sleepTimerEndMs = MutableStateFlow<Long?>(null)
    val sleepTimerEndMs: StateFlow<Long?> = _sleepTimerEndMs.asStateFlow()
    private val _spotifyStatus = MutableStateFlow("Conectando con Spotify App Remote...")
    val spotifyStatus: StateFlow<String> = _spotifyStatus.asStateFlow()

    private var djEnabled = true
    private var discoverySongCount = 0

    // 0 = normal, 1 = entrando a descubrimiento, 2 = sonando descubrimiento, 3 = regresando a principal
    private var discoveryPhase = 0

    private val jinglePlayer = RadioJinglePlayer()
    // ── Flows ────────────────────────────────────────────────────────────────

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var duckFocusRequest: AudioFocusRequest? = null

    private fun requestDuckFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .build()
            duckFocusRequest = req
            audioManager.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                null,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
            )
        }
    }

    private fun abandonDuckFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            duckFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            duckFocusRequest = null
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(null)
        }
    }
    
    val talkFlow: SharedFlow<Pair<TrackInfo?, String>> = talkOrchestrator.talkFlow
    val cachedTrackKeysFlow: StateFlow<Set<String>> = talkOrchestrator.cachedTrackKeysFlow

    data class TtsPlaybackState(val text: String, val nextTrack: TrackInfo?)
    private val _ttsStateFlow = MutableStateFlow<TtsPlaybackState?>(null)
    val ttsStateFlow: StateFlow<TtsPlaybackState?> = _ttsStateFlow.asStateFlow()

    // ── API pública ──────────────────────────────────────────────────────────

    fun setDjEnabled(enabled: Boolean) {
        djEnabled = enabled
        if (!enabled) {
            freeTalkJob?.cancel()
            newsJob?.cancel()
            weatherJob?.cancel()
            skipCurrentTts()
        }
    }

    fun updateStaleMode(isStale: Boolean) {
        isStaleModeActive = isStale
    }

    suspend fun peekCachedTalk(uri: String, title: String, artist: String): String? =
        talkOrchestrator.peekCachedTalk(uri, title, artist)

    internal fun setNextNewsScriptForTest(items: List<String>) { nextNewsScript = items }

    internal fun setNextWeatherScriptForTest(script: String) { nextWeatherScript = script }

    internal fun setFirstConnectionForTest(value: Boolean) { isFirstConnection = value }

    internal fun setLatestSeenTrackUriForTest(uri: String?) { latestSeenTrackUri = uri }

    // ── Pipeline ─────────────────────────────────────────────────────────────

    fun pauseConnection() {
    pipelineJob?.cancel()
    pipelineJob = null
}

    fun start() {
        if (pipelineJob?.isActive == true) return
        pipelineJob = scope.launch {
            talkOrchestrator.startLlmReadyWatcher()

            while (isActive) {
                try {
                    Log.d(TAG, "Iniciando conexión con Spotify")
                    _spotifyStatus.value = "Conectando con Spotify App Remote..."
                    spotifyService.connect()
                    Log.d(TAG, "Conexión con Spotify completada")
                    isFirstConnection = true
                    _spotifyStatus.value = "App Remote conectado. Pon una canción en Spotify para empezar."
                    coroutineScope {
                        val trackingScope = this
                        launch {
                            spotifyService.connectionLostFlow.first()
                            Log.w(TAG, "Desconexión de Spotify App Remote detectada: reconectando")
                            _spotifyStatus.value = "Conexión perdida con App Remote. Reintentando en 5s..."
                            trackingScope.cancel()
                        }
                        launch {
                            spotifyService.trackFlow.collect { track ->
                                latestSeenTrackUri = track.uri
                                latestTrack = track
                            }
                        }

                        spotifyService.trackFlow.collect { currentTrack ->
                            Log.d(TAG, "Cambio de canción: ${currentTrack.title}")
                            _spotifyStatus.value = "Reproduciendo: ${currentTrack.title}"
                            onTrackEnded(currentTrack)
                            onTrackStarted(currentTrack)
                        }
                    }
                } catch (e: TimeoutCancellationException) {
                    Log.w(TAG, "Tiempo agotado conectando a Spotify: reintentando en 5s")
                    _spotifyStatus.value = "Tiempo agotado conectando a Spotify App Remote (reintentando en 5s)."
                    spotifyService.disconnect()
                    delay(SPOTIFY_RETRY_DELAY_MS)
                } catch (e: CancellationException) {
                    if (!isActive) throw e
                    Log.w(TAG, "Reconexión tras desconexión de Spotify en 5s")
                    _spotifyStatus.value = "Reconectando a Spotify App Remote en 5s..."
                    spotifyService.disconnect()
                    delay(SPOTIFY_RETRY_DELAY_MS)
                } catch (e: Exception) {
                    Log.e(TAG, "Error en el pipeline: reintentando en 5s", e)
                    _spotifyStatus.value = "Error App Remote: ${e.javaClass.simpleName}: ${e.message ?: "sin detalle"}"
                    spotifyService.disconnect()
                    delay(SPOTIFY_RETRY_DELAY_MS)
                }
            }
        }
    }

    fun onTrackStarted(currentTrack: TrackInfo) {
        talkOrchestrator.onTrackStarted(currentTrack)

        if (!djEnabled) return
        val settings = radioSettingsStore.settings
        if (newsScheduler.shouldInsert(settings) != null && nextNewsScript == null) {
            newsJob?.cancel()
            newsJob = scope.launch { generateNextNews() }
        }
        if (weatherScheduler.shouldInsert(settings) != null && nextWeatherScript == null) {
            weatherJob?.cancel()
            weatherJob = scope.launch { generateNextWeatherScript() }
        }
        if (settings.radioFeaturesEnabled && settings.freeTalkEnabled && talkGeneratorService.isReady
            && nextFreeTalk == null && freeTalkScheduler.shouldInsert(settings)) {
            freeTalkJob?.cancel()
            freeTalkJob = scope.launch { generateNextFreeTalk() }
        }
    }

    suspend fun onTrackEnded(startingTrack: TrackInfo) {
        talkOrchestrator.cancelPrefetch()

        if (!spotifyService.isPlaying) {
            Log.d(TAG, "Spotify en pausa: ${startingTrack.title} - omitiendo locución")
            return
        }

        if (!spotifyService.isActiveDevice()) {
            Log.d(TAG, "Reproduciendo en otro dispositivo: omitiendo locución (${startingTrack.title})")
            return
        }

        if (isFirstConnection) {
            isFirstConnection = false
            Log.d(TAG, "Primera conexión: omitiendo TTS (${startingTrack.title})")
            return
        }

        val latest = latestSeenTrackUri
        if (latest != null && startingTrack.uri.isNotBlank() && startingTrack.uri != latest) {
            Log.d(TAG, "Canción omitida: saltando TTS (${startingTrack.title})")
            return
        }

        val ftSettings = radioSettingsStore.settings
        val ft = nextFreeTalk
        var paused = false
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val period = ftSettings.periodOf(hour)

        if (!djEnabled) return

        val discoveryUri = ftSettings.discoveryPlaylistUri
        val mainUri = ftSettings.discoveryMainPlaylistUri
        if (ftSettings.discoveryEnabled && !discoveryUri.isNullOrBlank()) {
            when (discoveryPhase) {
                0 -> {
                    discoverySongCount++
                    if (discoverySongCount >= ftSettings.discoveryFrequency) {
                        discoverySongCount = 0
                        discoveryPhase = 1
                        Log.d(TAG, "Modo descubrimiento activado: $discoveryUri")
                        jinglePlayer.play(JingleType.DISCOVERY)
                        spotifyService.playUri(discoveryUri)
                        return
                    }
                }
                1 -> {
                    // Acaba de arrancar la canción de descubrimiento: la dejamos sonar
                    discoveryPhase = 2
                }
                2 -> {
                    // Terminó la canción de descubrimiento: regresamos a la playlist principal
                    if (!mainUri.isNullOrBlank()) {
                        discoveryPhase = 3
                        Log.d(TAG, "Regresando a playlist principal: $mainUri")
                        spotifyService.playUri(mainUri)
                        return
                    } else {
                        discoveryPhase = 0
                    }
                }
                3 -> {
                    // Acaba de arrancar la playlist principal: volvemos al conteo normal
                    discoveryPhase = 0
                }
            }
        } else {
            discoveryPhase = 0
        }

        // Noticias (prioridad sobre charla libre)
        val newsSlot = newsScheduler.shouldInsert(ftSettings)
        val newsItems = nextNewsScript
        if (newsSlot != null && newsItems != null) {
            nextNewsScript = null
            newsScheduler.markDone(newsSlot)
            Log.d(TAG, "Insertando noticias: slot=${newsSlot.name}, ${newsItems.size} titulares")
            spotifyService.pause()
            delay(PAUSE_SETTLE_MS)
            freeTalkBgmPlayer.fadeIn(period)
            stoppedByUser = false
            val newsUserJob = scope.launch {
                spotifyService.playerStateFlow.filter { it.isPlaying }.first()
                Log.d(TAG, "Usuario reanudó reproducción (noticias): deteniendo TTS")
                stoppedByUser = true
                ttsService.stopSpeaking()
            }
            _ttsStateFlow.value = TtsPlaybackState(text = newsItems.joinToString("\n"), nextTrack = null)
            try {
                jinglePlayer.play(JingleType.NEWS)
                ttsService.speak(newsSlot.intro, timeoutMs = TTS_SHORT_TIMEOUT_MS)
                newsItems.forEach { item ->
                    ttsService.speak(item, timeoutMs = TTS_MEDIUM_TIMEOUT_MS)
                }
                ttsService.speak(NEWS_OUTRO, timeoutMs = TTS_SHORT_TIMEOUT_MS)
            } finally {
                newsUserJob.cancel()
                _ttsStateFlow.value = null
                freeTalkBgmPlayer.fadeOut()
            }
            paused = true
            if (stoppedByUser) return
        }

        // Pronóstico del clima
        if (!paused) {
            val weatherSlot = weatherScheduler.shouldInsert(ftSettings)
            val weatherScript = nextWeatherScript
            if (weatherSlot != null && weatherScript != null) {
                nextWeatherScript = null
                weatherScheduler.markDone(weatherSlot)
                Log.d(TAG, "Insertando clima: slot=${weatherSlot.name}")
                spotifyService.pause()
                delay(PAUSE_SETTLE_MS)
                freeTalkBgmPlayer.fadeIn(period)
                stoppedByUser = false
                val weatherUserJob = scope.launch {
                    spotifyService.playerStateFlow.filter { it.isPlaying }.first()
                    Log.d(TAG, "Usuario reanudó reproducción (clima): deteniendo TTS")
                    stoppedByUser = true
                    ttsService.stopSpeaking()
                }
                _ttsStateFlow.value = TtsPlaybackState(text = weatherScript, nextTrack = null)
                try {
                    jinglePlayer.play(JingleType.WEATHER)
                ttsService.speak(weatherScript, timeoutMs = TTS_MEDIUM_TIMEOUT_MS)
                } finally {
                    weatherUserJob.cancel()
                    _ttsStateFlow.value = null
                    freeTalkBgmPlayer.fadeOut()
                }
                paused = true
                if (stoppedByUser) return
            }
        }

        // Charla libre
        if (!paused && ft != null && freeTalkScheduler.shouldInsert(ftSettings)) {
            nextFreeTalk = null
            Log.d(TAG, "Insertando charla libre: theme=${ft.theme}")
            spotifyService.pause()
            delay(PAUSE_SETTLE_MS)
            if (ftSettings.freeTalkBgmEnabled) freeTalkBgmPlayer.fadeIn(period)
            stoppedByUser = false
            val ftUserJob = scope.launch {
                spotifyService.playerStateFlow.filter { it.isPlaying }.first()
                Log.d(TAG, "Usuario reanudó reproducción (charla libre): deteniendo TTS")
                stoppedByUser = true
                ttsService.stopSpeaking()
            }
            val opening = FREE_TALK_OPENINGS.random()
            val fullFreeTalkText = "$opening\n${ft.text}\n$FREE_TALK_CLOSING"
            _ttsStateFlow.value = TtsPlaybackState(text = fullFreeTalkText, nextTrack = null)
            try {
                val openingCompleted = ttsService.speak(opening, timeoutMs = TTS_SHORT_TIMEOUT_MS)
                if (openingCompleted) {
                    val mainCompleted = ttsService.speak(ft.text, timeoutMs = TTS_LONG_TIMEOUT_MS)
                    Log.d(TAG, "Charla libre completada")
                    if (mainCompleted) {
                        ttsService.speak(FREE_TALK_CLOSING, timeoutMs = TTS_SHORT_TIMEOUT_MS)
                    }
                }
            } finally {
                ftUserJob.cancel()
                _ttsStateFlow.value = null
            }
            if (ftSettings.freeTalkBgmEnabled) freeTalkBgmPlayer.fadeOut()
            freeTalkThemeHistory.recordTheme(ft.theme, ft.angle, ft.text.take(50))
            freeTalkScheduler.recordInsert()
            if (ft.mentionedDate) freeTalkScheduler.recordDateMention()
            paused = true
            if (stoppedByUser) return
        }

        val releaseYear = startingTrack.releaseYear ?: talkOrchestrator.trackYearFor(startingTrack.uri)
        val musicYearInfo = talkOrchestrator.anniversaryInfoFor(releaseYear)

        var talk = talkOrchestrator.getAndRemoveTalk(startingTrack)

        if (talk == null) {
            if (isStaleModeActive) {
                Log.d(TAG, "Modo respaldo: ${startingTrack.title}")
                talk = talkOrchestrator.generateTalkImmediate(startingTrack, musicYearInfo)
                if (talkGeneratorService.isReady) {
                    talkOrchestrator.backgroundLlmAndPersist(startingTrack)
                }
            } else if (!talkGeneratorService.isReady) {
                Log.d(TAG, "Motor LLM no listo: usando respaldo (${startingTrack.title})")
                talk = talkOrchestrator.generateTalkImmediate(startingTrack, musicYearInfo)
            } else {
                Log.d(TAG, "Sin caché: generando respaldo inmediato (${startingTrack.title})")
                talk = talkOrchestrator.generateTalkImmediate(startingTrack, musicYearInfo)
                talkOrchestrator.backgroundLlmAndPersist(startingTrack)
            }
        }

        val playlistName = try { spotifyService.getCurrentPlaylistName() } catch (e: Exception) { null }
        val radioText = radioPerformanceService.buildAnnouncement(
            radioSettingsStore.settings,
            playlistName,
        )

        val elapsed = releaseYear?.let {
            Calendar.getInstance().get(Calendar.YEAR) - it
        } ?: 0
        val anniversaryText = if (musicYearInfo != null && releaseYear != null) {
            radioPerformanceService.buildAnniversaryText(
                radioSettingsStore.settings, releaseYear, elapsed, musicYearInfo
            )
        } else null

        val fullText = if (anniversaryText != null) {
            val talkWithoutTail = talk.trimEnd().let { t ->
                listOf("Disfrútenla.", "Escuchemos.", "Aquí la tienen.", "Quédate en sintonía.", "Vamos con ella.", "Súbele un poco.")
                    .fold(t) { acc, suffix -> if (acc.endsWith(suffix)) acc.dropLast(suffix.length).trimEnd() else acc }
            }
            val tail = talkGeneratorService.randomDjTail()
            listOf(radioText, talkWithoutTail.takeIf { it.isNotBlank() }, "$anniversaryText $tail")
                .filterNotNull().joinToString(" ")
        } else {
            listOf(radioText, talk.takeIf { it.isNotBlank() })
                .filterNotNull()
                .joinToString(" ")
        }

        if (fullText.isBlank()) {
            Log.d(TAG, "Texto vacío: omitiendo TTS")
            if (paused) spotifyService.resume()
            return
        }

        val useDucking = !paused && ftSettings.audioDuckingEnabled
        if (useDucking) {
            requestDuckFocus()
        } else if (!paused) {
            spotifyService.pause()
            delay(PAUSE_SETTLE_MS)
        }

        val djTalkBgmEnabled = !useDucking && fullText.length >= DJ_TALK_BGM_MIN_CHARS
        if (djTalkBgmEnabled) freeTalkBgmPlayer.fadeIn(period)
        _ttsStateFlow.value = TtsPlaybackState(text = fullText, nextTrack = startingTrack)
        stoppedByNoisy = false
        stoppedByUser = false
        val userResumedJob = if (!useDucking) {
            scope.launch {
                spotifyService.playerStateFlow.filter { it.isPlaying }.first()
                Log.d(TAG, "Usuario reanudó reproducción (presentación): deteniendo TTS")
                stoppedByUser = true
                ttsService.stopSpeaking()
            }
        } else null
        try {
            if (!useDucking) spotifyService.seekTo(0)
            Log.d(TAG, "Reproduciendo TTS (ducking=$useDucking): $fullText")
            ttsService.speak(fullText)
            Log.d(TAG, "TTS completado")
        } finally {
            userResumedJob?.cancel()
            _ttsStateFlow.value = null
            if (djTalkBgmEnabled) freeTalkBgmPlayer.fadeOut()
            if (useDucking) {
                abandonDuckFocus()
            } else if (!stoppedByNoisy && !stoppedByUser) {
                spotifyService.resume()
            }
        }
    }

    fun skipCurrentTts() {
        ttsService.stopSpeaking()
    }

    fun speakFunFactNow() {
        val track = latestTrack ?: return
        if (_ttsStateFlow.value != null) return
        scope.launch {
            val cached = talkOrchestrator.peekCachedTalk(track.uri, track.title, track.artist)
            val text = cached ?: run {
                val ctx = talkOrchestrator.getArtistContext(track.artist)
                    ?: talkOrchestrator.fetchArtistContextFromWiki(track.artist)
                if (ctx != null && talkGeneratorService.isReady) {
                    talkGeneratorService.generateTalk(nextTrack = track, richContext = ctx)
                } else {
                    talkOrchestrator.generateTalkImmediate(track, null)
                }
            }
            if (text.isBlank()) return@launch

            val useDucking = radioSettingsStore.settings.audioDuckingEnabled
            if (useDucking) {
                requestDuckFocus()
            } else {
                spotifyService.pause()
                delay(PAUSE_SETTLE_MS)
            }
            _ttsStateFlow.value = TtsPlaybackState(text = text, nextTrack = track)
            stoppedByNoisy = false
            stoppedByUser = false
            try {
                ttsService.speak(text, timeoutMs = TTS_MEDIUM_TIMEOUT_MS)
            } finally {
                _ttsStateFlow.value = null
                if (useDucking) {
                    abandonDuckFocus()
                } else if (!stoppedByNoisy && !stoppedByUser) {
                    spotifyService.resume()
                }
            }
        }
    }

    fun setSleepTimer(minutes: Int?) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        if (minutes == null || minutes <= 0) {
            _sleepTimerEndMs.value = null
            Log.d(TAG, "Temporizador de apagado cancelado")
            return
        }
        val durationMs = minutes * 60_000L
        val endMs = System.currentTimeMillis() + durationMs
        _sleepTimerEndMs.value = endMs
        Log.d(TAG, "Temporizador de apagado programado: $minutes min")

        sleepTimerJob = scope.launch {
            delay(durationMs)
            _sleepTimerEndMs.value = null
            Log.d(TAG, "Temporizador de apagado finalizado: despidiendo transmisión")
            val farewell = listOf(
                "Hasta aquí la transmisión de hoy en Pocket DJ. Descansa y nos escuchamos pronto.",
                "Llegamos al final del programa por hoy. Que descanses, seguimos mañana con más música.",
                "Es momento de cerrar la transmisión. Gracias por acompañarnos en Pocket DJ, buenas noches.",
            ).random()
            spotifyService.pause()
            delay(PAUSE_SETTLE_MS)
            _ttsStateFlow.value = TtsPlaybackState(text = farewell, nextTrack = null)
            try {
                ttsService.speak(farewell, timeoutMs = TTS_SHORT_TIMEOUT_MS)
            } finally {
                _ttsStateFlow.value = null
                spotifyService.pause()
            }
        }
    }

    // ── Generación de charla libre ───────────────────────────────────────────

    private suspend fun generateNextFreeTalk() {
        val cal = Calendar.getInstance()
        val weekdayKeys = listOf("日", "月", "火", "水", "木", "金", "土")
        val weekdaysEs = listOf("domingo", "lunes", "martes", "miércoles", "jueves", "viernes", "sábado")
        val dayIndex = cal.get(Calendar.DAY_OF_WEEK) - 1
        val weekdayKey = weekdayKeys[dayIndex]
        val weekday = weekdaysEs[dayIndex]
        val month = cal.get(Calendar.MONTH) + 1
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val season = when (month) {
            in 3..5  -> "primavera"
            in 6..8  -> "verano"
            in 9..11 -> "otoño"
            else     -> "invierno"
        }
        val historyThemes = freeTalkThemeHistory.getAvailableThemes()
        val preferredThemes = historyThemes.filter { theme ->
            when (theme) {
                FreeTalkTheme.ARTIST -> talkOrchestrator.recentArtists.isNotEmpty()
                FreeTalkTheme.GENRE  -> talkOrchestrator.recentTags.isNotEmpty()
                else -> true
            }
        }
        val availableThemes = preferredThemes.ifEmpty { historyThemes }
        val selectedTheme = availableThemes.randomOrNull() ?: FreeTalkTheme.DAILY_LIFE

        fun angleFor(theme: io.pocketdj.app.radio.FreeTalkTheme): String? =
            if (theme == FreeTalkTheme.TIME_OF_DAY) {
                timeOfDayAngles(hour, weekdayKey).randomOrNull()
            } else {
                val raw = freeTalkThemeHistory.getAvailableAngles(theme)
                val weekdaySeedsMap = when (theme) {
                    FreeTalkTheme.DAILY_LIFE  -> DAILY_LIFE_WEEKDAY_SEEDS
                    FreeTalkTheme.MUSIC_RADIO -> MUSIC_RADIO_WEEKDAY_SEEDS
                    FreeTalkTheme.HABIT       -> HABIT_WEEKDAY_SEEDS
                    else -> null
                }
                val filtered = if (weekdaySeedsMap != null) {
                    raw.filter { seed ->
                        when {
                            theme == FreeTalkTheme.DAILY_LIFE &&
                                seed in DAILY_LIFE_MORNING_ONLY_SEEDS -> hour in 5..10
                            theme == FreeTalkTheme.DAILY_LIFE &&
                                seed in DAILY_LIFE_NIGHT_ONLY_SEEDS   -> hour >= 19
                            weekdaySeedsMap.any { (_, seeds) -> seed in seeds } ->
                                weekdaySeedsMap[weekdayKey]?.contains(seed) == true
                            else -> true
                        }
                    }.ifEmpty { raw }
                } else raw
                filtered.randomOrNull()
            }

        val selectedAngle = angleFor(selectedTheme)

        var resolvedArtistName: String? = null
        val artistContext = if (selectedTheme == FreeTalkTheme.ARTIST ||
                                selectedTheme == FreeTalkTheme.MUSIC_MEMORY) {
            val allCached = talkOrchestrator.getAllCachedArtistNames()
            val recentList = talkOrchestrator.recentArtists
            val recentSet = recentList.toSet()
            val recentCandidates = recentList.reversed().filter { it != talkOrchestrator.lastUsedArtistForTalk }
            val otherCandidates = allCached
                .filter { it !in recentSet && it != talkOrchestrator.lastUsedArtistForTalk }
                .shuffled()
            val searchList = (recentCandidates + otherCandidates).ifEmpty {
                (recentList.reversed() + allCached.shuffled()).distinct()
            }

            var selectedArtist: String? = null
            val cachedContext = searchList.firstNotNullOfOrNull { artist ->
                talkOrchestrator.getArtistContext(artist)?.also { selectedArtist = artist }
            }
            if (cachedContext != null) {
                talkOrchestrator.lastUsedArtistForTalk = selectedArtist
                resolvedArtistName = selectedArtist
                cachedContext
            } else {
                val topArtist = recentList.lastOrNull()
                if (topArtist != null) {
                    talkOrchestrator.fetchArtistContextFromWiki(topArtist)?.also { ctx ->
                        talkOrchestrator.putArtistContext(topArtist, ctx)
                        talkOrchestrator.lastUsedArtistForTalk = topArtist
                        resolvedArtistName = topArtist
                    }
                } else null
            }
        } else null

        val effectiveTheme: io.pocketdj.app.radio.FreeTalkTheme
        val effectiveAngle: String?
        val artistBasedTheme = selectedTheme == FreeTalkTheme.ARTIST ||
                               selectedTheme == FreeTalkTheme.MUSIC_MEMORY
        if (artistBasedTheme && artistContext == null) {
            freeTalkThemeHistory.recordTheme(selectedTheme.name, null)
            val fallback = availableThemes
                .filter { it != FreeTalkTheme.ARTIST &&
                          it != FreeTalkTheme.MUSIC_MEMORY }
                .randomOrNull() ?: FreeTalkTheme.DAILY_LIFE
            effectiveTheme = fallback
            effectiveAngle = angleFor(fallback)
        } else {
            effectiveTheme = selectedTheme
            effectiveAngle = selectedAngle
        }

        val weatherMaterial = when (effectiveTheme) {
            FreeTalkTheme.SEASON,
            FreeTalkTheme.FOOD,
            FreeTalkTheme.DAILY_LIFE,
            FreeTalkTheme.TIME_OF_DAY,
            FreeTalkTheme.WEATHER_MOOD -> {
                val loc = io.pocketdj.app.radio.prefectureByKey(
                    radioSettingsStore.settings.weatherLocationKey
                )
                withTimeoutOrNull(10_000L) {
                    weatherRepository.fetchCurrent(loc.lat, loc.lon, loc.name)
                }?.toMaterialText()
            }
            else -> null
        }

        val solarTermMaterial = if (effectiveTheme == FreeTalkTheme.SOLAR_TERMS) {
            getTodaySolarTerm(month, day)
                ?.let { term -> "Cambio de temporada: ${term.name} (${term.description})" }
        } else null

        val anniversaryMaterial = if (effectiveTheme == FreeTalkTheme.ANNIVERSARY) {
            talkOrchestrator.getDayArticle(month, day)
                ?: talkOrchestrator.fetchDayArticleFromWiki(month, day)
                    ?.also { talkOrchestrator.putDayArticle(month, day, it) }
        } else null

        val chartMaterial = if (effectiveTheme == FreeTalkTheme.MUSIC_RADIO) {
            withTimeoutOrNull(5_000L) { itunesChartRepository.fetchTopSongs() }
                ?.toChartMaterialText()
        } else null

        val material = anniversaryMaterial ?: chartMaterial ?: solarTermMaterial ?: weatherMaterial

        val forceDate = (effectiveTheme == FreeTalkTheme.ANNIVERSARY ||
            effectiveTheme == FreeTalkTheme.MUSIC_RADIO) && material != null
        val ctx = TalkGeneratorService.FreeTalkContext(
            weekday = weekday,
            month = month,
            day = day,
            season = season,
            hour = hour,
            recentArtists = talkOrchestrator.recentArtists,
            recentGenres = talkOrchestrator.recentTags.take(10),
            selectedTheme = effectiveTheme,
            selectedAngle = effectiveAngle,
            material = material,
            artistContext = artistContext,
            artistName = resolvedArtistName,
            mentionDate = forceDate || freeTalkScheduler.canMentionDate(),
            recentTalkSnippets = freeTalkThemeHistory.getLastTalkSnippets(),
        )
        val result = talkGeneratorService.generateFreeTalk(ctx)
        nextFreeTalk = result
        Log.d(TAG, "Charla libre pregenerada: theme=${result.theme}")
    }

    // ── Noticias y clima ─────────────────────────────────────────────────────

    private suspend fun generateNextNews() {
        val settings = radioSettingsStore.settings
        val includeKeywords = settings.newsIncludeKeywords
            .split(",", "\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val excludeKeywords = settings.newsExcludeKeywords
            .split(",", "\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val headlines = withTimeoutOrNull(15_000L) {
            nhkNewsRepository.fetchHeadlines(
                categories = settings.newsCategories,
                includeKeywords = includeKeywords,
                excludeKeywords = excludeKeywords,
                limit = 3,
            )
        } ?: return
        if (headlines.isEmpty()) return
        nextNewsScript = talkGeneratorService.generateNewsBulletin(headlines)
        Log.d(TAG, "Boletín de noticias generado: ${headlines.size} titulares")
    }

    private suspend fun generateNextWeatherScript() {
        val settings = radioSettingsStore.settings
        val slot = weatherScheduler.shouldInsert(settings) ?: return
        val loc = prefectureByKey(settings.weatherLocationKey)
        val region = PREFECTURE_REGION[loc.key] ?: loc.name
        val regionKeys = REGION_CITIES[region] ?: listOf(loc.key)
        val dayOffset = if (slot == WeatherSlot.TODAY) 0 else 1

        val forecasts = coroutineScope {
            regionKeys.map { key ->
                async {
                    val city = prefectureByKey(key)
                    withTimeoutOrNull(8_000L) {
                        weatherRepository.fetchForecast(city.lat, city.lon, city.name, region, dayOffset)
                    }
                }
            }.awaitAll().filterNotNull()
        }
        if (forecasts.isEmpty()) return

        val intro = if (slot == WeatherSlot.TODAY) WEATHER_INTROS_TODAY.random()
                    else WEATHER_INTROS_TOMORROW.random()
        val body = forecasts.toRegionScriptText()
        val outro = if (slot == WeatherSlot.TODAY) WEATHER_OUTROS_TODAY.random()
                    else WEATHER_OUTRO_TOMORROW
        nextWeatherScript = "$intro $body $outro"
        Log.d(TAG, "Guion del clima generado: slot=${slot.name}, cities=${forecasts.size}")
    }

    // ── Ciclo de vida ────────────────────────────────────────────────────────

    fun cancel() {
        pipelineJob?.cancel()
        freeTalkJob?.cancel()
        newsJob?.cancel()
        weatherJob?.cancel()
        freeTalkBgmPlayer.release()
        context.unregisterReceiver(noisyReceiver)
        sleepTimerJob?.cancel()
    }
}