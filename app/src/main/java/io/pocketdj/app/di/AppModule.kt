package io.pocketdj.app.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.pocketdj.app.llm.TalkGeneratorService
import io.pocketdj.app.playback.AudioFocusHelper
import io.pocketdj.app.playback.PlaybackController
import io.pocketdj.app.spotify.SpotifyService
import io.pocketdj.app.spotify.SpotifyServiceImpl
import io.pocketdj.app.tts.AndroidTtsService
import io.pocketdj.app.tts.TtsService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideSpotifyService(
        @ApplicationContext context: Context
    ): SpotifyService = SpotifyServiceImpl(context)

    @Provides
    @Singleton
    fun provideTalkGeneratorService(
        @ApplicationContext context: Context
    ): TalkGeneratorService = TalkGeneratorService(context)

    @Provides
    @Singleton
    @ApplicationScope
    fun provideApplicationScope(): CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Provides
    @Singleton
    fun provideTtsService(
        @ApplicationContext context: Context
    ): TtsService = AndroidTtsService(context)

    @Provides
    @Singleton
    fun provideAudioFocusHelper(
        @ApplicationContext context: Context
    ): AudioFocusHelper = AudioFocusHelper(context)

    @Provides
    @Singleton
    fun providePlaybackController(
        spotifyService: SpotifyService,
        talkGeneratorService: TalkGeneratorService,
        ttsService: TtsService,
        audioFocusHelper: AudioFocusHelper,
    ): PlaybackController = PlaybackController(spotifyService, talkGeneratorService, ttsService, audioFocusHelper)
}
