package io.pocketdj.app.spotify

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.browser.customtabs.CustomTabsIntent
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import io.pocketdj.app.spotify.auth.SpotifyAuthManager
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
        val statusText = TextView(this).apply { text = "Spotify 認証中..." }
        setContentView(statusText)

        val authUrl = authManager.buildAuthUrl()
        Log.d(TAG, "Spotify 認証 URL を開きます")
        CustomTabsIntent.Builder().build().launchUrl(this, Uri.parse(authUrl))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleCallbackIntent(intent)
    }

    /** pocketdj://callback?code=... を処理する。コールバックでなければ false を返す。 */
    private fun handleCallbackIntent(intent: Intent?): Boolean {
        val data = intent?.data ?: return false
        if (data.scheme != "pocketdj" || data.host != "callback") return false

        val code = data.getQueryParameter("code")
        val error = data.getQueryParameter("error")

        if (error != null) {
            Log.w(TAG, "Spotify 認証エラー: $error")
            finish()
            return true
        }

        if (code == null) {
            Log.e(TAG, "コードが見つかりません")
            finish()
            return true
        }

        lifecycleScope.launch {
            val success = authManager.exchangeCode(code)
            if (success) {
                Log.i(TAG, "Spotify Web API 認証成功")
            } else {
                Log.e(TAG, "コード交換失敗")
            }
            finish()
        }
        return true
    }
}
