package io.pocketdj.app.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color

data class TrackUiModel(
    val id: String,
    val title: String,
    val artist: String,
    val coverColors: List<Color>,
    val coverMotif: CoverMotif = CoverMotif.Circle,
    val hasDjBadge: Boolean = false,
    val albumArt: Bitmap? = null,
)

enum class CoverMotif { Circle, Stripe, Square, Dot, Wave }

enum class LengthPref { Short, Long }

enum class RepeatMode { Off, Context, Track }

data class PlaybackState(
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.Off,
)

data class DjIntroState(
    val shortText: String,
    val longText: String,
    val shortDurationSec: Int = 15,
    val longDurationSec: Int = 30,
)

sealed interface ScreenState {
    data object Disconnected : ScreenState

    data class Connected(
        val current: TrackUiModel,
        val previous: List<TrackUiModel>,
        val next: List<TrackUiModel>,
        val playlistName: String,
        val djIntro: DjIntroState,
        val lengthPref: LengthPref,
        val playback: PlaybackState,
        val liked: Boolean = false,
    ) : ScreenState

    data class Generating(
        val current: TrackUiModel,
        val previous: List<TrackUiModel>,
        val next: List<TrackUiModel>,
        val playlistName: String,
        val playback: PlaybackState,
    ) : ScreenState
}
