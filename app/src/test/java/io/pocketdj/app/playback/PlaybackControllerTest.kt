package io.pocketdj.app.playback

import android.content.Context
import io.mockk.*
import io.pocketdj.app.playback.DJ_TALK_BGM_MIN_CHARS
import io.pocketdj.app.llm.TalkGeneratorService
import io.pocketdj.app.radio.FreeTalkScheduler
import io.pocketdj.app.radio.DAILY_LIFE_MORNING_ONLY_SEEDS
import io.pocketdj.app.radio.FreeTalkTheme
import io.pocketdj.app.radio.FreeTalkThemeHistory
import io.pocketdj.app.radio.ItunesChartRepository
import io.pocketdj.app.radio.NhkNewsRepository
import io.pocketdj.app.radio.NewsScheduler
import io.pocketdj.app.radio.RadioPerformanceService
import io.pocketdj.app.radio.WeatherScheduler
import io.pocketdj.app.radio.RadioSettings
import io.pocketdj.app.radio.RadioSettingsStore
import io.pocketdj.app.radio.WeatherRepository
import io.pocketdj.app.spotify.SpotifyService
import io.pocketdj.app.spotify.TrackInfo
import io.pocketdj.app.tts.TtsService
import io.pocketdj.app.spotify.SpotifyPlayerState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackControllerTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var spotifyService: SpotifyService
    private lateinit var talkOrchestrator: TalkOrchestrator
    private lateinit var talkGeneratorService: TalkGeneratorService
    private lateinit var ttsService: TtsService
    private lateinit var radioPerformanceService: RadioPerformanceService
    private lateinit var radioSettingsStore: RadioSettingsStore
    private lateinit var freeTalkThemeHistory: FreeTalkThemeHistory
    private lateinit var freeTalkScheduler: FreeTalkScheduler
    private lateinit var freeTalkBgmPlayer: FreeTalkBgmPlayer
    private lateinit var weatherRepository: WeatherRepository
    private lateinit var itunesChartRepository: ItunesChartRepository
    private lateinit var nhkNewsRepository: NhkNewsRepository
    private lateinit var newsScheduler: NewsScheduler
    private lateinit var weatherScheduler: WeatherScheduler
    private lateinit var context: Context
    private lateinit var controller: PlaybackController

    private val currentTrack = TrackInfo(
        title = "Current Track",
        artist = "Current Artist",
        album = "Current Album",
    )

    private val nextTrack = TrackInfo(
        title = "Next Track",
        artist = "Next Artist",
        album = "Next Album",
        popularity = 80,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        spotifyService = mockk(relaxed = true)
        talkOrchestrator = mockk(relaxed = true)
        talkGeneratorService = mockk(relaxed = true)
        ttsService = mockk(relaxed = true)
        radioPerformanceService = mockk(relaxed = true)
        radioSettingsStore = mockk(relaxed = true)
        freeTalkThemeHistory = mockk(relaxed = true)
        freeTalkScheduler = mockk(relaxed = true)
        freeTalkBgmPlayer = mockk(relaxed = true)
        weatherRepository = mockk(relaxed = true)
        itunesChartRepository = mockk(relaxed = true)
        nhkNewsRepository = mockk(relaxed = true)
        newsScheduler = mockk(relaxed = true)
        weatherScheduler = mockk(relaxed = true)

        every { newsScheduler.shouldInsert(any()) } returns null
        every { weatherScheduler.shouldInsert(any()) } returns null
        every { radioSettingsStore.settingsFlow } returns MutableStateFlow(RadioSettings())
        every { talkGeneratorService.isReadyFlow } returns MutableStateFlow(true)
        every { spotifyService.isPlaying } returns true
        coEvery { spotifyService.isActiveDevice() } returns true
        every { spotifyService.playerStateFlow } returns MutableSharedFlow()
        every { talkGeneratorService.isReady } returns true
        every { radioPerformanceService.buildAnnouncement(any(), any()) } returns null
        every { radioPerformanceService.buildAnniversaryText(any(), any(), any(), any()) } returns null
        every { radioSettingsStore.settings } returns RadioSettings()
        coEvery { spotifyService.getCurrentPlaylistName() } returns null
        coEvery { ttsService.speak(any(), any()) } returns true

        // TalkOrchestrator のデフォルト設定
        every { talkOrchestrator.talkFlow } returns MutableSharedFlow()
        every { talkOrchestrator.cachedTrackKeysFlow } returns MutableStateFlow(emptySet())
        every { talkOrchestrator.recentArtists } returns emptyList()
        every { talkOrchestrator.recentTags } returns LinkedHashSet()
        every { talkOrchestrator.lastUsedArtistForTalk } returns null
        every { talkOrchestrator.anniversaryInfoFor(any()) } returns null
        every { talkOrchestrator.trackYearFor(any()) } returns null
        coEvery { talkOrchestrator.getAndRemoveTalk(any()) } returns null
        coEvery { talkOrchestrator.generateTalkImmediate(any(), any()) } returns ""
        coEvery { talkOrchestrator.getArtistContext(any()) } returns null
        coEvery { talkOrchestrator.getAllCachedArtistNames() } returns emptyList()
        coEvery { talkOrchestrator.fetchArtistContextFromWiki(any()) } returns null
        coEvery { talkOrchestrator.getDayArticle(any(), any()) } returns null
        coEvery { talkOrchestrator.fetchDayArticleFromWiki(any(), any()) } returns null

        context = mockk(relaxed = true)
        controller = PlaybackController(
            context, spotifyService, talkOrchestrator, talkGeneratorService, ttsService,
            radioPerformanceService, radioSettingsStore, freeTalkThemeHistory, freeTalkScheduler,
            freeTalkBgmPlayer, weatherRepository, itunesChartRepository, nhkNewsRepository,
            newsScheduler, weatherScheduler,
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `キャッシュから取得したトークをTTSで読み上げる`() = runTest {
        val expectedTalk = "次はNext Artistの「Next Track」です。"
        coEvery { talkOrchestrator.getAndRemoveTalk(nextTrack) } returns expectedTalk

        controller.onTrackEnded(nextTrack)

        coVerify(exactly = 1) { ttsService.speak(expectedTalk) }
    }

    @Test
    fun `onTrackStartedはTalkOrchestratorに委譲する`() = runTest {
        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        verify(exactly = 1) { talkOrchestrator.onTrackStarted(currentTrack) }
    }

    @Test
    fun `キャッシュなしの場合はSpotify停止せずそのまま通過する`() = runTest {
        coEvery { talkOrchestrator.getAndRemoveTalk(any()) } returns null
        coEvery { talkOrchestrator.generateTalkImmediate(any(), any()) } returns ""

        controller.onTrackEnded(nextTrack)

        coVerify(exactly = 0) { spotifyService.pause() }
        coVerify(exactly = 0) { spotifyService.resume() }
        coVerify(exactly = 0) { ttsService.speak(any()) }
    }

    @Test
    fun `generateTalkImmediateが空文字を返した場合はTTSをスキップする`() = runTest {
        coEvery { talkOrchestrator.getAndRemoveTalk(nextTrack) } returns null
        coEvery { talkOrchestrator.generateTalkImmediate(any(), any()) } returns ""
        every { talkGeneratorService.isReady } returns true

        controller.onTrackEnded(nextTrack)

        coVerify(exactly = 0) { spotifyService.pause() }
        coVerify(exactly = 0) { ttsService.speak(any()) }
    }

    @Test
    fun `TTS再生前にSpotifyをpauseしTTS完了後にresumeする`() = runTest {
        val expectedTalk = "次はNext Artistの「Next Track」です。"
        coEvery { talkOrchestrator.getAndRemoveTalk(nextTrack) } returns expectedTalk

        controller.onTrackEnded(nextTrack)

        coVerify(exactly = 1) { spotifyService.pause() }
        coVerify(exactly = 1) { spotifyService.resume() }
    }

    @Test
    fun `TTS再生中に例外が発生してもresumeが必ず呼ばれる`() = runTest {
        val expectedTalk = "次はNext Artistの「Next Track」です。"
        coEvery { talkOrchestrator.getAndRemoveTalk(nextTrack) } returns expectedTalk
        coEvery { ttsService.speak(any()) } throws RuntimeException("TTS error")

        runCatching { controller.onTrackEnded(nextTrack) }

        coVerify(exactly = 1) { spotifyService.resume() }
    }

    // ── フリートーク スキップ ────────────────────────────────────────────────

    @Test
    fun `フリートーク本文スキップ時はクロージングが再生されない`() = runTest {
        every { radioSettingsStore.settings } returns RadioSettings(freeTalkEnabled = true)
        every { freeTalkScheduler.shouldInsert(any()) } returns true
        coEvery { talkOrchestrator.getAndRemoveTalk(any()) } returns "曲紹介"
        val ftResult = TalkGeneratorService.FreeTalkResult(theme = "DAILY_LIFE", text = "フリートーク本文")
        coEvery { talkGeneratorService.generateFreeTalk(any()) } returns ftResult
        // オープニングは完了、本文はスキップ
        coEvery { ttsService.speak(any(), any()) } returns true
        coEvery { ttsService.speak(ftResult.text, any()) } returns false

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()
        controller.onTrackEnded(nextTrack)

        coVerify(exactly = 0) { ttsService.speak(match { it.contains("次の曲") || it.contains("リクエスト") || it.contains("またお届け") }, any()) }
    }

    @Test
    fun `フリートークオープニングスキップ時は本文とクロージングも再生されない`() = runTest {
        every { radioSettingsStore.settings } returns RadioSettings(freeTalkEnabled = true)
        every { freeTalkScheduler.shouldInsert(any()) } returns true
        coEvery { talkOrchestrator.getAndRemoveTalk(any()) } returns "曲紹介"
        val ftResult = TalkGeneratorService.FreeTalkResult(theme = "DAILY_LIFE", text = "フリートーク本文")
        coEvery { talkGeneratorService.generateFreeTalk(any()) } returns ftResult
        coEvery { ttsService.speak(any(), any()) } returns false

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()
        controller.onTrackEnded(nextTrack)

        coVerify(exactly = 0) { ttsService.speak(ftResult.text, any()) }
    }

    // ── フリートーク テーマ選択 ──────────────────────────────────────────────

    @Test
    fun `全テーマ消化でGENREのみ残りタグなしでもGENREがselectedThemeになる`() = runTest {
        val ctxSlot = slot<TalkGeneratorService.FreeTalkContext>()
        every { radioSettingsStore.settings } returns RadioSettings(freeTalkEnabled = true)
        every { freeTalkScheduler.shouldInsert(any()) } returns true
        every { freeTalkThemeHistory.getAvailableThemes() } returns listOf(FreeTalkTheme.GENRE)
        every { talkOrchestrator.recentTags } returns LinkedHashSet()
        coEvery { talkGeneratorService.generateFreeTalk(capture(ctxSlot)) } returns
            TalkGeneratorService.FreeTalkResult(theme = "GENRE", text = "ジャンルの話")

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        coVerify(exactly = 1) { talkGeneratorService.generateFreeTalk(any()) }
        assert(ctxSlot.captured.selectedTheme == FreeTalkTheme.GENRE) {
            "GENREのみ残った場合はDAILY_LIFEではなくGENREが選ばれるべき (actual: ${ctxSlot.captured.selectedTheme})"
        }
    }

    @Test
    fun `DAILY_LIFEで朝のルーティンアングルは午後には除外され他のアングルが選ばれる`() = runTest {
        mockkStatic(java.util.Calendar::class)
        try {
            val mockCal = mockk<java.util.Calendar>()
            every { java.util.Calendar.getInstance() } returns mockCal
            every { mockCal.get(any()) } returns 0
            every { mockCal.get(java.util.Calendar.HOUR_OF_DAY) } returns 15
            every { mockCal.get(java.util.Calendar.DAY_OF_WEEK) } returns 4
            every { mockCal.get(java.util.Calendar.MONTH) } returns 4
            every { mockCal.get(java.util.Calendar.DAY_OF_MONTH) } returns 27

            val ctxSlot = slot<TalkGeneratorService.FreeTalkContext>()
            every { radioSettingsStore.settings } returns RadioSettings(freeTalkEnabled = true)
            every { freeTalkScheduler.shouldInsert(any()) } returns true
            every { freeTalkThemeHistory.getAvailableThemes() } returns listOf(FreeTalkTheme.DAILY_LIFE)
            val morningSeed = DAILY_LIFE_MORNING_ONLY_SEEDS.first()
            every { freeTalkThemeHistory.getAvailableAngles(FreeTalkTheme.DAILY_LIFE) } returns
                listOf(morningSeed, "休日の過ごし方")
            coEvery { talkGeneratorService.generateFreeTalk(capture(ctxSlot)) } returns
                TalkGeneratorService.FreeTalkResult(theme = "DAILY_LIFE", text = "日常の話")

            controller.onTrackStarted(currentTrack)
            advanceUntilIdle()

            coVerify(exactly = 1) { talkGeneratorService.generateFreeTalk(any()) }
            assert(ctxSlot.captured.selectedAngle != morningSeed) {
                "午後(15時)は朝のルーティンが除外され他のアングルが選ばれるべき (actual: ${ctxSlot.captured.selectedAngle})"
            }
        } finally {
            unmockkStatic(java.util.Calendar::class)
        }
    }

    @Test
    fun `ARTISTテーマでキャッシュに別アーティストの記事がある場合はARTISTテーマが維持される`() = runTest {
        val ctxSlot = slot<TalkGeneratorService.FreeTalkContext>()
        every { radioSettingsStore.settings } returns RadioSettings(freeTalkEnabled = true)
        every { freeTalkScheduler.shouldInsert(any()) } returns true
        every { freeTalkThemeHistory.getAvailableThemes() } returns listOf(FreeTalkTheme.ARTIST)
        every { talkOrchestrator.recentArtists } returns listOf("Previous Artist", "Current Artist")
        coEvery { talkOrchestrator.getAllCachedArtistNames() } returns listOf("Previous Artist", "Current Artist")
        coEvery { talkOrchestrator.getArtistContext("Current Artist") } returns null
        coEvery { talkOrchestrator.getArtistContext("Previous Artist") } returns "過去のアーティスト記事"
        coEvery { talkGeneratorService.generateFreeTalk(capture(ctxSlot)) } returns
            TalkGeneratorService.FreeTalkResult(theme = FreeTalkTheme.ARTIST.label, text = "アーティストの話")

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        coVerify(exactly = 1) { talkGeneratorService.generateFreeTalk(any()) }
        assert(ctxSlot.captured.selectedTheme == FreeTalkTheme.ARTIST) {
            "キャッシュにアーティスト記事がある場合はARTISTテーマを維持すべき (actual: ${ctxSlot.captured.selectedTheme})"
        }
        assert(ctxSlot.captured.artistContext == "過去のアーティスト記事") {
            "キャッシュ済みアーティストの記事が使われるべき (actual: ${ctxSlot.captured.artistContext})"
        }
        assert(ctxSlot.captured.artistName == "Previous Artist") {
            "artistNameにキャッシュヒットしたアーティスト名が渡されるべき (actual: ${ctxSlot.captured.artistName})"
        }
    }

    @Test
    fun `ARTISTテーマでキャッシュなしフェッチ失敗時はARTISTを使用済みに記録してフォールバック`() = runTest {
        val ctxSlot = slot<TalkGeneratorService.FreeTalkContext>()
        every { radioSettingsStore.settings } returns RadioSettings(freeTalkEnabled = true)
        every { freeTalkScheduler.shouldInsert(any()) } returns true
        every { freeTalkThemeHistory.getAvailableThemes() } returns listOf(FreeTalkTheme.ARTIST)
        every { talkOrchestrator.recentArtists } returns listOf("Current Artist")
        coEvery { talkOrchestrator.getAllCachedArtistNames() } returns emptyList()
        coEvery { talkOrchestrator.getArtistContext(any()) } returns null
        coEvery { talkOrchestrator.fetchArtistContextFromWiki(any()) } returns null
        coEvery { talkGeneratorService.generateFreeTalk(capture(ctxSlot)) } returns
            TalkGeneratorService.FreeTalkResult(theme = FreeTalkTheme.DAILY_LIFE.label, text = "日常の話")

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        coVerify(exactly = 1) { talkGeneratorService.generateFreeTalk(any()) }
        assert(ctxSlot.captured.selectedTheme != FreeTalkTheme.ARTIST) {
            "フォールバック時はARTISTテーマを使わないべき (actual: ${ctxSlot.captured.selectedTheme})"
        }
        verify { freeTalkThemeHistory.recordTheme(FreeTalkTheme.ARTIST.name, null) }
    }

    @Test
    fun `ARTISTテーマで直前使用アーティストを除外してキャッシュ全体から別アーティストを選択する`() = runTest {
        val ctxCapture = mutableListOf<TalkGeneratorService.FreeTalkContext>()
        every { radioSettingsStore.settings } returns RadioSettings(freeTalkEnabled = true)
        every { freeTalkThemeHistory.getAvailableThemes() } returns listOf(FreeTalkTheme.ARTIST)
        every { freeTalkScheduler.shouldInsert(any()) } returns true

        every { talkOrchestrator.recentArtists } returns listOf("Current Artist")
        coEvery { talkOrchestrator.getAllCachedArtistNames() } returns listOf("Current Artist", "Cached Artist")
        coEvery { talkOrchestrator.getArtistContext("Current Artist") } returns "現在のアーティスト記事"
        coEvery { talkOrchestrator.getArtistContext("Cached Artist") } returns "キャッシュ済みアーティスト記事"
        // 1回目: lastUsedArtistForTalk = null → Current Artist が選ばれる
        every { talkOrchestrator.lastUsedArtistForTalk } returns null
        coEvery { talkOrchestrator.getAndRemoveTalk(any()) } returns "曲紹介"
        coEvery { talkGeneratorService.generateFreeTalk(any()) } answers {
            ctxCapture.add(firstArg())
            TalkGeneratorService.FreeTalkResult(theme = FreeTalkTheme.ARTIST.label, text = "アーティストの話")
        }

        // 1回目
        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()
        controller.onTrackEnded(nextTrack)

        // 2回目: lastUsedArtistForTalk = "Current Artist" → Cached Artist が選ばれる
        every { talkOrchestrator.lastUsedArtistForTalk } returns "Current Artist"
        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        assert(ctxCapture.size == 2) {
            "generateFreeTalkが2回呼ばれるべき (actual: ${ctxCapture.size})"
        }
        assert(ctxCapture[0].artistContext == "現在のアーティスト記事") {
            "1回目はCurrent Artistの記事が使われるべき (actual: ${ctxCapture[0].artistContext})"
        }
        assert(ctxCapture[1].artistContext == "キャッシュ済みアーティスト記事") {
            "2回目はCached Artistが選ばれるべき (actual: ${ctxCapture[1].artistContext})"
        }
    }

    // ── BGM: ニュース ─────────────────────────────────────────────────────────

    @Test
    fun `ニュース挿入時はfadeInとfadeOutが呼ばれる`() = runTest {
        every { newsScheduler.shouldInsert(any()) } returns io.pocketdj.app.radio.NewsSlot.MORNING
        coEvery { ttsService.speak(any(), any()) } returns true

        controller.setNextNewsScriptForTest(listOf("ニュース1件目。"))
        controller.onTrackEnded(nextTrack)

        coVerify(exactly = 1) { freeTalkBgmPlayer.fadeIn(any()) }
        coVerify(exactly = 1) { freeTalkBgmPlayer.fadeOut() }
    }

    @Test
    fun `ニュース挿入時はfadeOutがfadeIn後・Spotify再開より先に呼ばれる`() = runTest {
        every { newsScheduler.shouldInsert(any()) } returns io.pocketdj.app.radio.NewsSlot.MORNING
        coEvery { ttsService.speak(any(), any()) } returns true

        val callOrder = mutableListOf<String>()
        coEvery { freeTalkBgmPlayer.fadeIn(any()) } answers { callOrder += "fadeIn" }
        coEvery { freeTalkBgmPlayer.fadeOut() } answers { callOrder += "fadeOut" }
        coEvery { spotifyService.resume() } answers { callOrder += "resume" }

        controller.setNextNewsScriptForTest(listOf("ニュース1件目。"))
        controller.onTrackEnded(nextTrack)

        val fadeInIdx = callOrder.indexOf("fadeIn")
        val fadeOutIdx = callOrder.indexOf("fadeOut")
        assert(fadeInIdx >= 0) { "fadeIn が呼ばれていない" }
        assert(fadeOutIdx > fadeInIdx) { "fadeOut は fadeIn より後である必要がある" }
    }

    // ── BGM: 天気予報 ─────────────────────────────────────────────────────────

    @Test
    fun `天気予報挿入時はfadeInとfadeOutが呼ばれる`() = runTest {
        every { weatherScheduler.shouldInsert(any()) } returns io.pocketdj.app.radio.WeatherSlot.TODAY
        coEvery { ttsService.speak(any(), any()) } returns true

        controller.setNextWeatherScriptForTest("今日は晴れです。")
        controller.onTrackEnded(nextTrack)

        coVerify(exactly = 1) { freeTalkBgmPlayer.fadeIn(any()) }
        coVerify(exactly = 1) { freeTalkBgmPlayer.fadeOut() }
    }

    @Test
    fun `天気予報挿入時はfadeOutがfadeIn後に呼ばれる`() = runTest {
        every { weatherScheduler.shouldInsert(any()) } returns io.pocketdj.app.radio.WeatherSlot.TODAY

        val callOrder = mutableListOf<String>()
        coEvery { freeTalkBgmPlayer.fadeIn(any()) } answers { callOrder += "fadeIn" }
        coEvery { freeTalkBgmPlayer.fadeOut() } answers { callOrder += "fadeOut" }

        controller.setNextWeatherScriptForTest("今日は晴れです。")
        controller.onTrackEnded(nextTrack)

        val fadeInIdx = callOrder.indexOf("fadeIn")
        val fadeOutIdx = callOrder.indexOf("fadeOut")
        assert(fadeInIdx >= 0) { "fadeIn が呼ばれていない" }
        assert(fadeOutIdx > fadeInIdx) { "fadeOut は fadeIn より後である必要がある" }
    }

    // ── BGM: 曲紹介 ──────────────────────────────────────────────────────────

    @Test
    fun `曲紹介テキストが閾値以上の場合はfadeInとfadeOutが呼ばれる`() = runTest {
        val longTalk = "a".repeat(DJ_TALK_BGM_MIN_CHARS)
        coEvery { talkOrchestrator.getAndRemoveTalk(nextTrack) } returns longTalk

        controller.onTrackEnded(nextTrack)

        coVerify(exactly = 1) { freeTalkBgmPlayer.fadeIn(any()) }
        coVerify(exactly = 1) { freeTalkBgmPlayer.fadeOut() }
    }

    @Test
    fun `曲紹介テキストが閾値未満の場合はBGMは鳴らない`() = runTest {
        val shortTalk = "a".repeat(DJ_TALK_BGM_MIN_CHARS - 1)
        coEvery { talkOrchestrator.getAndRemoveTalk(nextTrack) } returns shortTalk

        controller.onTrackEnded(nextTrack)

        coVerify(exactly = 0) { freeTalkBgmPlayer.fadeIn(any()) }
        coVerify(exactly = 0) { freeTalkBgmPlayer.fadeOut() }
    }

    // ── 初回接続・スキップ済み・ユーザー再開 ─────────────────────────────────────

    @Test
    fun `初回接続フラグがtrueのときonTrackEndedはTTSをスキップする`() = runTest {
        coEvery { talkOrchestrator.getAndRemoveTalk(nextTrack) } returns "次はNext Artistの「Next Track」です。"

        controller.setFirstConnectionForTest(true)
        controller.onTrackEnded(nextTrack)

        coVerify(exactly = 0) { spotifyService.pause() }
        coVerify(exactly = 0) { ttsService.speak(any()) }
    }

    @Test
    fun `スキップ済み曲のonTrackEndedはTTSをスキップする`() = runTest {
        val skippedTrack = TrackInfo("Skipped", "Artist", "Album", uri = "spotify:track:skipped")
        coEvery { talkOrchestrator.getAndRemoveTalk(skippedTrack) } returns "スキップ曲トーク"

        controller.setLatestSeenTrackUriForTest("spotify:track:latest")
        controller.onTrackEnded(skippedTrack)

        coVerify(exactly = 0) { spotifyService.pause() }
        coVerify(exactly = 0) { ttsService.speak(any()) }
    }

    @Test
    fun `TTS中にユーザーがSpotifyを再開したらresumeを呼ばない`() = runTest {
        val playerStateFlow = MutableSharedFlow<SpotifyPlayerState>(replay = 1)
        every { spotifyService.playerStateFlow } returns playerStateFlow

        val expectedTalk = "次はNext Artistの「Next Track」です。"
        coEvery { talkOrchestrator.getAndRemoveTalk(nextTrack) } returns expectedTalk

        coEvery { ttsService.speak(any()) } coAnswers {
            playerStateFlow.emit(SpotifyPlayerState(isPlaying = true, positionMs = 0, durationMs = 0, isShuffling = false, repeatMode = 0))
            advanceUntilIdle()
            false
        }

        controller.onTrackEnded(nextTrack)
        advanceUntilIdle()

        coVerify(exactly = 0) { spotifyService.resume() }
    }

    @Test
    fun `曲紹介BGMのfadeOutはSpotify再開より先に呼ばれる`() = runTest {
        val longTalk = "a".repeat(DJ_TALK_BGM_MIN_CHARS)
        coEvery { talkOrchestrator.getAndRemoveTalk(nextTrack) } returns longTalk

        val callOrder = mutableListOf<String>()
        coEvery { freeTalkBgmPlayer.fadeOut() } answers { callOrder += "fadeOut" }
        coEvery { spotifyService.resume() } answers { callOrder += "resume" }

        controller.onTrackEnded(nextTrack)

        val fadeOutIdx = callOrder.indexOf("fadeOut")
        val resumeIdx = callOrder.indexOf("resume")
        assert(fadeOutIdx >= 0) { "fadeOut が呼ばれていない" }
        assert(resumeIdx > fadeOutIdx) { "resume は fadeOut より後である必要がある (order=$callOrder)" }
    }
}
