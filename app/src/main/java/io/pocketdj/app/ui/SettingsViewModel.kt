package io.pocketdj.app.ui

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.pocketdj.app.llm.ModelState
import io.pocketdj.app.llm.TalkGeneratorService
import io.pocketdj.app.playback.PlaybackController
import io.pocketdj.app.radio.DjPersonality
import io.pocketdj.app.radio.GREETING_MAX_LENGTH
import io.pocketdj.app.radio.RadioSettings
import io.pocketdj.app.radio.RadioSettingsStore
import io.pocketdj.app.radio.STATION_ID_MAX_ITEMS
import io.pocketdj.app.radio.STATION_ID_MAX_LENGTH
import io.pocketdj.app.radio.StationReminder
import io.pocketdj.app.radio.TimePeriod
import io.pocketdj.app.tts.TtsService
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import io.pocketdj.app.tts.KokoroState
import io.pocketdj.app.tts.KokoroTtsEngine

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val talkGeneratorService: TalkGeneratorService,
    private val radioSettingsStore: RadioSettingsStore,
    private val playbackController: PlaybackController,
    private val ttsService: TtsService,
    private val kokoroEngine: KokoroTtsEngine,
) : ViewModel() {

    val modelState: StateFlow<ModelState> = talkGeneratorService.modelStateFlow
    val modelError: StateFlow<String?> = talkGeneratorService.lastError
    val hasCloudApiKey: StateFlow<Boolean> = talkGeneratorService.hasCloudApiKeyFlow
    val cloudLastError: StateFlow<String?> = talkGeneratorService.cloudLastError

    private val _cloudTestResult = MutableStateFlow<Pair<Boolean, String>?>(null)
    val cloudTestResult: StateFlow<Pair<Boolean, String>?> = _cloudTestResult.asStateFlow()

    private val _isTestingCloud = MutableStateFlow(false)
    val isTestingCloud: StateFlow<Boolean> = _isTestingCloud.asStateFlow()

    fun getMaskedCloudApiKey(): String = talkGeneratorService.getMaskedCloudApiKey()

    fun setCloudLlmEnabled(enabled: Boolean) {
        val updated = radioSettingsStore.settings.copy(cloudLlmEnabled = enabled)
        radioSettingsStore.update(updated)
        talkGeneratorService.updateCloudConfig(updated.cloudLlmEnabled, updated.cloudLlmModel)
    }

    fun setCloudLlmModel(model: String) {
        val updated = radioSettingsStore.settings.copy(cloudLlmModel = model)
        radioSettingsStore.update(updated)
        talkGeneratorService.updateCloudConfig(updated.cloudLlmEnabled, updated.cloudLlmModel)
        _cloudTestResult.value = null
    }

    fun saveCloudApiKey(apiKey: String) {
        val clean = apiKey.trim()
        if (clean.isEmpty()) return
        talkGeneratorService.saveCloudApiKey(clean)
        // Al guardar la clave por primera vez, activa automáticamente el modo nube
        if (!radioSettingsStore.settings.cloudLlmEnabled) {
            setCloudLlmEnabled(true)
        }
        _cloudTestResult.value = null
    }

    fun clearCloudApiKey() {
        talkGeneratorService.clearCloudApiKey()
        _cloudTestResult.value = null
    }

    fun testCloudConnection() {
        if (_isTestingCloud.value) return
        viewModelScope.launch {
            _isTestingCloud.value = true
            _cloudTestResult.value = null
            _cloudTestResult.value = talkGeneratorService.testCloudConnection()
            _isTestingCloud.value = false
        }
    }
    val radioSettings: StateFlow<RadioSettings> = radioSettingsStore.settingsFlow

    val sleepTimerEndMs = playbackController.sleepTimerEndMs

    fun setSleepTimer(minutes: Int?) {
        playbackController.setSleepTimer(minutes)
    }

    fun addReminder(hour: Int, minute: Int, message: String) {
        val clean = message.trim()
        if (clean.isEmpty()) return
        val current = radioSettingsStore.settings.reminders
        if (current.size >= 5) return
        val updated = current + StationReminder(hour.coerceIn(0, 23), minute.coerceIn(0, 59), clean)
        radioSettingsStore.update(radioSettingsStore.settings.copy(reminders = updated))
    }

    fun removeReminder(index: Int) {
        val current = radioSettingsStore.settings.reminders
        if (index !in current.indices) return
        val updated = current.toMutableList().apply { removeAt(index) }
        radioSettingsStore.update(radioSettingsStore.settings.copy(reminders = updated))
    }

    fun downloadModel() {
        viewModelScope.launch {
            talkGeneratorService.initialize()
        }
    }

    fun retryDownload() {
        viewModelScope.launch {
            talkGeneratorService.retryInitialize()
        }
    }

    fun importLocalModel(uri: Uri) {
        viewModelScope.launch {
            talkGeneratorService.importModelFromUri(uri)
        }
    }

    fun setRadioFeaturesEnabled(enabled: Boolean) {
        radioSettingsStore.update(radioSettingsStore.settings.copy(radioFeaturesEnabled = enabled))
    }

    fun setDiscoveryEnabled(enabled: Boolean) {
        radioSettingsStore.update(radioSettingsStore.settings.copy(discoveryEnabled = enabled))
    }

    fun setDiscoveryPlaylistUri(uri: String?) {
        radioSettingsStore.update(
            radioSettingsStore.settings.copy(discoveryPlaylistUri = uri?.trim()?.ifBlank { null })
        )
    }

    fun setDiscoveryMainPlaylistUri(uri: String?) {
        radioSettingsStore.update(
            radioSettingsStore.settings.copy(discoveryMainPlaylistUri = uri?.trim()?.ifBlank { null })
        )
    }

    fun setDiscoveryFrequency(songs: Int) {
        radioSettingsStore.update(
            radioSettingsStore.settings.copy(discoveryFrequency = songs.coerceIn(1, 99))
        )
    }

    fun setDjPersonality(personality: DjPersonality) {
        radioSettingsStore.update(radioSettingsStore.settings.copy(djPersonality = personality))
    }

    fun setAudioDuckingEnabled(enabled: Boolean) {
        radioSettingsStore.update(radioSettingsStore.settings.copy(audioDuckingEnabled = enabled))
    }

    fun setTimeCall(enabled: Boolean) {
        radioSettingsStore.update(radioSettingsStore.settings.copy(timeCallEnabled = enabled))
    }

    fun setTimeCallInterval(minutes: Int) {
        radioSettingsStore.update(radioSettingsStore.settings.copy(timeCallIntervalMinutes = minutes))
    }

    fun setGreeting(enabled: Boolean) {
        radioSettingsStore.update(radioSettingsStore.settings.copy(greetingEnabled = enabled))
    }

    fun setPeriodHour(period: TimePeriod, hour: Int) {
        val s = radioSettingsStore.settings
        val updated = when (period) {
            TimePeriod.MORNING -> s.copy(morningHour = hour)
            TimePeriod.NOON    -> s.copy(noonHour = hour)
            TimePeriod.EVENING -> s.copy(eveningHour = hour)
            TimePeriod.NIGHT   -> s.copy(nightHour = hour)
        }
        radioSettingsStore.update(updated)
    }

    fun setPeriodGreeting(period: TimePeriod, text: String) {
        val trimmed = text.take(GREETING_MAX_LENGTH)
        val s = radioSettingsStore.settings
        val updated = when (period) {
            TimePeriod.MORNING -> s.copy(morningGreeting = trimmed)
            TimePeriod.NOON    -> s.copy(noonGreeting = trimmed)
            TimePeriod.EVENING -> s.copy(eveningGreeting = trimmed)
            TimePeriod.NIGHT   -> s.copy(nightGreeting = trimmed)
        }
        radioSettingsStore.update(updated)
    }

    fun setStationId(enabled: Boolean) {
        radioSettingsStore.update(radioSettingsStore.settings.copy(stationIdEnabled = enabled))
    }

    fun setStationIdInterval(songs: Int) {
        radioSettingsStore.update(radioSettingsStore.settings.copy(stationIdIntervalSongs = songs.coerceIn(1, 99)))
    }

    fun setStationIdTexts(texts: List<String>) {
        val sanitized = texts
            .map { it.take(STATION_ID_MAX_LENGTH) }
            .filter { it.isNotBlank() }
            .take(STATION_ID_MAX_ITEMS)
        radioSettingsStore.update(radioSettingsStore.settings.copy(stationIdTexts = sanitized))
    }

    fun setFeatureHour(enabled: Boolean) {
        radioSettingsStore.update(radioSettingsStore.settings.copy(featureHourEnabled = enabled))
    }

    fun setFeatureHourInterval(songs: Int) {
        radioSettingsStore.update(radioSettingsStore.settings.copy(featureHourIntervalSongs = songs.coerceIn(1, 99)))
    }

    fun setAnniversaryTalk(enabled: Boolean) {
        radioSettingsStore.update(radioSettingsStore.settings.copy(anniversaryTalkEnabled = enabled))
    }

    fun setFreeTalkEnabled(enabled: Boolean) {
        radioSettingsStore.update(radioSettingsStore.settings.copy(freeTalkEnabled = enabled))
    }

    fun setFreeTalkIntervalMinutes(minutes: Int) {
        radioSettingsStore.update(radioSettingsStore.settings.copy(freeTalkIntervalMinutes = minutes))
    }

    fun setFreeTalkBgmEnabled(enabled: Boolean) {
        radioSettingsStore.update(radioSettingsStore.settings.copy(freeTalkBgmEnabled = enabled))
    }

    fun setWeatherLocation(key: String) {
        radioSettingsStore.update(radioSettingsStore.settings.copy(weatherLocationKey = key))
    }

    fun setWeatherForecastEnabled(enabled: Boolean) {
        radioSettingsStore.update(radioSettingsStore.settings.copy(weatherForecastEnabled = enabled))
    }

    fun setNewsEnabled(enabled: Boolean) {
        radioSettingsStore.update(radioSettingsStore.settings.copy(newsEnabled = enabled))
    }

    fun setNewsMorningEnabled(enabled: Boolean) {
        radioSettingsStore.update(radioSettingsStore.settings.copy(newsMorningEnabled = enabled))
    }

    fun setNewsNoonEnabled(enabled: Boolean) {
        radioSettingsStore.update(radioSettingsStore.settings.copy(newsNoonEnabled = enabled))
    }

    fun setNewsEveningEnabled(enabled: Boolean) {
        radioSettingsStore.update(radioSettingsStore.settings.copy(newsEveningEnabled = enabled))
    }

    fun setNewsNightEnabled(enabled: Boolean) {
        radioSettingsStore.update(radioSettingsStore.settings.copy(newsNightEnabled = enabled))
    }

    fun toggleNewsCategory(categoryKey: String) {
        val current = radioSettingsStore.settings.newsCategories
        val updated = if (categoryKey in current) {
            if (current.size <= 1) current else current - categoryKey
        } else {
            current + categoryKey
        }
        radioSettingsStore.update(radioSettingsStore.settings.copy(newsCategories = updated))
    }

    fun setNewsIncludeKeywords(keywords: String) {
        radioSettingsStore.update(radioSettingsStore.settings.copy(newsIncludeKeywords = keywords))
    }

    fun setNewsExcludeKeywords(keywords: String) {
        radioSettingsStore.update(radioSettingsStore.settings.copy(newsExcludeKeywords = keywords))
    }

    fun setSpeechRate(rate: Float) {
        radioSettingsStore.update(radioSettingsStore.settings.copy(ttsSpeechRate = rate))
    }

    fun setPitch(pitch: Float) {
        radioSettingsStore.update(radioSettingsStore.settings.copy(ttsPitch = pitch))
    }

    fun setVolume(volume: Float) {
        radioSettingsStore.update(radioSettingsStore.settings.copy(ttsVolume = volume))
    }

    private var previewJob: Job? = null

    val kokoroState: StateFlow<KokoroState> = kokoroEngine.state

    fun setKokoroEnabled(enabled: Boolean) {
        val updated = radioSettingsStore.settings.copy(kokoroTtsEnabled = enabled)
        radioSettingsStore.update(updated)
        kokoroEngine.enabled = enabled
    }

    fun setKokoroSpeakerId(speakerId: Int) {
        val updated = radioSettingsStore.settings.copy(kokoroSpeakerId = speakerId)
        radioSettingsStore.update(updated)
        kokoroEngine.speakerId = speakerId
    }

    fun setKokoroWarmthEnabled(enabled: Boolean) {
        val updated = radioSettingsStore.settings.copy(kokoroWarmthEnabled = enabled)
        radioSettingsStore.update(updated)
        kokoroEngine.warmthEnabled = enabled
    }

    fun downloadKokoroModel() {
        kokoroEngine.startDownloadAndInstall {
            val updated = radioSettingsStore.settings.copy(kokoroTtsEnabled = true)
            radioSettingsStore.update(updated)
            kokoroEngine.enabled = true
        }
    }

    fun importKokoroArchive(uri: Uri) {
        kokoroEngine.startImportArchiveFromUri(uri) {
            val updated = radioSettingsStore.settings.copy(kokoroTtsEnabled = true)
            radioSettingsStore.update(updated)
            kokoroEngine.enabled = true
        }
    }

    fun cancelKokoroInstall() {
        kokoroEngine.cancelInstall()
    }

    fun deleteKokoroModel() {
        viewModelScope.launch {
            setKokoroEnabled(false)
            kokoroEngine.deleteModel()
        }
    }

    fun previewKokoroVoice() {
        viewModelScope.launch {
            ttsService.stopSpeaking()
            ttsService.speak(
                "Hola, estás escuchando Pocket DJ. Así suena tu nueva voz neuronal en cabina, con profundidad y sin depender de internet."
            )
        }
    }

    fun previewTts() {
        val s = radioSettingsStore.settings
        ttsService.setSpeechRate(s.ttsSpeechRate)
        ttsService.setPitch(s.ttsPitch)
        ttsService.setVolume(s.ttsVolume)
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            ttsService.speak("Esta es una prueba de voz. Ajusta la velocidad, el tono y el volumen.")
        }
    }
}