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

private const val TAG = "PlaybackController"

private const val PAUSE_SETTLE_MS = 400L
private const val SPOTIFY_RETRY_DELAY_MS = 5_000L

/** TTS タイムアウト: 短い読み上げ（挨拶・クロージング等） */
private const val TTS_SHORT_TIMEOUT_MS = 15_000L

/** TTS タイムアウト: 中程度の読み上げ（ニュース1件・天気予報等） */
private const val TTS_MEDIUM_TIMEOUT_MS = 30_000L

/** TTS タイムアウト: 長い読み上げ（フリートーク本文等） */
private const val TTS_LONG_TIMEOUT_MS = 300_000L

/** 曲紹介テキストがこの文字数以上のときBGMを流す */
const val DJ_TALK_BGM_MIN_CHARS = 100

private val WEATHER_INTROS_COMMON = listOf(
    "続いて、お天気情報をお届けします。",
    "ここで天気予報のコーナーです。",
)

private val WEATHER_INTROS_TODAY = WEATHER_INTROS_COMMON + listOf("今日のお天気をお伝えします。")
private val WEATHER_INTROS_TOMORROW = WEATHER_INTROS_COMMON + listOf("明日のお天気をお伝えします。")

private val WEATHER_OUTROS_TODAY = listOf(
    "以上、天気予報でした。お出かけの際はご参考ください。",
    "以上、今日のお天気でした。",
    "お天気に気をつけて、今日も良い一日を。",
    "それでは引き続き、音楽をお楽しみください。",
)

private const val WEATHER_OUTRO_TOMORROW =
    "明日のお出かけの参考にしてみてください。引き続き、音楽をお楽しみください。"

private val FREE_TALK_OPENINGS = listOf(
    "ここで少し、フリートークをはさみます。",
    "ちょっとだけ寄り道して、フリートークのお時間です。",
    "曲の合間に、一言お話しします。",
    "ここで一息、フリートークのコーナーです。",
    "少しだけ、話に付き合ってもらえますか。",
    "ここでちょっと、フリートークをお届けします。",
)

private const val FREE_TALK_CLOSING =
    "このコーナーはAIが考えたお話でお届けしています。フィクションを含みますので、あくまでもお楽しみとしてお聞きください。"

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
            }
        }
        @Suppress("UnspecifiedRegisterReceiverFlag")
        context.registerReceiver(noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
    }

    private var pipelineJob: Job? = null
    private var isStaleModeActive = false

    // フリートーク: 事前生成済みトーク
    private var nextFreeTalk: TalkGeneratorService.FreeTalkResult? = null
    private var freeTalkJob: Job? = null

    // ニュース: 枕詞付きヘッドラインのリスト
    private var nextNewsScript: List<String>? = null
    private var newsJob: Job? = null

    private var nextWeatherScript: String? = null
    private var weatherJob: Job? = null

    private var djEnabled = true
    private var discoverySongCount = 0

    // ── Flows（TalkOrchestrator へ委譲） ──────────────────────────────────────

    val talkFlow: SharedFlow<Pair<TrackInfo?, String>> = talkOrchestrator.talkFlow
    val cachedTrackKeysFlow: StateFlow<Set<String>> = talkOrchestrator.cachedTrackKeysFlow

    /** TTS再生中の状態。null=再生なし、非null=再生中 */
    data class TtsPlaybackState(val text: String, val nextTrack: TrackInfo?)
    private val _ttsStateFlow = MutableStateFlow<TtsPlaybackState?>(null)
    val ttsStateFlow: StateFlow<TtsPlaybackState?> = _ttsStateFlow.asStateFlow()

    // ── 公開 API ──────────────────────────────────────────────────────────────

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

    /** キャッシュ済みトークを覗き見る（再生消費しない）。L1→L2の順で探す */
    suspend fun peekCachedTalk(uri: String, title: String, artist: String): String? =
        talkOrchestrator.peekCachedTalk(uri, title, artist)

    /** テスト用: nextNewsScript を直接セットする */
    internal fun setNextNewsScriptForTest(items: List<String>) { nextNewsScript = items }

    /** テスト用: nextWeatherScript を直接セットする */
    internal fun setNextWeatherScriptForTest(script: String) { nextWeatherScript = script }

    /** テスト用: isFirstConnection を直接セットする */
    internal fun setFirstConnectionForTest(value: Boolean) { isFirstConnection = value }

    /** テスト用: latestSeenTrackUri を直接セットする */
    internal fun setLatestSeenTrackUriForTest(uri: String?) { latestSeenTrackUri = uri }

    // ── パイプライン ──────────────────────────────────────────────────────────

    /**
     * Spotify接続・trackFlow購読を開始し、パイプラインを起動する。
     * 既に動作中の場合は何もしない。失敗時は5秒後にリトライする。
     */
    fun start() {
        if (pipelineJob?.isActive == true) return
        pipelineJob = scope.launch {
            talkOrchestrator.startLlmReadyWatcher()

            while (isActive) {
                try {
                    Log.d(TAG, "Spotify接続開始")
                    spotifyService.connect()
                    Log.d(TAG, "Spotify接続完了")
                    isFirstConnection = true
                    coroutineScope {
                        val trackingScope = this
                        launch {
                            spotifyService.connectionLostFlow.first()
                            Log.w(TAG, "Spotify App Remote 切断を検知: 再接続します")
                            trackingScope.cancel()
                        }
                        launch {
                            spotifyService.trackFlow.collect { track ->
                                latestSeenTrackUri = track.uri
                            }
                        }
                        spotifyService.trackFlow.collect { currentTrack ->
                            Log.d(TAG, "トラック変更: ${currentTrack.title}")
                            onTrackEnded(currentTrack)
                            onTrackStarted(currentTrack)
                        }
                    }
                } catch (e: TimeoutCancellationException) {
                    Log.w(TAG, "Spotify接続タイムアウト: 5秒後にリトライ")
                    spotifyService.disconnect()
                    delay(SPOTIFY_RETRY_DELAY_MS)
                } catch (e: CancellationException) {
                    if (!isActive) throw e
                    Log.w(TAG, "Spotify切断による再接続: 5秒後にリトライ")
                    spotifyService.disconnect()
                    delay(SPOTIFY_RETRY_DELAY_MS)
                } catch (e: Exception) {
                    Log.e(TAG, "パイプラインエラー: 5秒後にリトライ", e)
                    spotifyService.disconnect()
                    delay(SPOTIFY_RETRY_DELAY_MS)
                }
            }
        }
    }

    fun onTrackStarted(currentTrack: TrackInfo) {
        talkOrchestrator.onTrackStarted(currentTrack)

        if (!djEnabled) return
        val discoveryUri = ftSettings.discoveryPlaylistUri
        if (ftSettings.discoveryEnabled && !discoveryUri.isNullOrBlank()) {
            discoverySongCount++
            if (discoverySongCount >= ftSettings.discoveryFrequency) {
                discoverySongCount = 0
                Log.d(TAG, "Modo descubrimiento activado: $discoveryUri")
                spotifyService.playUri(discoveryUri)
                return
            }
        }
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

    /**
     * 曲A終了・曲B開始時に呼ばれる。
     * startingTrack（B）のトークを使い Spotify を一時停止→TTS再生→Spotify再開する。
     */
    suspend fun onTrackEnded(startingTrack: TrackInfo) {
        talkOrchestrator.cancelPrefetch()

        if (!spotifyService.isPlaying) {
            Log.d(TAG, "Spotify停止中: ${startingTrack.title} - 紹介スキップ")
            return
        }

        if (!spotifyService.isActiveDevice()) {
            Log.d(TAG, "別デバイスで再生中: 紹介スキップ (${startingTrack.title})")
            return
        }

        if (isFirstConnection) {
            isFirstConnection = false
            Log.d(TAG, "初回接続: TTS スキップ (${startingTrack.title})")
            return
        }

        val latest = latestSeenTrackUri
        if (latest != null && startingTrack.uri.isNotBlank() && startingTrack.uri != latest) {
            Log.d(TAG, "スキップ済み: TTS スキップ (${startingTrack.title})")
            return
        }

        val ftSettings = radioSettingsStore.settings
        val ft = nextFreeTalk
        var paused = false
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val period = ftSettings.periodOf(hour)

        if (!djEnabled) return

        // ニュース挿入チェック（フリートークより優先）
        val newsSlot = newsScheduler.shouldInsert(ftSettings)
        val newsItems = nextNewsScript
        if (newsSlot != null && newsItems != null) {
            nextNewsScript = null
            newsScheduler.markDone(newsSlot)
            Log.d(TAG, "ニュース挿入: slot=${newsSlot.name}, ${newsItems.size}件")
            spotifyService.pause()
            delay(PAUSE_SETTLE_MS)
            freeTalkBgmPlayer.fadeIn(period)
            stoppedByUser = false
            val newsUserJob = scope.launch {
                spotifyService.playerStateFlow.filter { it.isPlaying }.first()
                Log.d(TAG, "ユーザーが再生再開 (ニュース中): TTS中断")
                stoppedByUser = true
                ttsService.stopSpeaking()
            }
            _ttsStateFlow.value = TtsPlaybackState(text = newsItems.joinToString("\n"), nextTrack = null)
            try {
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

        // 天気予報挿入チェック
        if (!paused) {
            val weatherSlot = weatherScheduler.shouldInsert(ftSettings)
            val weatherScript = nextWeatherScript
            if (weatherSlot != null && weatherScript != null) {
                nextWeatherScript = null
                weatherScheduler.markDone(weatherSlot)
                Log.d(TAG, "天気予報挿入: slot=${weatherSlot.name}")
                spotifyService.pause()
                delay(PAUSE_SETTLE_MS)
                freeTalkBgmPlayer.fadeIn(period)
                stoppedByUser = false
                val weatherUserJob = scope.launch {
                    spotifyService.playerStateFlow.filter { it.isPlaying }.first()
                    Log.d(TAG, "ユーザーが再生再開 (天気予報中): TTS中断")
                    stoppedByUser = true
                    ttsService.stopSpeaking()
                }
                _ttsStateFlow.value = TtsPlaybackState(text = weatherScript, nextTrack = null)
                try {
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

        // フリートーク挿入チェック
        if (!paused && ft != null && freeTalkScheduler.shouldInsert(ftSettings)) {
            nextFreeTalk = null
            Log.d(TAG, "フリートーク挿入: theme=${ft.theme}")
            spotifyService.pause()
            delay(PAUSE_SETTLE_MS)
            if (ftSettings.freeTalkBgmEnabled) freeTalkBgmPlayer.fadeIn(period)
            stoppedByUser = false
            val ftUserJob = scope.launch {
                spotifyService.playerStateFlow.filter { it.isPlaying }.first()
                Log.d(TAG, "ユーザーが再生再開 (フリートーク中): TTS中断")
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
                    Log.d(TAG, "フリートークTTS完了")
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
                Log.d(TAG, "ステールモード+キャッシュミス: ${startingTrack.title} - フォールバック即再生")
                talk = talkOrchestrator.generateTalkImmediate(startingTrack, musicYearInfo)
                talkOrchestrator.backgroundLlmAndPersist(startingTrack)
            } else if (!talkGeneratorService.isReady) {
                Log.d(TAG, "キャッシュミス+LLM未準備: ${startingTrack.title} - 紹介スキップ")
                if (paused) spotifyService.resume()
                return
            } else {
                Log.d(TAG, "キャッシュミス: ${startingTrack.title} - フォールバック即再生")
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
                listOf("それではお聞きください。", "どうぞお聞きください。", "どうぞ。")
                    .fold(t) { acc, suffix -> if (acc.endsWith(suffix)) acc.dropLast(suffix.length).trimEnd() else acc }
            }
            val tail = talkGeneratorService.randomDjTail()
            listOf(radioText, talkWithoutTail.takeIf { it.isNotBlank() }, anniversaryText + tail)
                .filterNotNull().joinToString("　")
        } else {
            listOf(radioText, talk.takeIf { it.isNotBlank() })
                .filterNotNull()
                .joinToString("　")
        }

        if (fullText.isBlank()) {
            Log.d(TAG, "トーク空白: スキップ")
            if (paused) spotifyService.resume()
            return
        }

        if (!paused) {
            spotifyService.pause()
            delay(PAUSE_SETTLE_MS)
        }

        val djTalkBgmEnabled = fullText.length >= DJ_TALK_BGM_MIN_CHARS
        if (djTalkBgmEnabled) freeTalkBgmPlayer.fadeIn(period)
        _ttsStateFlow.value = TtsPlaybackState(text = fullText, nextTrack = startingTrack)
        stoppedByNoisy = false
        stoppedByUser = false
        val userResumedJob = scope.launch {
            spotifyService.playerStateFlow.filter { it.isPlaying }.first()
            Log.d(TAG, "ユーザーが再生再開 (曲紹介中): TTS中断")
            stoppedByUser = true
            ttsService.stopSpeaking()
        }
        try {
            spotifyService.seekTo(0)
            Log.d(TAG, "TTS再生: $fullText")
            ttsService.speak(fullText)
            Log.d(TAG, "TTS完了")
        } finally {
            userResumedJob.cancel()
            _ttsStateFlow.value = null
            if (djTalkBgmEnabled) freeTalkBgmPlayer.fadeOut()
            if (!stoppedByNoisy && !stoppedByUser) spotifyService.resume()
        }
    }

    /** TTS読み上げを中断してすぐに次曲を再生する */
    fun skipCurrentTts() {
        ttsService.stopSpeaking()
    }

    // ── フリートーク生成 ───────────────────────────────────────────────────────

    private suspend fun generateNextFreeTalk() {
        val cal = Calendar.getInstance()
        val weekdays = listOf("日", "月", "火", "水", "木", "金", "土")
        val weekday = weekdays[cal.get(Calendar.DAY_OF_WEEK) - 1]
        val month = cal.get(Calendar.MONTH) + 1
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val season = when (month) {
            in 3..5  -> "春"
            in 6..8  -> "夏"
            in 9..11 -> "秋"
            else     -> "冬"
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
        Log.d(TAG, "FreeTalk historyThemes=${historyThemes.map{it.name}}, availableThemes=${availableThemes.map{it.name}}")
        val selectedTheme = availableThemes.randomOrNull() ?: FreeTalkTheme.DAILY_LIFE

        fun angleFor(theme: io.pocketdj.app.radio.FreeTalkTheme): String? =
            if (theme == FreeTalkTheme.TIME_OF_DAY) {
                timeOfDayAngles(hour, weekday).randomOrNull()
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
                                weekdaySeedsMap[weekday]?.contains(seed) == true
                            else -> true
                        }
                    }.ifEmpty { raw }
                } else raw
                filtered.randomOrNull()
            }

        val selectedAngle = angleFor(selectedTheme)
        Log.d(TAG, "FreeTalk selected: theme=${selectedTheme.name}, angle=$selectedAngle")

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
                Log.d(TAG, "ARTISTテーマ: Wikipedia キャッシュヒット (artist=$selectedArtist)")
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
            Log.d(TAG, "${selectedTheme.name}テーマ参考情報なし → フォールバック: ${fallback.name}")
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
                ?.let { term -> "二十四節気「${term.name}」（${term.description}）" }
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
        Log.d(TAG, "FreeTalk material: weather=${weatherMaterial != null}, anniversary=${anniversaryMaterial != null}, chart=${chartMaterial != null}")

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
        Log.d(TAG, "フリートーク事前生成完了: theme=${result.theme}")
    }

    // ── ニュース・天気予報生成 ─────────────────────────────────────────────────

    private suspend fun generateNextNews() {
        val headlines = withTimeoutOrNull(10_000L) {
            nhkNewsRepository.fetchHeadlines()
        } ?: return
        if (headlines.isEmpty()) return
        nextNewsScript = talkGeneratorService.generateNewsBulletin(headlines)
        Log.d(TAG, "ニューススクリプト生成完了: ${headlines.size}件")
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
        nextWeatherScript = "$intro$body$outro"
        Log.d(TAG, "天気予報スクリプト生成完了: slot=${slot.name}, cities=${forecasts.size}")
    }

    // ── ライフサイクル ────────────────────────────────────────────────────────

    fun cancel() {
        pipelineJob?.cancel()
        freeTalkJob?.cancel()
        newsJob?.cancel()
        weatherJob?.cancel()
        freeTalkBgmPlayer.release()
        context.unregisterReceiver(noisyReceiver)
    }
}
