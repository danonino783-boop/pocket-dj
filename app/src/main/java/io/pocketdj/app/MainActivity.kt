package io.pocketdj.app

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.SpotifyAppRemote
import dagger.hilt.android.AndroidEntryPoint
import io.pocketdj.app.playback.PlaybackController
import io.pocketdj.app.spotify.SpotifyAuthActivity
import io.pocketdj.app.spotify.auth.TokenStore
import io.pocketdj.app.ui.PocketDjScreen
import io.pocketdj.app.ui.PocketDjViewModel
import io.pocketdj.app.ui.theme.PocketDjTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.security.MessageDigest
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var tokenStore: TokenStore
    @Inject lateinit var playbackController: PlaybackController
    private val viewModel: PocketDjViewModel by viewModels()

    private var authorizingAppRemote = false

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
        if (authorizingAppRemote) {
            playbackController.pauseConnection()
        } else {
            playbackController.start()
        }
        // 認証完了後に Disconnected 状態からトラック監視を開始する
        viewModel.checkAuthAndStart()
        // スリープ中に Doze モードでキューが空になった場合に再取得する
        viewModel.refreshQueueOnResume()
    }

    private fun getInstalledApkSha1(): String {
        return try {
            @Suppress("DEPRECATION")
            val info = packageManager.getPackageInfo(
                packageName,
                PackageManager.GET_SIGNING_CERTIFICATES
            )
            val signingInfo = info.signingInfo ?: return "No disponible"
            val signature = if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners.firstOrNull()
            } else {
                signingInfo.signingCertificateHistory.firstOrNull()
            } ?: return "No disponible"
            val digest = MessageDigest.getInstance("SHA-1").digest(signature.toByteArray())
            digest.joinToString(":") { "%02X".format(it) }
        } catch (e: Exception) {
            "Error: ${e.message}"
        }
    }

    private fun copySha1ToClipboard(sha1: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Pocket DJ SHA-1", sha1))
        Toast.makeText(applicationContext, "SHA-1 copiado", Toast.LENGTH_SHORT).show()
    }

    private fun showSpotifyConnectOptions() {
        val sha1 = getInstalledApkSha1()
        AlertDialog.Builder(this)
            .setTitle("Conexión con Spotify")
            .setMessage(
                "Paquete:\n$packageName\n\n" +
                    "SHA-1 de este APK:\n$sha1\n\n" +
                    "Verifica que este SHA-1 exacto esté guardado en Android packages en Spotify for Developers."
            )
            .setPositiveButton("Autorizar App Remote") { _, _ ->
                authorizeAppRemote()
            }
            .setNeutralButton("Copiar SHA-1") { _, _ ->
                copySha1ToClipboard(sha1)
            }
            .setNegativeButton("Volver a vincular cuenta") { _, _ ->
                startActivity(Intent(this, SpotifyAuthActivity::class.java))
            }
            .show()
    }

    private fun authorizeAppRemote() {
        if (authorizingAppRemote) return
        authorizingAppRemote = true
        playbackController.pauseConnection()

        val sha1 = getInstalledApkSha1()
        lifecycleScope.launch {
            delay(1_000L)
            val clientId = BuildConfig.SPOTIFY_CLIENT_ID.trim()
            val params = ConnectionParams.Builder(clientId)
                .setRedirectUri("pocketdj://callback")
                .showAuthView(true)
                .build()

            SpotifyAppRemote.connect(
                this@MainActivity,
                params,
                object : Connector.ConnectionListener {
                    override fun onConnected(remote: SpotifyAppRemote) {
                        SpotifyAppRemote.disconnect(remote)
                        lifecycleScope.launch {
                            delay(1_000L)
                            authorizingAppRemote = false
                            playbackController.start()
                            Toast.makeText(
                                applicationContext,
                                "App Remote autorizado OK",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }

                    override fun onFailure(error: Throwable) {
                        authorizingAppRemote = false
                        runOnUiThread {
                            if (!isFinishing && !isDestroyed) {
                                AlertDialog.Builder(this@MainActivity)
                                    .setTitle("Error al autorizar App Remote")
                                    .setMessage(
                                        "${error.javaClass.simpleName}:\n${error.message}\n\n" +
                                            "Paquete: $packageName\n" +
                                            "SHA-1 APK: $sha1"
                                    )
                                    .setNeutralButton("Copiar SHA-1") { _, _ ->
                                        copySha1ToClipboard(sha1)
                                    }
                                    .setPositiveButton("Cerrar", null)
                                    .setOnDismissListener {
                                        playbackController.start()
                                    }
                                    .show()
                            } else {
                                playbackController.start()
                            }
                        }
                    }
                }
            )
        }
    }
}