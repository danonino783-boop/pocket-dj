package io.pocketdj.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import dagger.hilt.android.AndroidEntryPoint
import io.pocketdj.app.playback.PlaybackController
import io.pocketdj.app.spotify.SpotifyAuthActivity
import io.pocketdj.app.spotify.auth.TokenStore
import io.pocketdj.app.ui.PocketDjScreen
import io.pocketdj.app.ui.PocketDjViewModel
import io.pocketdj.app.ui.theme.PocketDjTheme
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var playbackController: PlaybackController
    @Inject lateinit var tokenStore: TokenStore
    private val viewModel: PocketDjViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PocketDjTheme {
                PocketDjScreen(
                    onConnectSpotify = {
                        startActivity(Intent(this, SpotifyAuthActivity::class.java))
                    },
                    onNavigateBack = { finish() },
                    onOpenSpotify = {
                        val intent = packageManager.getLaunchIntentForPackage("com.spotify.music")
                        if (intent != null) startActivity(intent)
                    },
                    onEditPlaylist = {
                        val intent = packageManager.getLaunchIntentForPackage("com.spotify.music")
                        if (intent != null) startActivity(intent)
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // App Remote SDK は独自に認証を管理するため常に start() を呼ぶ
        playbackController.start()
        // スリープ中に Doze モードでキューが空になった場合に再取得する
        viewModel.refreshQueueOnResume()
    }

    override fun onDestroy() {
        super.onDestroy()
        playbackController.cancel()
    }
}
