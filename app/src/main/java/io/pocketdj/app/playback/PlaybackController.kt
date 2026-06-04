package io.pocketdj.app.playback

import android.content.Context
import android.content.IntentFilter
import android.media.AudioManager
import android.util.Log
import io.pocketdj.app.llm.PersistentTalkCache
import io.pocketdj.app.llm.TalkCache
import io.pocketdj.app.llm.TalkGeneratorService
import io.pocketdj.app.llm.WikipediaArtistCache
import io.pocketdj.app.llm.WikipediaClient
import io.pocketdj.app.llm.WikipediaDayCache
import io.pocketdj.app.llm.WikipediaTrackCache
import io.pocketdj.app.music.MusicMetaClient
import io.pocketdj.app.radio.FreeTalkScheduler
import io.pocketdj.app.radio.FreeTalkThemeHistory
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
import io.pocketdj.app.radio.prefectureByKey
import io.pocketdj.app.radio.MusicYearRepository
import io.pocketdj.app.radio.REGION_CITIES
import io.pocketdj.app.radio.toChartMaterialText
import io.pocketdj.app.radio.toMaterialText
import io.pocketdj.app.radio.toRegionScriptText
import io.pocketdj.app.spotify.SpotifyService
import io.pocketdj.app.spotify.TrackInfo
import io.pocketdj.app.tts.TtsService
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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val PAUSE_SETTLE_MS = 400L

private const val TAG = "PlaybackController"

private const val META_FETCH_TIMEOUT_MS = 8_000L
private const val WIKI_FETCH_TIMEOUT_MS = 5_000L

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

class PlaybackController(
    private val context: Context,
    private val spotifyService: SpotifyService,
    private val talkGeneratorService: TalkGeneratorService,
    private val ttsService: TtsService,
    private val musicMetaClient: MusicMetaClient,
    private val wikipediaClient: WikipediaClient,
    private val persistentTalkCache: PersistentTalkCache,
    private val radioPerformanceService: RadioPerformanceService,
    private val radioSettingsStore: RadioSettingsStore,
    private val musicYearRepository: MusicYearRepository,
    private val freeTalkThemeHistory: FreeTalkThemeHistory,
    private val freeTalkScheduler: FreeTalkScheduler,
    private val freeTalkBgmPlayer: FreeTalkBgmPlayer,
    private val weatherRepository: WeatherRepository,
    private val itunesChartRepository: ItunesChartRepository,
    private val nhkNewsRepository: NhkNewsRepository,
    private val wikipediaArtistCache: WikipediaArtistCache,
    private val newsScheduler: NewsScheduler,
    private val weatherScheduler: WeatherScheduler,
    private val wikipediaTrackCache: WikipediaTrackCache,
    private val wikipediaDayCache: WikipediaDayCache,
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

    private val talkCache = TalkCache()
    private var prefetchJob: Job? = null
    private var pipelineJob: Job? = null

    // LLM未準備時にフォールバックを格納したキャッシュキーの集合（再生成対象）
    private val fallbackKeys = mutableSetOf<String>()

    // Web API キューから取得した uri -> releaseYear のマップ
    // App Remote の TrackInfo には releaseYear が含まれないため、先読み時に補完用として保持する
    private val trackYearMap = mutableMapOf<String, Int>()

    private var isStaleModeActive = false

    // フリートーク: 直近5曲のアーティスト名・ジャンルタグと事前生成済みトーク
    private val recentArtists = ArrayDeque<String>()
    private val recentTags = LinkedHashSet<String>()  // 直近曲の MusicBrainz タグ（重複排除）
    private var nextFreeTalk: TalkGeneratorService.FreeTalkResult? = null
    private var freeTalkJob: Job? = null
    // 直前のARTISTトークで使ったアーティスト名（短時間被り防止用、セッション内メモリ）
    private var lastUsedArtistForTalk: String? = null

    // ニュース: 枕詞付きヘッドラインのリスト（各要素が1 speak() 呼び出し分）
    private var nextNewsScript: List<String>? = null
    private var newsJob: Job? = null

    private var nextWeatherScript: String? = null
    private var weatherJob: Job? = null

    private var djEnabled = true

    fun setDjEnabled(enabled: Boolean) {
        djEnabled = enabled
        if (!enabled) {
            freeTalkJob?.cancel()
            newsJob?.cancel()
            weatherJob?.cancel()
            skipCurrentTts()
        }
    }

    /** テスト用: nextNewsScript を直接セットする */
    internal fun setNextNewsScriptForTest(items: List<String>) { nextNewsScript = items }

    /** テスト用: nextWeatherScript を直接セットする */
    internal fun setNextWeatherScriptForTest(script: String) { nextWeatherScript = script }

    /** テスト用: isFirstConnection を直接セットする */
    internal fun setFirstConnectionForTest(value: Boolean) { isFirstConnection = value }

    /** テスト用: latestSeenTrackUri を直接セットする */
    internal fun setLatestSeenTrackUriForTest(uri: String?) { latestSeenTrackUri = uri }

    /** 周年対象かどうかを判定し、該当すれば MusicYearInfo を返す。それ以外は null。 */
    private fun anniversaryInfoFor(releaseYear: Int?): io.pocketdj.app.radio.MusicYearInfo? {
        if (releaseYear == null) return null
        if (!radioSettingsStore.settings.radioFeaturesEnabled) return null
        if (!radioSettingsStore.settings.anniversaryTalkEnabled) return null
        val elapsed = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) - releaseYear
        if (elapsed <= 0 || elapsed % 5 != 0) return null
        return musicYearRepository.get(releaseYear)
    }

    fun updateStaleMode(isStale: Boolean) {
        isStaleModeActive = isStale
    }

    // nextTrack は null の場合あり（Web API 未認証時）。その場合も emit して Generating 状態を解除する
    private val _talkFlow = MutableSharedFlow<Pair<TrackInfo?, String>>(replay = 0, extraBufferCapacity = 4)
    val talkFlow: SharedFlow<Pair<TrackInfo?, String>> = _talkFlow.asSharedFlow()

    /** トークがキャッシュされているトラックのキー集合。背景生成完了の通知に使用 */
    val cachedTrackKeysFlow: StateFlow<Set<String>> = talkCache.keysFlow

    /** TTS再生中の状態。null=再生なし、非null=再生中（text=読み上げ文、nextTrack=直後に再生される曲） */
    data class TtsPlaybackState(val text: String, val nextTrack: TrackInfo?)
    private val _ttsStateFlow = MutableStateFlow<TtsPlaybackState?>(null)
    val ttsStateFlow: StateFlow<TtsPlaybackState?> = _ttsStateFlow.asStateFlow()

    /** キャッシュ済みトークを覗き見る（再生消費しない）。L1→L2の順で探す。キャッシュミス時は null */
    suspend fun peekCachedTalk(uri: String, title: String, artist: String): String? {
        val key = uri.takeIf { it.isNotBlank() } ?: "$title::$artist"
        return talkCache.getByKey(key) ?: persistentTalkCache.get(key)
    }

    /**
     * Spotify接続・trackFlow購読を開始し、パイプラインを起動する。
     * 既に動作中の場合は何もしない。失敗時は5秒後にリトライする。
     */
    fun start() {
        if (pipelineJob?.isActive == true) return
        pipelineJob = scope.launch {
            // LLM起動完了を待ってフォールバックキャッシュを再生成
            launch { onLlmReady() }

            while (isActive) {
                try {
                    Log.d(TAG, "Spotify接続開始")
                    spotifyService.connect()
                    Log.d(TAG, "Spotify接続完了")
                    isFirstConnection = true
                    coroutineScope {
                        val trackingScope = this
                        // 切断を検知したらスコープをキャンセルして再接続ループへ
                        launch {
                            spotifyService.connectionLostFlow.first()
                            Log.w(TAG, "Spotify App Remote 切断を検知: 再接続します")
                            trackingScope.cancel()
                        }
                        // trackFlow を並行購読して最新 URI を追跡（スキップ済み検知用）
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
                    delay(5_000)
                } catch (e: CancellationException) {
                    // pipelineJob 自体がキャンセルされた場合は再スロー
                    if (!isActive) throw e
                    // coroutineScope 内の切断検知キャンセルはリトライ
                    Log.w(TAG, "Spotify切断による再接続: 5秒後にリトライ")
                    spotifyService.disconnect()
                    delay(5_000)
                } catch (e: Exception) {
                    Log.e(TAG, "パイプラインエラー: 5秒後にリトライ", e)
                    spotifyService.disconnect()
                    delay(5_000)
                }
            }
        }
    }

    /**
     * LLM起動完了を待ち、フォールバックとしてキャッシュされたトークを再生成する。
     * 起動完了が先に来た場合（fallbackKeys が空）は何もしない。
     */
    private suspend fun onLlmReady() {
        talkGeneratorService.isReadyFlow.filter { it }.first()
        if (fallbackKeys.isEmpty()) {
            Log.d(TAG, "LLM起動完了: フォールバックなし")
            return
        }
        Log.d(TAG, "LLM起動完了: フォールバック${fallbackKeys.size}件を再生成")
        val keysToRegen = fallbackKeys.toSet()
        fallbackKeys.clear()

        val queue = try {
            spotifyService.getQueue()
        } catch (e: Exception) {
            Log.w(TAG, "LLM起動後キュー取得失敗: ${e.message}")
            return
        }
        for (track in queue) {
            if (!currentCoroutineContext().isActive) break
            val key = keyOf(track)
            if (key !in keysToRegen) continue
            if (talkCache.getByKey(key) == null) continue  // 既にキャッシュ削除済み
            talkCache.remove(track)
            Log.d(TAG, "フォールバック再生成: ${track.title}")
            val meta = withTimeoutOrNull(META_FETCH_TIMEOUT_MS) {
                musicMetaClient.fetch(track.title, track.artist, track.releaseYear)
            }
            val richContext = wikipediaTrackCache.get(track.title, track.artist)
                ?: withTimeoutOrNull(WIKI_FETCH_TIMEOUT_MS) {
                    wikipediaClient.fetchTrackContext(
                            title = track.title,
                            artist = track.artist,
                            artistJaName = meta?.artistJaName,
                            country = meta?.artistCountry,
                        )
                }?.also { wikipediaTrackCache.put(track.title, track.artist, it) }
            val talk = talkGeneratorService.generateTalkDeduped(key, track, meta, richContext)
            if (currentCoroutineContext().isActive) {
                talkCache.put(track, talk)
                persistentTalkCache.put(keyOf(track), talk)
                Log.d(TAG, "フォールバック再生成完了: ${track.title} (richContext=${richContext != null})")
            }
        }
    }

    /**
     * 曲Aの再生開始時に次曲以降の情報を取得してトークを先読み生成する。
     * LLM未準備時はメタ・Wikipedia取得をスキップしてフォールバックを即返す。
     * 1曲目は必須生成（talkFlow emit あり）、2〜3曲目はバックグラウンドでキャッシュに積む。
     */
    fun onTrackStarted(currentTrack: TrackInfo) {
        // 直近アーティスト更新（MAX 5件）
        if (currentTrack.artist.isNotBlank()) {
            if (recentArtists.size >= 5) recentArtists.removeFirst()
            recentArtists.addLast(currentTrack.artist)
        }

        prefetchJob?.cancel()
        prefetchJob = scope.launch {
            Log.d(TAG, "キュー取得開始 (再生中: ${currentTrack.title})")
            val queue = spotifyService.getQueue()
            // invalidateExcept を廃止: Web API キューと実際の再生順が乖離する場合に
            // スリープ前に正しく生成されたキャッシュまで消してしまう問題があるため。
            // MAX_SIZE=5 の自然な押し出し + TTL 30分で十分管理できる。

            val nextTrack = queue.firstOrNull()
            if (nextTrack == null) Log.d(TAG, "次曲情報なし (Web API 未認証?): フォールバック紹介を使用")
            queue.forEach { t -> t.releaseYear?.let { yr -> trackYearMap[t.uri] = yr } }
            val trackForTalk = nextTrack ?: currentTrack

            // 1曲目（必須）: キャッシュヒットなら即使用、ミスなら生成
            val cached = talkCache.get(trackForTalk)
            val talk = if (cached != null) {
                Log.d(TAG, "キャッシュヒット: ${trackForTalk.title}")
                cached
            } else if (!talkGeneratorService.isReady) {
                Log.d(TAG, "LLM未準備: メタ取得スキップ → フォールバック: ${trackForTalk.title}")
                talkGeneratorService.generateTalk(trackForTalk).also {
                    talkCache.put(trackForTalk, it)
                    fallbackKeys.add(keyOf(trackForTalk))
                }
            } else {
                val meta = withTimeoutOrNull(META_FETCH_TIMEOUT_MS) {
                    musicMetaClient.fetch(trackForTalk.title, trackForTalk.artist, trackForTalk.releaseYear)
                }
                val richContext = wikipediaTrackCache.get(trackForTalk.title, trackForTalk.artist)
                    ?: withTimeoutOrNull(WIKI_FETCH_TIMEOUT_MS) {
                        wikipediaClient.fetchTrackContext(
                            title = trackForTalk.title,
                            artist = trackForTalk.artist,
                            artistJaName = meta?.artistJaName,
                            country = meta?.artistCountry,
                        )
                    }?.also { wikipediaTrackCache.put(trackForTalk.title, trackForTalk.artist, it) }
                meta?.tags?.let { recentTags.addAll(it) }
                Log.d(TAG, "先読み生成開始: ${trackForTalk.title} (meta=${meta != null}, jaName=${meta?.artistJaName}, richContext=${richContext?.length}文字)")
                val trackYear = trackForTalk.releaseYear ?: trackYearMap[trackForTalk.uri]
                talkGeneratorService.generateTalkDeduped(keyOf(trackForTalk), trackForTalk, meta, richContext, anniversaryInfoFor(trackYear)).also {
                    talkCache.put(trackForTalk, it)
                    persistentTalkCache.put(keyOf(trackForTalk), it)
                }
            }
            Log.d(TAG, "先読み完了: $talk")
            _talkFlow.emit(nextTrack to talk)

            // 2〜3曲目（バックグラウンド）
            for (upcoming in queue.drop(1).take(2)) {
                if (!isActive) break
                if (talkCache.get(upcoming) != null) {
                    Log.d(TAG, "バックグラウンドスキップ (キャッシュ済み): ${upcoming.title}")
                    continue
                }
                if (!talkGeneratorService.isReady) {
                    Log.d(TAG, "LLM未準備: バックグラウンドフォールバック: ${upcoming.title}")
                    val fallback = talkGeneratorService.generateTalk(upcoming)
                    if (isActive) {
                        talkCache.put(upcoming, fallback)
                        fallbackKeys.add(keyOf(upcoming))
                    }
                    continue
                }
                Log.d(TAG, "バックグラウンド生成開始: ${upcoming.title}")
                val bgMeta = withTimeoutOrNull(META_FETCH_TIMEOUT_MS) {
                    musicMetaClient.fetch(upcoming.title, upcoming.artist, upcoming.releaseYear)
                }
                val bgRichContext = wikipediaTrackCache.get(upcoming.title, upcoming.artist)
                    ?: withTimeoutOrNull(WIKI_FETCH_TIMEOUT_MS) {
                        wikipediaClient.fetchTrackContext(
                            title = upcoming.title,
                            artist = upcoming.artist,
                            artistJaName = bgMeta?.artistJaName,
                            country = bgMeta?.artistCountry,
                        )
                    }?.also { wikipediaTrackCache.put(upcoming.title, upcoming.artist, it) }
                bgMeta?.tags?.let { recentTags.addAll(it) }
                val upcomingYear = upcoming.releaseYear ?: trackYearMap[upcoming.uri]
                val bgTalk = talkGeneratorService.generateTalkDeduped(keyOf(upcoming), upcoming, bgMeta, bgRichContext, anniversaryInfoFor(upcomingYear))
                if (isActive) {
                    talkCache.put(upcoming, bgTalk)
                    persistentTalkCache.put(keyOf(upcoming), bgTalk)
                    Log.d(TAG, "バックグラウンド生成完了: ${upcoming.title}")
                }

            }

            if (djEnabled) {
                // ニュース事前生成
                if (newsScheduler.shouldInsert(radioSettingsStore.settings) != null && nextNewsScript == null) {
                    newsJob?.cancel()
                    newsJob = launch { generateNextNews() }
                }

                // 天気予報事前生成
                if (weatherScheduler.shouldInsert(radioSettingsStore.settings) != null && nextWeatherScript == null) {
                    weatherJob?.cancel()
                    weatherJob = launch { generateNextWeatherScript() }
                }

                // フリートーク背景生成（インターバルが来てから生成することで時間帯コンテンツのずれを防ぐ）
                val ftSettings = radioSettingsStore.settings
                if (ftSettings.radioFeaturesEnabled && ftSettings.freeTalkEnabled && talkGeneratorService.isReady
                    && nextFreeTalk == null && freeTalkScheduler.shouldInsert(ftSettings)) {
                    freeTalkJob?.cancel()
                    freeTalkJob = launch { generateNextFreeTalk() }
                }
            }

            // キュー・最近再生アーティストの Wikipedia をバックグラウンドでキャッシュ
            val artistsToCache = (queue.map { it.artist } + recentArtists.toList())
                .filter { it.isNotBlank() }
                .distinct()
            if (artistsToCache.isNotEmpty()) {
                launch { prefetchArtistWikipedia(artistsToCache) }
            }
        }
    }

    /**
     * 未キャッシュのアーティスト Wikipedia コンテキストをバックグラウンドで取得・保存する。
     * メイン先読みをブロックしないよう launch {} から呼ぶこと。
     */
    private suspend fun prefetchArtistWikipedia(artistNames: List<String>) {
        for (name in artistNames) {
            if (!currentCoroutineContext().isActive) break
            if (wikipediaArtistCache.contains(name)) continue
            try {
                val ctx = withTimeoutOrNull(WIKI_FETCH_TIMEOUT_MS) {
                    wikipediaClient.fetchArtistContext(name)
                }
                if (ctx != null) {
                    wikipediaArtistCache.put(name, ctx)
                    Log.d(TAG, "WikipediaArtistCache 保存: $name")
                } else {
                    Log.d(TAG, "WikipediaArtistCache: 記事なし $name")
                }
            } catch (e: Exception) {
                Log.w(TAG, "WikipediaArtistCache フェッチ失敗: $name - ${e.message}")
            }
        }
    }

    private suspend fun generateNextFreeTalk() {
        val cal = java.util.Calendar.getInstance()
        val weekdays = listOf("日", "月", "火", "水", "木", "金", "土")
        val weekday = weekdays[cal.get(java.util.Calendar.DAY_OF_WEEK) - 1]
        val month = cal.get(java.util.Calendar.MONTH) + 1
        val day = cal.get(java.util.Calendar.DAY_OF_MONTH)
        val hour = cal.get(java.util.Calendar.HOUR_OF_DAY)
        val season = when (month) {
            in 3..5  -> "春"
            in 6..8  -> "夏"
            in 9..11 -> "秋"
            else     -> "冬"
        }
        // テーマ・アングルをKotlin側で決定（素材がないテーマは候補から除外）
        val historyThemes = freeTalkThemeHistory.getAvailableThemes()
        val preferredThemes = historyThemes.filter { theme ->
            when (theme) {
                io.pocketdj.app.radio.FreeTalkTheme.ARTIST -> recentArtists.isNotEmpty()
                io.pocketdj.app.radio.FreeTalkTheme.GENRE  -> recentTags.isNotEmpty()
                else -> true
            }
        }
        // 全テーマ消化でフィルター後が空になった場合は未フィルターリストで選ぶ（DAILY_LIFE固定ループを防ぐ）
        val availableThemes = preferredThemes.ifEmpty { historyThemes }
        Log.d(TAG, "FreeTalk historyThemes=${historyThemes.map{it.name}}, availableThemes=${availableThemes.map{it.name}}")
        val selectedTheme = availableThemes.randomOrNull() ?: io.pocketdj.app.radio.FreeTalkTheme.DAILY_LIFE

        // 時間帯・曜日に合わないアングルを除外するヘルパー
        fun angleFor(theme: io.pocketdj.app.radio.FreeTalkTheme): String? =
            if (theme == io.pocketdj.app.radio.FreeTalkTheme.TIME_OF_DAY) {
                io.pocketdj.app.radio.timeOfDayAngles(hour, weekday).randomOrNull()
            } else {
                val raw = freeTalkThemeHistory.getAvailableAngles(theme)
                val weekdaySeedsMap = when (theme) {
                    io.pocketdj.app.radio.FreeTalkTheme.DAILY_LIFE  -> io.pocketdj.app.radio.DAILY_LIFE_WEEKDAY_SEEDS
                    io.pocketdj.app.radio.FreeTalkTheme.MUSIC_RADIO -> io.pocketdj.app.radio.MUSIC_RADIO_WEEKDAY_SEEDS
                    io.pocketdj.app.radio.FreeTalkTheme.HABIT       -> io.pocketdj.app.radio.HABIT_WEEKDAY_SEEDS
                    else -> null
                }
                val filtered = if (weekdaySeedsMap != null) {
                    // 朝専用・夜専用・曜日専用シードを時間帯・曜日でフィルター
                    raw.filter { seed ->
                        when {
                            theme == io.pocketdj.app.radio.FreeTalkTheme.DAILY_LIFE &&
                                seed in io.pocketdj.app.radio.DAILY_LIFE_MORNING_ONLY_SEEDS -> hour in 5..10
                            theme == io.pocketdj.app.radio.FreeTalkTheme.DAILY_LIFE &&
                                seed in io.pocketdj.app.radio.DAILY_LIFE_NIGHT_ONLY_SEEDS   -> hour >= 19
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

        // artistContext は ARTIST / MUSIC_MEMORY テーマ選択時に取得
        // 選択順: recentArtists（最新順・直前除外）→ キャッシュ全体（直前除外・shuffled）→ 全員（graceful degradation）
        var resolvedArtistName: String? = null
        val artistContext = if (selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.ARTIST ||
                                selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.MUSIC_MEMORY) {
            val allCached = wikipediaArtistCache.getAllArtistNames()
            val recentSet = recentArtists.toSet()
            val recentCandidates = recentArtists.reversed().filter { it != lastUsedArtistForTalk }
            val otherCandidates = allCached
                .filter { it !in recentSet && it != lastUsedArtistForTalk }
                .shuffled()
            // 全候補がゼロ（アーティストが1人しかいない等）はlastUsed制限を外して再試行
            val searchList = (recentCandidates + otherCandidates).ifEmpty {
                (recentArtists.reversed() + allCached.shuffled()).distinct()
            }

            var selectedArtist: String? = null
            val cachedContext = searchList.firstNotNullOfOrNull { artist ->
                wikipediaArtistCache.get(artist)?.also { selectedArtist = artist }
            }
            if (cachedContext != null) {
                lastUsedArtistForTalk = selectedArtist
                resolvedArtistName = selectedArtist
                Log.d(TAG, "ARTISTテーマ: Wikipedia キャッシュヒット (artist=$selectedArtist)")
                cachedContext
            } else {
                val topArtist = recentArtists.lastOrNull()
                if (topArtist != null) {
                    withTimeoutOrNull(WIKI_FETCH_TIMEOUT_MS) {
                        wikipediaClient.fetchArtistContext(topArtist)?.also { ctx ->
                            wikipediaArtistCache.put(topArtist, ctx)
                            lastUsedArtistForTalk = topArtist
                            resolvedArtistName = topArtist
                        }
                    }
                } else null
            }
        } else null

        // ARTISTテーマで参考情報が取れなかった場合は別テーマに切り替え
        // ARTIST を使用済みに記録して次回の繰り返し選択を防ぐ
        val effectiveTheme: io.pocketdj.app.radio.FreeTalkTheme
        val effectiveAngle: String?
        val artistBasedTheme = selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.ARTIST ||
                               selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.MUSIC_MEMORY
        if (artistBasedTheme && artistContext == null) {
            freeTalkThemeHistory.recordTheme(selectedTheme.name, null)
            val fallback = availableThemes
                .filter { it != io.pocketdj.app.radio.FreeTalkTheme.ARTIST &&
                          it != io.pocketdj.app.radio.FreeTalkTheme.MUSIC_MEMORY }
                .randomOrNull() ?: io.pocketdj.app.radio.FreeTalkTheme.DAILY_LIFE
            effectiveTheme = fallback
            effectiveAngle = angleFor(fallback)
            Log.d(TAG, "${selectedTheme.name}テーマ参考情報なし → フォールバック: ${fallback.name}（${selectedTheme.name}使用済みに記録）")
        } else {
            effectiveTheme = selectedTheme
            effectiveAngle = selectedAngle
        }

        // 天気素材: SEASON / FOOD / DAILY_LIFE / TIME_OF_DAY / WEATHER_MOOD テーマで取得
        val weatherMaterial = when (effectiveTheme) {
            io.pocketdj.app.radio.FreeTalkTheme.SEASON,
            io.pocketdj.app.radio.FreeTalkTheme.FOOD,
            io.pocketdj.app.radio.FreeTalkTheme.DAILY_LIFE,
            io.pocketdj.app.radio.FreeTalkTheme.TIME_OF_DAY,
            io.pocketdj.app.radio.FreeTalkTheme.WEATHER_MOOD -> {
                val loc = io.pocketdj.app.radio.prefectureByKey(
                    radioSettingsStore.settings.weatherLocationKey
                )
                withTimeoutOrNull(10_000L) {
                    weatherRepository.fetchCurrent(loc.lat, loc.lon, loc.name)
                }?.toMaterialText()
            }
            else -> null
        }

        // 節気素材: SOLAR_TERMS テーマで今日/直近の二十四節気を取得
        val solarTermMaterial = if (effectiveTheme == io.pocketdj.app.radio.FreeTalkTheme.SOLAR_TERMS) {
            io.pocketdj.app.radio.getTodaySolarTerm(month, day)
                ?.let { term -> "二十四節気「${term.name}」（${term.description}）" }
        } else null

        // 記念日素材: ANNIVERSARY テーマで Wikipedia 日付記事を取得
        val anniversaryMaterial = if (effectiveTheme == io.pocketdj.app.radio.FreeTalkTheme.ANNIVERSARY) {
            wikipediaDayCache.get(month, day)
                ?: withTimeoutOrNull(WIKI_FETCH_TIMEOUT_MS) {
                    wikipediaClient.fetchDayArticle(month, day)
                }?.also { wikipediaDayCache.put(month, day, it) }
        } else null

        // チャート素材: MUSIC_RADIO テーマで iTunes Top5 を取得
        val chartMaterial = if (effectiveTheme == io.pocketdj.app.radio.FreeTalkTheme.MUSIC_RADIO) {
            withTimeoutOrNull(5_000L) { itunesChartRepository.fetchTopSongs() }
                ?.toChartMaterialText()
        } else null

        val material = anniversaryMaterial ?: chartMaterial ?: solarTermMaterial ?: weatherMaterial
        Log.d(TAG, "FreeTalk material: weather=${weatherMaterial != null}, anniversary=${anniversaryMaterial != null}, chart=${chartMaterial != null}, solarTerm=${solarTermMaterial != null}, effective=${material != null}")

        // ANNIVERSARY / MUSIC_RADIO はプロンプト構成上、日付告知が必須
        val forceDate = (effectiveTheme == io.pocketdj.app.radio.FreeTalkTheme.ANNIVERSARY ||
            effectiveTheme == io.pocketdj.app.radio.FreeTalkTheme.MUSIC_RADIO) && material != null
        val ctx = TalkGeneratorService.FreeTalkContext(
            weekday = weekday,
            month = month,
            day = day,
            season = season,
            hour = hour,
            recentArtists = recentArtists.toList(),
            recentGenres = recentTags.take(10),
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

    /**
     * 曲A終了・曲B開始時に呼ばれる。
     * startingTrack（B）のトークを使い Spotify を一時停止→TTS再生→Spotify再開する。
     * キャッシュヒット時は即座に使用、ミス時はリアルタイム生成（タイムアウト短め）して紹介する。
     */
    suspend fun onTrackEnded(startingTrack: TrackInfo) {
        prefetchJob?.cancel()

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
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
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
                ttsService.speak(newsSlot.intro, timeoutMs = 15_000L)
                newsItems.forEach { item ->
                    ttsService.speak(item, timeoutMs = 30_000L)
                }
                ttsService.speak(NEWS_OUTRO, timeoutMs = 15_000L)
            } finally {
                newsUserJob.cancel()
                _ttsStateFlow.value = null
                freeTalkBgmPlayer.fadeOut()
            }
            paused = true
            if (stoppedByUser) return
        }

        // 天気予報挿入チェック（ニュース済みの曲間は次回に持ち越す）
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
                    ttsService.speak(weatherScript, timeoutMs = 30_000L)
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
                val openingCompleted = ttsService.speak(opening, timeoutMs = 15_000L)
                if (openingCompleted) {
                    val mainCompleted = ttsService.speak(ft.text, timeoutMs = 300_000L)
                    Log.d(TAG, "フリートークTTS完了")
                    if (mainCompleted) {
                        ttsService.speak(FREE_TALK_CLOSING, timeoutMs = 15_000L)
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
            // resume() は呼ばない: 続く曲紹介TTS処理が一時停止状態のまま引き継ぐ
            paused = true
            if (stoppedByUser) return
        }
        var talk = talkCache.get(startingTrack)
            ?: persistentTalkCache.get(keyOf(startingTrack))?.also {
                Log.d(TAG, "永続キャッシュヒット: ${startingTrack.title}")
            }

        val releaseYear = startingTrack.releaseYear ?: trackYearMap[startingTrack.uri]
        val musicYearInfo = anniversaryInfoFor(releaseYear)

        if (talk == null) {
            if (isStaleModeActive) {
                Log.d(TAG, "ステールモード+キャッシュミス: ${startingTrack.title} - フォールバック即再生")
                talk = talkGeneratorService.generateTalkDeduped(keyOf(startingTrack), startingTrack, musicYearInfo = musicYearInfo)
                backgroundLlmAndPersist(startingTrack)
            } else if (!talkGeneratorService.isReady) {
                Log.d(TAG, "キャッシュミス+LLM未準備: ${startingTrack.title} - 紹介スキップ")
                if (paused) spotifyService.resume()
                return
            } else {
                Log.d(TAG, "キャッシュミス: ${startingTrack.title} - フォールバック即再生")
                talk = talkGeneratorService.generateTalkDeduped(keyOf(startingTrack), startingTrack, musicYearInfo = musicYearInfo)
                backgroundLlmAndPersist(startingTrack)
            }
        }

        talkCache.remove(startingTrack)

        val playlistName = try { spotifyService.getCurrentPlaylistName() } catch (e: Exception) { null }
        val radioText = radioPerformanceService.buildAnnouncement(
            radioSettingsStore.settings,
            playlistName,
        )

        val elapsed = releaseYear?.let {
            java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) - it
        } ?: 0
        val anniversaryText = if (musicYearInfo != null && releaseYear != null) {
            radioPerformanceService.buildAnniversaryText(
                radioSettingsStore.settings, releaseYear, elapsed, musicYearInfo
            )
        } else null

        val fullText = if (anniversaryText != null) {
            // 紹介文（締め言葉除去）＋ アニバーサリー ＋ 締め文章
            val talkWithoutTail = talk?.trimEnd()?.let { t ->
                listOf("それではお聞きください。", "どうぞお聞きください。", "どうぞ。")
                    .fold(t) { acc, suffix -> if (acc.endsWith(suffix)) acc.dropLast(suffix.length).trimEnd() else acc }
            }
            val tail = talkGeneratorService.randomDjTail()
            listOf(radioText, talkWithoutTail.takeIf { !it.isNullOrBlank() }, anniversaryText + tail)
                .filterNotNull().joinToString("　")
        } else {
            // 通常: radioText ＋ talk（締め文章込み）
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

    /** TTS読み上げを中断してすぐに次曲を再生する。speak() が onStop コールバック経由で正常終了する。 */
    fun skipCurrentTts() {
        ttsService.stopSpeaking()
    }

    /**
     * ステールモード時のキャッシュミスで呼ばれる。再生をブロックせずLLMを生成し永続キャッシュに保存する。
     * LLM未準備の場合は準備完了を待ってから生成する。
     */
    private fun backgroundLlmAndPersist(track: TrackInfo) {
        scope.launch {
            if (!talkGeneratorService.isReady) {
                Log.d(TAG, "ステール裏生成: LLM準備待ち (${track.title})")
                talkGeneratorService.isReadyFlow.filter { it }.first()
            }
            Log.d(TAG, "ステール裏生成開始: ${track.title}")
            val meta = withTimeoutOrNull(META_FETCH_TIMEOUT_MS) {
                musicMetaClient.fetch(track.title, track.artist, track.releaseYear)
            }
            val richContext = wikipediaTrackCache.get(track.title, track.artist)
                ?: withTimeoutOrNull(WIKI_FETCH_TIMEOUT_MS) {
                    wikipediaClient.fetchTrackContext(
                        title = track.title,
                        artist = track.artist,
                        artistJaName = meta?.artistJaName,
                        country = meta?.artistCountry,
                    )
                }?.also { wikipediaTrackCache.put(track.title, track.artist, it) }
            val talk = talkGeneratorService.generateTalk(track, meta, richContext)
            persistentTalkCache.put(keyOf(track), talk)
            Log.d(TAG, "ステール裏生成完了: ${track.title}")
        }
    }

    private suspend fun generateNextNews() {
        val headlines = kotlinx.coroutines.withTimeoutOrNull(10_000L) {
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

    fun cancel() {
        pipelineJob?.cancel()
        prefetchJob?.cancel()
        freeTalkJob?.cancel()
        newsJob?.cancel()
        weatherJob?.cancel()
        freeTalkBgmPlayer.release()
        context.unregisterReceiver(noisyReceiver)
    }

    private fun keyOf(track: TrackInfo) =
        track.uri.takeIf { it.isNotBlank() } ?: "${track.title}::${track.artist}"
}
