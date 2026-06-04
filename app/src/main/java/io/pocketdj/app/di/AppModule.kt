package io.pocketdj.app.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.pocketdj.app.BuildConfig
import io.pocketdj.app.llm.PersistentTalkCache
import io.pocketdj.app.llm.TalkGeneratorService
import io.pocketdj.app.llm.WikipediaArtistCache
import io.pocketdj.app.llm.WikipediaClient
import io.pocketdj.app.llm.WikipediaDayCache
import io.pocketdj.app.llm.WikipediaTrackCache
import io.pocketdj.app.radio.MusicYearRepository
import io.pocketdj.app.music.MusicMetaClient
import io.pocketdj.app.playback.AudioFocusHelper
import io.pocketdj.app.playback.PlaybackController
import io.pocketdj.app.playback.TalkOrchestrator
import io.pocketdj.app.playback.FreeTalkBgmPlayer
import io.pocketdj.app.radio.FreeTalkScheduler
import io.pocketdj.app.radio.FreeTalkThemeHistory
import io.pocketdj.app.radio.NewsScheduler
import io.pocketdj.app.radio.RadioPerformanceService
import io.pocketdj.app.radio.WeatherScheduler
import io.pocketdj.app.radio.RadioSettingsStore
import io.pocketdj.app.radio.ItunesChartRepository
import io.pocketdj.app.radio.NhkNewsRepository
import io.pocketdj.app.radio.WeatherRepository
import io.pocketdj.app.spotify.SpotifyService
import io.pocketdj.app.spotify.SpotifyServiceImpl
import io.pocketdj.app.spotify.auth.SpotifyAuthManager
import io.pocketdj.app.spotify.auth.SpotifyTokenStore
import io.pocketdj.app.spotify.auth.TokenStore
import io.pocketdj.app.spotify.web.SpotifyWebApiClient
import io.pocketdj.app.tts.AndroidTtsService
import io.pocketdj.app.tts.TtsService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    @Provides
    @Singleton
    fun provideTokenStore(
        @ApplicationContext context: Context,
    ): TokenStore = SpotifyTokenStore(context)

    @Provides
    @Singleton
    fun provideSpotifyAuthManager(
        @ApplicationContext context: Context,
        tokenStore: TokenStore,
        httpClient: OkHttpClient,
    ): SpotifyAuthManager = SpotifyAuthManager(
        context = context,
        clientId = BuildConfig.SPOTIFY_CLIENT_ID,
        redirectUri = BuildConfig.SPOTIFY_REDIRECT_URI,
        tokenStore = tokenStore,
        httpClient = httpClient,
    )

    @Provides
    @Singleton
    fun provideSpotifyWebApiClient(
        httpClient: OkHttpClient,
        authManager: SpotifyAuthManager,
    ): SpotifyWebApiClient = SpotifyWebApiClient(httpClient, authManager)  // authManager implements TokenProvider

    @Provides
    @Singleton
    fun provideSpotifyService(
        @ApplicationContext context: Context,
        webApiClient: SpotifyWebApiClient,
    ): SpotifyService = SpotifyServiceImpl(context, webApiClient)

    @Provides
    @Singleton
    fun provideTalkGeneratorService(
        @ApplicationContext context: Context,
    ): TalkGeneratorService = TalkGeneratorService(context)

    @Provides
    @Singleton
    @ApplicationScope
    fun provideApplicationScope(): CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Provides
    @Singleton
    fun provideTtsService(
        @ApplicationContext context: Context,
    ): TtsService = AndroidTtsService(context)

    @Provides
    @Singleton
    fun provideAudioFocusHelper(
        @ApplicationContext context: Context,
    ): AudioFocusHelper = AudioFocusHelper(context)

    @Provides
    @Singleton
    fun provideMusicMetaClient(
        httpClient: OkHttpClient,
    ): MusicMetaClient = MusicMetaClient(httpClient)

    @Provides
    @Singleton
    fun provideWikipediaClient(
        httpClient: OkHttpClient,
    ): WikipediaClient = WikipediaClient(httpClient)

    @Provides
    @Singleton
    fun providePersistentTalkCache(
        @ApplicationContext context: Context,
    ): PersistentTalkCache = PersistentTalkCache(context)

    @Provides
    @Singleton
    fun provideWikipediaArtistCache(
        @ApplicationContext context: Context,
    ): WikipediaArtistCache = WikipediaArtistCache(context)

    @Provides
    @Singleton
    fun provideWikipediaTrackCache(
        @ApplicationContext context: Context,
    ): WikipediaTrackCache = WikipediaTrackCache(context)

    @Provides
    @Singleton
    fun provideWikipediaDayCache(
        @ApplicationContext context: Context,
    ): WikipediaDayCache = WikipediaDayCache(context)

    @Provides
    @Singleton
    fun provideRadioSettingsStore(
        @ApplicationContext context: Context,
    ): RadioSettingsStore = RadioSettingsStore(context)

    @Provides
    @Singleton
    fun provideRadioPerformanceService(
        store: RadioSettingsStore,
        dayCache: io.pocketdj.app.radio.AnniversaryDayCache,
    ): RadioPerformanceService = RadioPerformanceService(store, dayCache)

    @Provides
    @Singleton
    fun provideFreeTalkThemeHistory(
        @ApplicationContext context: Context,
    ): FreeTalkThemeHistory = FreeTalkThemeHistory(context)

    @Provides
    @Singleton
    fun provideFreeTalkScheduler(
        @ApplicationContext context: Context,
    ): FreeTalkScheduler = FreeTalkScheduler(context)

    @Provides
    @Singleton
    fun provideWeatherRepository(
        httpClient: OkHttpClient,
    ): WeatherRepository = WeatherRepository(httpClient)

    @Provides
    @Singleton
    fun provideItunesChartRepository(
        httpClient: OkHttpClient,
    ): ItunesChartRepository = ItunesChartRepository(httpClient)

    @Provides
    @Singleton
    fun provideNhkNewsRepository(
        httpClient: OkHttpClient,
    ): NhkNewsRepository = NhkNewsRepository(httpClient)

    @Provides
    @Singleton
    fun provideNewsScheduler(
        @ApplicationContext context: Context,
    ): NewsScheduler = NewsScheduler(context)

    @Provides
    @Singleton
    fun provideWeatherScheduler(
        @ApplicationContext context: Context,
    ): WeatherScheduler = WeatherScheduler(context)

    @Provides
    @Singleton
    fun provideFreeTalkBgmPlayer(
        @ApplicationContext context: Context,
    ): FreeTalkBgmPlayer = FreeTalkBgmPlayer(context)

    @Provides
    @Singleton
    fun provideTalkOrchestrator(
        spotifyService: SpotifyService,
        talkGeneratorService: TalkGeneratorService,
        musicMetaClient: MusicMetaClient,
        wikipediaClient: WikipediaClient,
        persistentTalkCache: PersistentTalkCache,
        radioSettingsStore: RadioSettingsStore,
        musicYearRepository: MusicYearRepository,
        wikipediaTrackCache: WikipediaTrackCache,
        wikipediaArtistCache: WikipediaArtistCache,
        wikipediaDayCache: WikipediaDayCache,
    ): TalkOrchestrator = TalkOrchestrator(
        spotifyService, talkGeneratorService, musicMetaClient, wikipediaClient,
        persistentTalkCache, radioSettingsStore, musicYearRepository,
        wikipediaTrackCache, wikipediaArtistCache, wikipediaDayCache,
    )

    @Provides
    @Singleton
    fun providePlaybackController(
        @ApplicationContext context: Context,
        spotifyService: SpotifyService,
        talkOrchestrator: TalkOrchestrator,
        talkGeneratorService: TalkGeneratorService,
        ttsService: TtsService,
        radioPerformanceService: RadioPerformanceService,
        radioSettingsStore: RadioSettingsStore,
        freeTalkThemeHistory: FreeTalkThemeHistory,
        freeTalkScheduler: FreeTalkScheduler,
        freeTalkBgmPlayer: FreeTalkBgmPlayer,
        weatherRepository: WeatherRepository,
        itunesChartRepository: ItunesChartRepository,
        nhkNewsRepository: NhkNewsRepository,
        newsScheduler: NewsScheduler,
        weatherScheduler: WeatherScheduler,
    ): PlaybackController = PlaybackController(
        context, spotifyService, talkOrchestrator, talkGeneratorService, ttsService,
        radioPerformanceService, radioSettingsStore, freeTalkThemeHistory, freeTalkScheduler,
        freeTalkBgmPlayer, weatherRepository, itunesChartRepository, nhkNewsRepository,
        newsScheduler, weatherScheduler,
    )
}
