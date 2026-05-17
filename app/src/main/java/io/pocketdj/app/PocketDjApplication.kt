package io.pocketdj.app

import android.app.Application
import android.util.Log
import dagger.hilt.android.HiltAndroidApp
import io.pocketdj.app.di.ApplicationScope
import io.pocketdj.app.llm.TalkGeneratorService
import io.pocketdj.app.tts.TtsService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val TAG = "PocketDjApplication"

@HiltAndroidApp
class PocketDjApplication : Application() {

    @Inject lateinit var talkGeneratorService: TalkGeneratorService
    @Inject lateinit var ttsService: TtsService
    @Inject @ApplicationScope lateinit var appScope: CoroutineScope

    override fun onCreate() {
        super.onCreate()
        ttsService.initialize()
        appScope.launch {
            Log.i(TAG, "LLM 初期化開始")
            talkGeneratorService.initialize()
            Log.i(TAG, "LLM 初期化完了: isReady=${talkGeneratorService.isReady}")
        }
    }
}
