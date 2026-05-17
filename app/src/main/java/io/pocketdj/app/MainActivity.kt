package io.pocketdj.app

import android.os.Bundle
import android.util.Log
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import io.pocketdj.app.databinding.ActivityMainBinding
import io.pocketdj.app.llm.TalkGeneratorService
import io.pocketdj.app.playback.PlaybackController
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    @Inject lateinit var playbackController: PlaybackController
    @Inject lateinit var talkGeneratorService: TalkGeneratorService

    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.tvStatus.text = "Pocket DJ - Spotify 接続中"

        lifecycleScope.launch {
            talkGeneratorService.isReadyFlow.collect { isReady ->
                log("LLM初期化: $isReady")
            }
        }

        playbackController.start()
    }

    override fun onDestroy() {
        super.onDestroy()
        talkGeneratorService.close()
    }

    private fun log(msg: String) {
        Log.d("PocketDJ", msg)
        binding.tvLog.append("$msg\n")
    }
}
