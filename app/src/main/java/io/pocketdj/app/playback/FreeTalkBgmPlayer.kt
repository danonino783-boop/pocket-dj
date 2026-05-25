package io.pocketdj.app.playback

import android.content.Context
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import io.pocketdj.app.radio.TimePeriod
import kotlinx.coroutines.delay

private const val TAG = "FreeTalkBgmPlayer"
private const val FADE_STEP_MS = 50L

class FreeTalkBgmPlayer(private val context: Context) {

    private var player: ExoPlayer? = null

    private fun filenameFor(period: TimePeriod) = when (period) {
        TimePeriod.MORNING -> "bgm_morning.ogg"
        TimePeriod.NOON    -> "bgm_noon.ogg"
        TimePeriod.EVENING -> "bgm_evening.ogg"
        TimePeriod.NIGHT   -> "bgm_night.ogg"
    }

    private fun start(period: TimePeriod) {
        release()
        val filename = filenameFor(period)
        player = ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri("asset:///$filename"))
            repeatMode = Player.REPEAT_MODE_ONE
            volume = 0f
            prepare()
            play()
        }
        Log.d(TAG, "BGM開始（シームレスループ）: $filename")
    }

    /** BGMをフェードインしながら開始する。Dispatchers.Main から呼ぶこと。 */
    suspend fun fadeIn(period: TimePeriod, targetVolume: Float = 0.3f, durationMs: Long = 1500L) {
        start(period)
        val p = player ?: return
        val steps = (durationMs / FADE_STEP_MS).coerceAtLeast(1)
        for (i in 1..steps) {
            p.volume = (targetVolume * i / steps).coerceIn(0f, targetVolume)
            delay(FADE_STEP_MS)
        }
    }

    /** BGMをフェードアウトして停止する。Dispatchers.Main から呼ぶこと。 */
    suspend fun fadeOut(durationMs: Long = 1500L) {
        val p = player ?: return
        val startVol = p.volume
        val steps = (durationMs / FADE_STEP_MS).coerceAtLeast(1)
        for (i in steps downTo 0) {
            p.volume = (startVol * i / steps).coerceIn(0f, startVol)
            delay(FADE_STEP_MS)
        }
        release()
    }

    fun release() {
        player?.release()
        player = null
    }
}
