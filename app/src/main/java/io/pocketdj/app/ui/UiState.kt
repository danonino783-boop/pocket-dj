package io.pocketdj.app.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color

data class TrackUiModel(
    val id: String,
    val title: String,
    val artist: String,
    val uri: String = "",
    val coverColors: List<Color>,
    val coverMotif: CoverMotif = CoverMotif.Circle,
    val hasDjBadge: Boolean = false,
    val albumArt: Bitmap? = null,
    val albumImageUrl: String? = null,
)

/** キューアイテムをクリックして確認中のDJ先読みテキスト */
data class DjPreviewState(
    val track: TrackUiModel,
    val text: String,
)

/** TTS読み上げ中オーバーレイ（G）: 読み上げ進行テキストと直後に再生される曲 */
data class TTSOverlay(
    val spokenSoFar: String,
    val nextTrack: TrackUiModel,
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
    /** isReAuth=false: 初回連携、isReAuth=true: トークン期限切れによる再連携 */
    data class Disconnected(val isReAuth: Boolean = false) : ScreenState

    data class Connected(
        val current: TrackUiModel,
        val previous: List<TrackUiModel>,
        val next: List<TrackUiModel>,
        val playlistName: String,
        val djIntro: DjIntroState?,
        val djPreview: DjPreviewState? = null,
        val lengthPref: LengthPref,
        val playback: PlaybackState,
        val djEnabled: Boolean = true,
    ) : ScreenState

    data class Generating(
        val current: TrackUiModel,
        val previous: List<TrackUiModel>,
        val next: List<TrackUiModel>,
        val playlistName: String,
        val playback: PlaybackState,
    ) : ScreenState
}
