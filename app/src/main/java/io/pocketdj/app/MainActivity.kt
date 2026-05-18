package io.pocketdj.app

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.appcompat.app.AppCompatActivity
import dagger.hilt.android.AndroidEntryPoint
import io.pocketdj.app.databinding.ActivityMainBinding
import io.pocketdj.app.llm.TalkGeneratorService
import io.pocketdj.app.playback.PlaybackController
import io.pocketdj.app.spotify.SpotifyAuthActivity
import io.pocketdj.app.spotify.auth.TokenStore
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    @Inject lateinit var playbackController: PlaybackController
    @Inject lateinit var talkGeneratorService: TalkGeneratorService
    @Inject lateinit var tokenStore: TokenStore

    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.tvStatus.text = "Pocket DJ - 起動中"

        log("LLM初期化済み: ${talkGeneratorService.isReady}")
    }

    override fun onResume() {
        super.onResume()
        if (tokenStore.isAccessTokenValid()) {
            binding.tvStatus.text = "Pocket DJ - Spotify 接続中"
            playbackController.start()
        } else {
            binding.tvStatus.text = "Pocket DJ - Spotify 認証が必要です"
            log("Spotify Web API トークンなし: 認証を開始します")
            startActivity(Intent(this, SpotifyAuthActivity::class.java))
        }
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
