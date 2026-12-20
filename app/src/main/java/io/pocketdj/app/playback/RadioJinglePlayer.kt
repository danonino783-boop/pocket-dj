package io.pocketdj.app.playback

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

private const val TAG = "RadioJinglePlayer"
private const val SAMPLE_RATE = 44100

enum class JingleType { NEWS, WEATHER, DISCOVERY }

class RadioJinglePlayer {

    suspend fun play(type: JingleType) = withContext(Dispatchers.IO) {
        runCatching {
            val pcm = when (type) {
                JingleType.NEWS -> buildChime(
                    notes = listOf(523.25 to 0.22, 659.25 to 0.22, 783.99 to 0.34),
                    volume = 0.28,
                )
                JingleType.WEATHER -> buildChime(
                    notes = listOf(440.00 to 0.28, 554.37 to 0.38),
                    volume = 0.24,
                )
                JingleType.DISCOVERY -> buildChime(
                    notes = listOf(587.33 to 0.18, 739.99 to 0.18, 880.00 to 0.34),
                    volume = 0.26,
                )
            }

            val bufferBytes = pcm.size * 2
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(bufferBytes)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()

            try {
                track.write(pcm, 0, pcm.size)
                track.play()
                val durationMs = (pcm.size * 1000L) / SAMPLE_RATE
                delay(durationMs + 80L)
            } finally {
                runCatching { track.stop() }
                track.release()
            }
        }.onFailure { e ->
            Log.w(TAG, "No se pudo reproducir la cortinilla ($type): ${e.message}")
        }
    }

    private fun buildChime(
        notes: List<Pair<Double, Double>>,
        volume: Double,
    ): ShortArray {
        val totalSamples = notes.sumOf { (_, sec) -> (sec * SAMPLE_RATE).toInt() }
        val output = ShortArray(totalSamples)
        var offset = 0

        for ((freq, durationSec) in notes) {
            val count = (durationSec * SAMPLE_RATE).toInt()
            val attackSamples = (0.015 * SAMPLE_RATE).toInt().coerceAtLeast(1)
            for (i in 0 until count) {
                val t = i.toDouble() / SAMPLE_RATE
                val attack = min(1.0, i.toDouble() / attackSamples)
                val decay = exp(-5.0 * (i.toDouble() / count))
                val wave = 0.8 * sin(2.0 * PI * freq * t) + 0.2 * sin(2.0 * PI * freq * 2.0 * t)
                val sample = (wave * attack * decay * volume * Short.MAX_VALUE).toInt()
                output[offset + i] = sample.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
            offset += count
        }
        return output
    }
}