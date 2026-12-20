package io.pocketdj.app

import android.app.Application
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import dagger.hilt.android.HiltAndroidApp
import io.pocketdj.app.di.ApplicationScope
import io.pocketdj.app.llm.TalkGeneratorService
import io.pocketdj.app.radio.NewsSyncWorker
import io.pocketdj.app.tts.TtsService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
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
        ttsService.initialize()
        NewsSyncWorker.init(this)
        scheduleNewsSync()
        appScope.launch {
            Log.i(TAG, "LLM 初期化開始")
            talkGeneratorService.initialize()
            Log.i(TAG, "LLM 初期化完了: isReady=${talkGeneratorService.isReady}")
        }
    }

    private fun scheduleNewsSync() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.UNMETERED) // Solo Wi-Fi
            .build()

        val request = PeriodicWorkRequestBuilder<NewsSyncWorker>(
            2, TimeUnit.HOURS
        ).setConstraints(constraints).build()

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "news_sync",
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }
}