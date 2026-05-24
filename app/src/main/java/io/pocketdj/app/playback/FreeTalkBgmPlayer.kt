package io.pocketdj.app.playback

import android.content.Context
import android.media.MediaPlayer
import android.util.Log
import io.pocketdj.app.radio.TimePeriod
import kotlinx.coroutines.delay

private const val TAG = "FreeTalkBgmPlayer"
private const val FADE_STEP_MS = 50L

class FreeTalkBgmPlayer(private val context: Context) {

    private var player: MediaPlayer? = null

    /** 時間帯に合ったBGMをアセットから起動する。ファイルが存在しない場合はスキップ。 */
    private fun start(period: TimePeriod) {
        val filename = when (period) {
            TimePeriod.MORNING -> "bgm_morning.ogg"
            TimePeriod.NOON    -> "bgm_noon.ogg"
            TimePeriod.EVENING -> "bgm_evening.ogg"
            TimePeriod.NIGHT   -> "bgm_night.ogg"
        }
        release()
        try {
            val afd = context.assets.openFd(filename)
            player = MediaPlayer().apply {
                setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                afd.close()
                isLooping = true
                setVolume(0f, 0f)
                prepare()
                start()
            }
            Log.d(TAG, "BGM開始: $filename")
        } catch (e: Exception) {
            Log.d(TAG, "BGMファイルなし（スキップ）: $filename")
            player = null
        }
    }

    /** BGMをフェードインしながら開始する。ファイルなし時は即座に返る。 */
    suspend fun fadeIn(period: TimePeriod, targetVolume: Float = 0.3f, durationMs: Long = 1500L) {
        start(period)
        val p = player ?: return
        val steps = (durationMs / FADE_STEP_MS).coerceAtLeast(1)
        for (i in 1..steps) {
            val v = (targetVolume * i / steps).coerceIn(0f, targetVolume)
            p.setVolume(v, v)
            delay(FADE_STEP_MS)
        }
    }

    /** BGMをフェードアウトして停止する。BGM未再生時は即座に返る。 */
    suspend fun fadeOut(durationMs: Long = 1500L) {
        val p = player ?: return
        val steps = (durationMs / FADE_STEP_MS).coerceAtLeast(1)
        for (i in steps downTo 0) {
            val v = (0.3f * i / steps).coerceIn(0f, 0.3f)
            p.setVolume(v, v)
            delay(FADE_STEP_MS)
        }
        release()
    }

    fun release() {
        player?.runCatching { stop(); release() }
        player = null
    }
}
