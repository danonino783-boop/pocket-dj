package io.pocketdj.app

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.SpotifyAppRemote
import dagger.hilt.android.AndroidEntryPoint
import io.pocketdj.app.spotify.SpotifyAuthActivity
import io.pocketdj.app.spotify.auth.TokenStore
import io.pocketdj.app.ui.PocketDjScreen
import io.pocketdj.app.ui.PocketDjViewModel
import io.pocketdj.app.ui.theme.PocketDjTheme
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var tokenStore: TokenStore
    private val viewModel: PocketDjViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PocketDjTheme {
                PocketDjScreen(
                    onConnectSpotify = {
                        if (tokenStore.getRefreshToken() != null) {
                            showSpotifyConnectOptions()
                        } else {
                            startActivity(Intent(this, SpotifyAuthActivity::class.java))
                        }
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
        startForegroundService(Intent(this, DjForegroundService::class.java))
        // 認証完了後に Disconnected 状態からトラック監視を開始する
        viewModel.checkAuthAndStart()
        // スリープ中に Doze モードでキューが空になった場合に再取得する
        viewModel.refreshQueueOnResume()
    }

    private fun showSpotifyConnectOptions() {
        AlertDialog.Builder(this)
            .setTitle("Conexión con Spotify")
            .setMessage("Tu cuenta web ya está vinculada. Toca Autorizar App Remote para conceder el permiso desde esta pantalla.")
            .setPositiveButton("Autorizar App Remote") { _, _ ->
                authorizeAppRemote()
            }
            .setNegativeButton("Volver a vincular cuenta") { _, _ ->
                startActivity(Intent(this, SpotifyAuthActivity::class.java))
            }
            .show()
    }

    private fun authorizeAppRemote() {
        val clientId = BuildConfig.SPOTIFY_CLIENT_ID.trim()
        val params = ConnectionParams.Builder(clientId)
            .setRedirectUri("pocketdj://callback")
            .showAuthView(true)
            .build()

        SpotifyAppRemote.connect(this, params, object : Connector.ConnectionListener {
            override fun onConnected(remote: SpotifyAppRemote) {
                SpotifyAppRemote.disconnect(remote)
                runOnUiThread {
                    Toast.makeText(
                        applicationContext,
                        "App Remote autorizado OK",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }

            override fun onFailure(error: Throwable) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("Error al autorizar App Remote")
                            .setMessage("${error.javaClass.simpleName}:\n${error.message}")
                            .setPositiveButton("Cerrar", null)
                            .show()
                    }
                }
            }
        })
    }
}