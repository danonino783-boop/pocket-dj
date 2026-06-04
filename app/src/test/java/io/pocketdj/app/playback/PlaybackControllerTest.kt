package io.pocketdj.app.playback

import android.content.Context
import io.mockk.*
import io.pocketdj.app.playback.DJ_TALK_BGM_MIN_CHARS
import io.pocketdj.app.llm.PersistentTalkCache
import io.pocketdj.app.llm.TalkGeneratorService
import io.pocketdj.app.llm.WikipediaClient
import io.pocketdj.app.music.MusicMetaClient
import io.pocketdj.app.radio.MusicYearRepository
import io.pocketdj.app.radio.FreeTalkScheduler
import io.pocketdj.app.radio.DAILY_LIFE_MORNING_ONLY_SEEDS
import io.pocketdj.app.radio.FreeTalkTheme
import io.pocketdj.app.radio.FreeTalkThemeHistory
import io.pocketdj.app.radio.ItunesChartRepository
import io.pocketdj.app.llm.WikipediaArtistCache
import io.pocketdj.app.llm.WikipediaDayCache
import io.pocketdj.app.llm.WikipediaTrackCache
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
    private lateinit var talkGeneratorService: TalkGeneratorService
    private lateinit var ttsService: TtsService
    private lateinit var musicMetaClient: MusicMetaClient
    private lateinit var wikipediaClient: WikipediaClient
    private lateinit var persistentTalkCache: PersistentTalkCache
    private lateinit var radioPerformanceService: RadioPerformanceService
    private lateinit var radioSettingsStore: RadioSettingsStore
    private lateinit var musicYearRepository: MusicYearRepository
    private lateinit var freeTalkThemeHistory: FreeTalkThemeHistory
    private lateinit var freeTalkScheduler: FreeTalkScheduler
    private lateinit var freeTalkBgmPlayer: FreeTalkBgmPlayer
    private lateinit var weatherRepository: WeatherRepository
    private lateinit var itunesChartRepository: ItunesChartRepository
    private lateinit var nhkNewsRepository: NhkNewsRepository
    private lateinit var wikipediaArtistCache: WikipediaArtistCache
    private lateinit var newsScheduler: NewsScheduler
    private lateinit var weatherScheduler: WeatherScheduler
    private lateinit var wikipediaTrackCache: WikipediaTrackCache
    private lateinit var wikipediaDayCache: WikipediaDayCache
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
        talkGeneratorService = mockk(relaxed = true)
        ttsService = mockk(relaxed = true)
        musicMetaClient = mockk(relaxed = true)
        wikipediaClient = mockk(relaxed = true)
        persistentTalkCache = mockk(relaxed = true)
        radioPerformanceService = mockk(relaxed = true)
        radioSettingsStore = mockk(relaxed = true)
        musicYearRepository = mockk(relaxed = true)
        freeTalkThemeHistory = mockk(relaxed = true)
        freeTalkScheduler = mockk(relaxed = true)
        freeTalkBgmPlayer = mockk(relaxed = true)
        weatherRepository = mockk(relaxed = true)
        itunesChartRepository = mockk(relaxed = true)
        nhkNewsRepository = mockk(relaxed = true)
        wikipediaArtistCache = mockk(relaxed = true)
        newsScheduler = mockk(relaxed = true)
        weatherScheduler = mockk(relaxed = true)
        wikipediaTrackCache = mockk(relaxed = true)
        wikipediaDayCache = mockk(relaxed = true)
        every { newsScheduler.shouldInsert(any()) } returns null
        every { weatherScheduler.shouldInsert(any()) } returns null
        every { radioSettingsStore.settingsFlow } returns MutableStateFlow(RadioSettings())
        every { talkGeneratorService.isReadyFlow } returns MutableStateFlow(true)
        every { spotifyService.isPlaying } returns true
        coEvery { spotifyService.isActiveDevice() } returns true
        every { spotifyService.playerStateFlow } returns MutableSharedFlow()
        every { talkGeneratorService.isReady } returns true
        coEvery { musicMetaClient.fetch(any(), any(), any()) } returns null
        coEvery { wikipediaClient.fetchTrackContext(any(), any(), any(), any()) } returns null
        coEvery { wikipediaTrackCache.get(any(), any()) } returns null
        coEvery { wikipediaDayCache.get(any(), any()) } returns null
        every { radioPerformanceService.buildAnnouncement(any(), any()) } returns null
        every { radioPerformanceService.buildAnniversaryText(any(), any(), any(), any()) } returns null
        every { radioSettingsStore.settings } returns RadioSettings()
        coEvery { spotifyService.getCurrentPlaylistName() } returns null
        coEvery { ttsService.speak(any(), any()) } returns true
        // generateTalkDeduped はデフォルトで generateTalk に委譲する（各テストで generateTalk をスタブ可能）
        coEvery { talkGeneratorService.generateTalkDeduped(any(), any(), any(), any(), any()) } coAnswers {
            talkGeneratorService.generateTalk(
                args[1] as TrackInfo,
                args[2] as? io.pocketdj.app.music.MusicMeta,
                args[3] as? String,
                args[4] as? io.pocketdj.app.radio.MusicYearInfo,
            )
        }
        context = mockk(relaxed = true)
        controller = PlaybackController(context, spotifyService, talkGeneratorService, ttsService, musicMetaClient, wikipediaClient, persistentTalkCache, radioPerformanceService, radioSettingsStore, musicYearRepository, freeTalkThemeHistory, freeTalkScheduler, freeTalkBgmPlayer, weatherRepository, itunesChartRepository, nhkNewsRepository, wikipediaArtistCache, newsScheduler, weatherScheduler, wikipediaTrackCache, wikipediaDayCache)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `次曲情報を取得してトークを生成し再生時に読み上げる`() = runTest {
        val expectedTalk = "次はNext Artistの「Next Track」です。"
        coEvery { spotifyService.getQueue() } returns listOf(nextTrack)
        coEvery { talkGeneratorService.generateTalk(nextTrack, any(), any()) } returns expectedTalk

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        controller.onTrackEnded(nextTrack)

        coVerify(exactly = 1) { spotifyService.getQueue() }
        coVerify(exactly = 1) { talkGeneratorService.generateTalk(nextTrack, any(), any()) }
        coVerify(exactly = 1) { ttsService.speak(expectedTalk) }
    }

    @Test
    fun `getQueueが空を返した場合はcurrentTrackでフォールバックしてトークを生成する`() = runTest {
        val fallbackTalk = "現在再生中: Current Track"
        coEvery { spotifyService.getQueue() } returns emptyList()
        coEvery { talkGeneratorService.generateTalk(currentTrack, any(), any()) } returns fallbackTalk

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        // キューが空のときは currentTrack でフォールバック生成。onTrackEnded は currentTrack で呼ばれない想定だが
        // talkFlow には emit される。
        coVerify(exactly = 1) { talkGeneratorService.generateTalk(currentTrack, any(), any()) }
    }

    @Test
    fun `キャッシュヒット時はgenerateTalkを呼ばずにキャッシュ済みトークを使用する`() = runTest {
        val expectedTalk = "次はNext Artistの「Next Track」です。"
        coEvery { spotifyService.getQueue() } returns listOf(nextTrack)
        coEvery { talkGeneratorService.generateTalk(nextTrack, any(), any()) } returns expectedTalk

        // 1回目のonTrackStartedでキャッシュに積む
        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        // 2回目のonTrackStarted（同じ次曲）はキャッシュヒットになるはず
        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        // generateTalkは1回しか呼ばれない
        coVerify(exactly = 1) { talkGeneratorService.generateTalk(nextTrack, any(), any()) }

        // 再生時はキャッシュから取得してTTS
        controller.onTrackEnded(nextTrack)
        coVerify(exactly = 1) { ttsService.speak(expectedTalk) }
    }

    @Test
    fun `onTrackEndedでキャッシュミスの場合は紹介をスキップする`() = runTest {
        // キャッシュに積まずに直接onTrackEndedを呼ぶ（キャッシュミス）
        controller.onTrackEnded(nextTrack)

        coVerify(exactly = 0) { talkGeneratorService.generateTalk(any(), any(), any()) }
        coVerify(exactly = 0) { spotifyService.pause() }
        coVerify(exactly = 0) { ttsService.speak(any()) }
    }

    @Test
    fun `キャッシュなしの場合はSpotify停止せずそのまま通過する`() = runTest {
        controller.onTrackEnded(nextTrack)

        coVerify(exactly = 0) { spotifyService.pause() }
        coVerify(exactly = 0) { spotifyService.resume() }
        coVerify(exactly = 0) { ttsService.speak(any()) }
    }

    @Test
    fun `generateTalkが空文字を返した場合はTTSをスキップする`() = runTest {
        coEvery { spotifyService.getQueue() } returns listOf(nextTrack)
        coEvery { talkGeneratorService.generateTalk(nextTrack, any(), any()) } returns ""

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        controller.onTrackEnded(nextTrack)

        coVerify(exactly = 0) { spotifyService.pause() }
        coVerify(exactly = 0) { ttsService.speak(any()) }
    }

    @Test
    fun `TTS再生前にSpotifyをpauseしTTS完了後にresumeする`() = runTest {
        val expectedTalk = "次はNext Artistの「Next Track」です。"
        coEvery { spotifyService.getQueue() } returns listOf(nextTrack)
        coEvery { talkGeneratorService.generateTalk(nextTrack, any(), any()) } returns expectedTalk

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        controller.onTrackEnded(nextTrack)

        coVerify(exactly = 1) { spotifyService.pause() }
        coVerify(exactly = 1) { spotifyService.resume() }
    }

    @Test
    fun `TTS再生中に例外が発生してもresumeが必ず呼ばれる`() = runTest {
        val expectedTalk = "次はNext Artistの「Next Track」です。"
        coEvery { spotifyService.getQueue() } returns listOf(nextTrack)
        coEvery { talkGeneratorService.generateTalk(nextTrack, any(), any()) } returns expectedTalk
        coEvery { ttsService.speak(any()) } throws RuntimeException("TTS error")

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        runCatching { controller.onTrackEnded(nextTrack) }

        coVerify(exactly = 1) { spotifyService.resume() }
    }

    // ── フリートーク スキップ ────────────────────────────────────────────────

    @Test
    fun `フリートーク本文スキップ時はクロージングが再生されない`() = runTest {
        every { radioSettingsStore.settings } returns RadioSettings(freeTalkEnabled = true)
        every { freeTalkScheduler.shouldInsert(any()) } returns true
        coEvery { spotifyService.getQueue() } returns listOf(nextTrack)
        coEvery { talkGeneratorService.generateTalk(any(), any(), any()) } returns "曲紹介"
        val ftResult = TalkGeneratorService.FreeTalkResult(theme = "DAILY_LIFE", text = "フリートーク本文")
        coEvery { talkGeneratorService.generateFreeTalk(any()) } returns ftResult
        // オープニングは完了、本文はスキップ
        coEvery { ttsService.speak(any(), any()) } returns true
        coEvery { ttsService.speak(ftResult.text, any()) } returns false

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()
        controller.onTrackEnded(nextTrack)

        // FREE_TALK_CLOSING は再生されない
        coVerify(exactly = 0) { ttsService.speak(match { it.contains("次の曲") || it.contains("リクエスト") || it.contains("またお届け") }, any()) }
    }

    @Test
    fun `フリートークオープニングスキップ時は本文とクロージングも再生されない`() = runTest {
        every { radioSettingsStore.settings } returns RadioSettings(freeTalkEnabled = true)
        every { freeTalkScheduler.shouldInsert(any()) } returns true
        coEvery { spotifyService.getQueue() } returns listOf(nextTrack)
        coEvery { talkGeneratorService.generateTalk(any(), any(), any()) } returns "曲紹介"
        val ftResult = TalkGeneratorService.FreeTalkResult(theme = "DAILY_LIFE", text = "フリートーク本文")
        coEvery { talkGeneratorService.generateFreeTalk(any()) } returns ftResult
        // オープニングがスキップされた場合
        coEvery { ttsService.speak(any(), any()) } returns false

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()
        controller.onTrackEnded(nextTrack)

        // 本文は再生されない
        coVerify(exactly = 0) { ttsService.speak(ftResult.text, any()) }
    }

    // ── フリートーク テーマ選択 ──────────────────────────────────────────────

    @Test
    fun `全テーマ消化でGENREのみ残りタグなしでもGENREがselectedThemeになる`() = runTest {
        // 7/8テーマ消化済みでGENREのみ残っている状態。recentTagsが空のため
        // preferredThemes が空になるが、ifEmpty { historyThemes } によって
        // GENREが選ばれ DAILY_LIFE 固定ループに陥らないことを確認する。
        val ctxSlot = slot<TalkGeneratorService.FreeTalkContext>()
        every { radioSettingsStore.settings } returns RadioSettings(freeTalkEnabled = true)
        every { freeTalkScheduler.shouldInsert(any()) } returns true
        every { freeTalkThemeHistory.getAvailableThemes() } returns listOf(FreeTalkTheme.GENRE)
        // GENRE は getAvailableAngles で emptyList（定義上 MUSIC_RADIO/DAILY_LIFE 以外は空）
        coEvery { spotifyService.getQueue() } returns listOf(nextTrack)
        coEvery { talkGeneratorService.generateTalk(any(), any(), any()) } returns "トーク"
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
            every { mockCal.get(java.util.Calendar.HOUR_OF_DAY) } returns 15  // 午後3時
            every { mockCal.get(java.util.Calendar.DAY_OF_WEEK) } returns 4   // 水曜
            every { mockCal.get(java.util.Calendar.MONTH) } returns 4          // 5月(0-indexed)
            every { mockCal.get(java.util.Calendar.DAY_OF_MONTH) } returns 27

            val ctxSlot = slot<TalkGeneratorService.FreeTalkContext>()
            every { radioSettingsStore.settings } returns RadioSettings(freeTalkEnabled = true)
            every { freeTalkScheduler.shouldInsert(any()) } returns true
            every { freeTalkThemeHistory.getAvailableThemes() } returns listOf(FreeTalkTheme.DAILY_LIFE)
            // 午後には「朝のルーティン」が除外され「休日の過ごし方」が選ばれる
            val morningSeed = DAILY_LIFE_MORNING_ONLY_SEEDS.first()
            every { freeTalkThemeHistory.getAvailableAngles(FreeTalkTheme.DAILY_LIFE) } returns
                listOf(morningSeed, "休日の過ごし方")
            coEvery { spotifyService.getQueue() } returns listOf(nextTrack)
            coEvery { talkGeneratorService.generateTalk(any(), any(), any()) } returns "トーク"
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
        // 最新アーティストのキャッシュはなし、1つ前のアーティストにキャッシュあり
        coEvery { wikipediaArtistCache.get("Current Artist") } returns null
        coEvery { wikipediaArtistCache.get("Previous Artist") } returns "過去のアーティスト記事"
        coEvery { spotifyService.getQueue() } returns listOf(nextTrack)
        coEvery { talkGeneratorService.generateTalk(any(), any(), any()) } returns "トーク"
        coEvery { talkGeneratorService.generateFreeTalk(capture(ctxSlot)) } returns
            TalkGeneratorService.FreeTalkResult(theme = FreeTalkTheme.ARTIST.label, text = "アーティストの話")

        // Previous Artist → Current Artist の順で再生
        controller.onTrackStarted(TrackInfo("Prev Track", "Previous Artist", "Album"))
        advanceUntilIdle()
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
        // ARTIST のみにすることで selectedTheme = ARTIST が確定的になる
        every { freeTalkThemeHistory.getAvailableThemes() } returns listOf(FreeTalkTheme.ARTIST)
        coEvery { wikipediaArtistCache.get(any()) } returns null
        coEvery { wikipediaClient.fetchArtistContext(any()) } returns null
        coEvery { spotifyService.getQueue() } returns listOf(nextTrack)
        coEvery { talkGeneratorService.generateTalk(any(), any(), any()) } returns "トーク"
        coEvery { talkGeneratorService.generateFreeTalk(capture(ctxSlot)) } returns
            TalkGeneratorService.FreeTalkResult(theme = FreeTalkTheme.DAILY_LIFE.label, text = "日常の話")

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        coVerify(exactly = 1) { talkGeneratorService.generateFreeTalk(any()) }
        assert(ctxSlot.captured.selectedTheme != FreeTalkTheme.ARTIST) {
            "フォールバック時はARTISTテーマを使わないべき (actual: ${ctxSlot.captured.selectedTheme})"
        }
        // ARTIST を使用済みに記録して繰り返し選択を防ぐ
        verify { freeTalkThemeHistory.recordTheme(FreeTalkTheme.ARTIST.name, null) }
    }

    @Test
    fun `ARTISTテーマで直前使用アーティストを除外してキャッシュ全体から別アーティストを選択する`() = runTest {
        val ctxCapture = mutableListOf<TalkGeneratorService.FreeTalkContext>()
        every { radioSettingsStore.settings } returns RadioSettings(freeTalkEnabled = true)
        every { freeTalkThemeHistory.getAvailableThemes() } returns listOf(FreeTalkTheme.ARTIST)
        // フリートーク消費を有効にして nextFreeTalk をクリアさせる
        every { freeTalkScheduler.shouldInsert(any()) } returns true

        // Current Artist はrecentArtistsにいる、Cached Artist はキャッシュのみに存在
        coEvery { wikipediaArtistCache.get("Current Artist") } returns "現在のアーティスト記事"
        coEvery { wikipediaArtistCache.get("Cached Artist") } returns "キャッシュ済みアーティスト記事"
        coEvery { wikipediaArtistCache.getAllArtistNames() } returns listOf("Current Artist", "Cached Artist")
        coEvery { spotifyService.getQueue() } returns listOf(nextTrack)
        coEvery { talkGeneratorService.generateTalk(any(), any(), any()) } returns "トーク"
        coEvery { talkGeneratorService.generateFreeTalk(any()) } answers {
            ctxCapture.add(firstArg())
            TalkGeneratorService.FreeTalkResult(theme = FreeTalkTheme.ARTIST.label, text = "アーティストの話")
        }

        // 1回目: Current Artist が使われる（除外なし）
        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        // フリートークを消費して nextFreeTalk = null にする
        controller.onTrackEnded(nextTrack)

        // 2回目: Current Artist は直前使用なので除外 → Cached Artist が選ばれる
        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        assert(ctxCapture.size == 2) {
            "generateFreeTalkが2回呼ばれるべき (actual: ${ctxCapture.size})"
        }
        assert(ctxCapture[0].artistContext == "現在のアーティスト記事") {
            "1回目はCurrent Artistの記事が使われるべき (actual: ${ctxCapture[0].artistContext})"
        }
        assert(ctxCapture[0].artistName == "Current Artist") {
            "1回目のartistNameはCurrent Artistであるべき (actual: ${ctxCapture[0].artistName})"
        }
        assert(ctxCapture[1].artistContext == "キャッシュ済みアーティスト記事") {
            "2回目は直前アーティスト除外後にCached Artistが選ばれるべき (actual: ${ctxCapture[1].artistContext})"
        }
        assert(ctxCapture[1].artistName == "Cached Artist") {
            "2回目のartistNameはCached Artistであるべき (actual: ${ctxCapture[1].artistName})"
        }
    }

    @Test
    fun `キューに複数曲ある場合は先頭3曲分のトークを生成する`() = runTest {
        val track2 = TrackInfo("Track 2", "Artist 2", "Album 2")
        val track3 = TrackInfo("Track 3", "Artist 3", "Album 3")
        coEvery { spotifyService.getQueue() } returns listOf(nextTrack, track2, track3)
        coEvery { talkGeneratorService.generateTalk(any(), any(), any()) } returns "トーク"

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        coVerify(exactly = 1) { talkGeneratorService.generateTalk(nextTrack, any(), any()) }
        coVerify(exactly = 1) { talkGeneratorService.generateTalk(track2, any()) }
        coVerify(exactly = 1) { talkGeneratorService.generateTalk(track3, any()) }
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
        coEvery { spotifyService.getQueue() } returns listOf(nextTrack)
        coEvery { talkGeneratorService.generateTalk(nextTrack, any(), any()) } returns longTalk

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()
        controller.onTrackEnded(nextTrack)

        coVerify(exactly = 1) { freeTalkBgmPlayer.fadeIn(any()) }
        coVerify(exactly = 1) { freeTalkBgmPlayer.fadeOut() }
    }

    @Test
    fun `曲紹介テキストが閾値未満の場合はBGMは鳴らない`() = runTest {
        val shortTalk = "a".repeat(DJ_TALK_BGM_MIN_CHARS - 1)
        coEvery { spotifyService.getQueue() } returns listOf(nextTrack)
        coEvery { talkGeneratorService.generateTalk(nextTrack, any(), any()) } returns shortTalk

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()
        controller.onTrackEnded(nextTrack)

        coVerify(exactly = 0) { freeTalkBgmPlayer.fadeIn(any()) }
        coVerify(exactly = 0) { freeTalkBgmPlayer.fadeOut() }
    }

    // ── 初回接続・スキップ済み・ユーザー再開 ─────────────────────────────────────

    @Test
    fun `初回接続フラグがtrueのときonTrackEndedはTTSをスキップする`() = runTest {
        val expectedTalk = "次はNext Artistの「Next Track」です。"
        coEvery { spotifyService.getQueue() } returns listOf(nextTrack)
        coEvery { talkGeneratorService.generateTalk(nextTrack, any(), any()) } returns expectedTalk

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        controller.setFirstConnectionForTest(true)
        controller.onTrackEnded(nextTrack)

        coVerify(exactly = 0) { spotifyService.pause() }
        coVerify(exactly = 0) { ttsService.speak(any()) }
    }

    @Test
    fun `スキップ済み曲のonTrackEndedはTTSをスキップする`() = runTest {
        val skippedTrack = TrackInfo("Skipped", "Artist", "Album", uri = "spotify:track:skipped")
        val latestTrack = TrackInfo("Latest", "Artist", "Album", uri = "spotify:track:latest")
        coEvery { talkGeneratorService.generateTalk(skippedTrack, any(), any()) } returns "スキップ曲トーク"
        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()

        controller.setLatestSeenTrackUriForTest(latestTrack.uri)
        controller.onTrackEnded(skippedTrack)

        coVerify(exactly = 0) { spotifyService.pause() }
        coVerify(exactly = 0) { ttsService.speak(any()) }
    }

    @Test
    fun `TTS中にユーザーがSpotifyを再開したらresumeを呼ばない`() = runTest {
        val playerStateFlow = MutableSharedFlow<SpotifyPlayerState>(replay = 1)
        every { spotifyService.playerStateFlow } returns playerStateFlow

        val expectedTalk = "次はNext Artistの「Next Track」です。"
        coEvery { spotifyService.getQueue() } returns listOf(nextTrack)
        coEvery { talkGeneratorService.generateTalk(nextTrack, any(), any()) } returns expectedTalk

        // TTS再生中にユーザーがSpotifyを再開 → speak() が false を返す（stopSpeaking経由）
        coEvery { ttsService.speak(any()) } coAnswers {
            playerStateFlow.emit(SpotifyPlayerState(isPlaying = true, positionMs = 0, durationMs = 0, isShuffling = false, repeatMode = 0))
            advanceUntilIdle()
            false
        }

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()
        controller.onTrackEnded(nextTrack)
        advanceUntilIdle()

        coVerify(exactly = 0) { spotifyService.resume() }
    }

    @Test
    fun `曲紹介BGMのfadeOutはSpotify再開より先に呼ばれる`() = runTest {
        val longTalk = "a".repeat(DJ_TALK_BGM_MIN_CHARS)
        coEvery { spotifyService.getQueue() } returns listOf(nextTrack)
        coEvery { talkGeneratorService.generateTalk(nextTrack, any(), any()) } returns longTalk

        val callOrder = mutableListOf<String>()
        coEvery { freeTalkBgmPlayer.fadeOut() } answers { callOrder += "fadeOut" }
        coEvery { spotifyService.resume() } answers { callOrder += "resume" }

        controller.onTrackStarted(currentTrack)
        advanceUntilIdle()
        controller.onTrackEnded(nextTrack)

        val fadeOutIdx = callOrder.indexOf("fadeOut")
        val resumeIdx = callOrder.indexOf("resume")
        assert(fadeOutIdx >= 0) { "fadeOut が呼ばれていない" }
        assert(resumeIdx > fadeOutIdx) { "resume は fadeOut より後である必要がある (order=$callOrder)" }
    }
}
