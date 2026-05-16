package io.pocketdj.app.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.pocketdj.app.llm.TalkGeneratorService
import io.pocketdj.app.playback.PlaybackController
import io.pocketdj.app.spotify.SpotifyService
import io.pocketdj.app.spotify.SpotifyServiceStub
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideSpotifyService(): SpotifyService = SpotifyServiceStub()

    @Provides
    @Singleton
    fun provideTalkGeneratorService(
        @ApplicationContext context: Context
    ): TalkGeneratorService = TalkGeneratorService(context)

    @Provides
    @Singleton
    fun providePlaybackController(
        spotifyService: SpotifyService,
        talkGeneratorService: TalkGeneratorService
    ): PlaybackController = PlaybackController(spotifyService, talkGeneratorService)
}
