package io.pocketdj.app.spotify

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.browser.customtabs.CustomTabsIntent
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import io.pocketdj.app.spotify.auth.SpotifyAuthManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val TAG = "SpotifyAuthActivity"

@AndroidEntryPoint
class SpotifyAuthActivity : AppCompatActivity() {

    @Inject lateinit var authManager: SpotifyAuthManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // pocketdj://callback から起動された場合はコード交換を処理する
        if (handleCallbackIntent(intent)) return

        // 通常起動: ブラウザで Spotify 認証を開始する
        val statusText = TextView(this).apply { text = "Iniciando autenticación con Spotify..." }
        setContentView(statusText)

        val authUrl = authManager.buildAuthUrl()
        Log.d(TAG, "Spotify 認証 URL を開きます")
        CustomTabsIntent.Builder().build().launchUrl(this, Uri.parse(authUrl))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleCallbackIntent(intent)
    }

    /** pocketdj://callback?code=... を処理する。コールバックでなければ false を返す。 */
    private fun handleCallbackIntent(intent: Intent?): Boolean {
        val data = intent?.data ?: return false
        if (data.scheme != "pocketdj" || data.host != "callback") return false

        val code = data.getQueryParameter("code")
        val error = data.getQueryParameter("error")
        val errorDescription = data.getQueryParameter("error_description")

        if (error != null) {
            Log.w(TAG, "Spotify 認証エラー: $error")
            showErrorAndStay("Spotify devolvió un error:\n$error\n${errorDescription.orEmpty()}")
            return true
        }

        if (code == null) {
            Log.e(TAG, "コードが見つかりません")
            showErrorAndStay(
                "No se recibió el código de Spotify.\nURI: ${data.scheme}://${data.host}?${data.encodedQuery.orEmpty()}"
            )
            return true
        }

        val processingText = TextView(this).apply {
            text = "Vinculando cuenta de Spotify..."
            setPadding(64, 128, 64, 64)
        }
        setContentView(processingText)

        lifecycleScope.launch {
            try {
                val success = authManager.exchangeCode(code)
                if (success) {
                    Log.i(TAG, "Spotify Web API 認証成功")
                    Toast.makeText(applicationContext, "Auth OK: token guardado", Toast.LENGTH_LONG).show()
                    finish()
                } else {
                    Log.e(TAG, "コード交換失敗: ${authManager.lastAuthError}")
                    showErrorAndStay(
                        "Falló el intercambio del código:\n${authManager.lastAuthError ?: "Error desconocido"}"
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Excepción al intercambiar código", e)
                showErrorAndStay("Excepción al vincular:\n${e.javaClass.simpleName}: ${e.message}")
            }
        }
        return true
    }

    private fun showErrorAndStay(message: String) {
        val textView = TextView(this).apply {
            text = "$message\n\nToca la pantalla para volver."
            textSize = 16f
            setPadding(64, 128, 64, 64)
            setOnClickListener { finish() }
        }
        setContentView(textView)
    }
}