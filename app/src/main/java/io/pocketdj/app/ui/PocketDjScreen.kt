package io.pocketdj.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.foundation.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.PathParser
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.pocketdj.app.ui.theme.DjBg
import io.pocketdj.app.ui.theme.DjBorder
import io.pocketdj.app.ui.theme.DjBrand
import io.pocketdj.app.ui.theme.DjBrand2
import io.pocketdj.app.ui.theme.DjBrandSoft
import io.pocketdj.app.ui.theme.DjBrandSoftBorder
import io.pocketdj.app.ui.theme.DjSurface
import io.pocketdj.app.ui.theme.DjText
import io.pocketdj.app.ui.theme.DjTextDim
import io.pocketdj.app.ui.theme.DjTextMute
import io.pocketdj.app.ui.theme.ProgressTrack
import io.pocketdj.app.ui.theme.SpotifyFg
import io.pocketdj.app.ui.theme.SpotifyGreen

// ── Entry point ───────────────────────────────────────────────────

@Composable
fun PocketDjScreen(
    onConnectSpotify: () -> Unit = {},
    onNavigateBack: () -> Unit = {},
    onOpenSpotify: () -> Unit = {},
    onEditPlaylist: () -> Unit = {},
    viewModel: PocketDjViewModel = hiltViewModel(),
) {
    var showSettings by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val ttsOverlay by viewModel.ttsOverlay.collectAsStateWithLifecycle()
    val djEnabled by viewModel.djEnabled.collectAsStateWithLifecycle()
    val hasWebToken by viewModel.hasWebToken.collectAsStateWithLifecycle()
    val spotifyStatus by viewModel.spotifyStatus.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize()) {
        if (showAbout) {
            AboutScreen(onBack = { showAbout = false })
        } else if (showSettings) {
            SettingsScreen(onBack = { showSettings = false }, onAbout = { showAbout = true })
        } else {
            PocketDjScreenContent(
                state = state,
                djEnabled = djEnabled,
                hasWebToken = hasWebToken,
                spotifyStatus = spotifyStatus,
                onConnectSpotify = onConnectSpotify,
                onOpenSpotify = onOpenSpotify,
                onEditPlaylist = onEditPlaylist,
                onPlayPause = viewModel::onPlayPause,
                onSkipNext = viewModel::onSkipNext,
                onSkipPrevious = viewModel::onSkipPrevious,
                onSeekTo = viewModel::onSeekTo,
                onQueueItemClick = viewModel::onQueueItemClick,
                onDjToggle = viewModel::onDjToggle,
                onSpeakFunFact = viewModel::onSpeakFunFact,
                onOpenSettings = { showSettings = true },
            )
        }

        TTSOverlayLayer(ttsOverlay = ttsOverlay, onSkip = viewModel::onSkipTts)
    }
}

@Composable
internal fun PocketDjScreenContent(
    state: ScreenState,
    djEnabled: Boolean,
    hasWebToken: Boolean = false,
    spotifyStatus: String = "",
    onConnectSpotify: () -> Unit = {},
    onOpenSpotify: () -> Unit = {},
    onEditPlaylist: () -> Unit = {},
    onPlayPause: () -> Unit = {},
    onSkipNext: () -> Unit = {},
    onSkipPrevious: () -> Unit = {},
    onSeekTo: (Long) -> Unit = {},
    onQueueItemClick: (TrackUiModel) -> Unit = {},
    onDjToggle: () -> Unit = {},
    onSpeakFunFact: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
) {
    when (val s = state) {
        is ScreenState.Disconnected -> DisconnectedScreen(
            isReAuth = s.isReAuth,
            hasWebToken = hasWebToken,
            spotifyStatus = spotifyStatus,
            onConnectSpotify = onConnectSpotify,
            onOpenSpotify = onOpenSpotify,
        )
        is ScreenState.Connected -> ConnectedScreen(
            state = s,
            onOpenSpotify = onOpenSpotify,
            onEditPlaylist = onEditPlaylist,
            onPlayPause = onPlayPause,
            onSkipNext = onSkipNext,
            onSkipPrevious = onSkipPrevious,
            onSeekTo = onSeekTo,
            onQueueItemClick = onQueueItemClick,
            onDjToggle = onDjToggle,
            onSpeakFunFact = onSpeakFunFact,
            onOpenSettings = onOpenSettings,
        )
        is ScreenState.Generating -> GeneratingScreen(
            state = s,
            djEnabled = djEnabled,
            onOpenSpotify = onOpenSpotify,
            onEditPlaylist = onEditPlaylist,
            onPlayPause = onPlayPause,
            onSkipNext = onSkipNext,
            onSkipPrevious = onSkipPrevious,
            onSeekTo = onSeekTo,
            onDjToggle = onDjToggle,
            onOpenSettings = onOpenSettings,
            onSpeakFunFact = onSpeakFunFact,
        )
    }
}

@Composable
internal fun TTSOverlayLayer(ttsOverlay: TTSOverlay?, onSkip: () -> Unit) {
    AnimatedVisibility(
        visible = ttsOverlay != null,
        enter = slideInVertically(
            initialOffsetY = { it },
            animationSpec = tween(280, easing = FastOutSlowInEasing),
        ),
        exit = slideOutVertically(
            targetOffsetY = { it },
            animationSpec = tween(200, easing = FastOutSlowInEasing),
        ),
    ) {
        ttsOverlay?.let { overlay ->
            TTSOverlaySheet(overlay = overlay, onSkip = onSkip)
        }
    }
}

// ── State A / A2: Connected ───────────────────────────────────────

@Composable
private fun ConnectedScreen(
    state: ScreenState.Connected,
    onOpenSpotify: () -> Unit,
    onEditPlaylist: () -> Unit,
    onPlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onQueueItemClick: (TrackUiModel) -> Unit,
    onDjToggle: () -> Unit,
    onSpeakFunFact: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .glowBackground()
    ) {
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            MainHeader(onOpenSpotify, onOpenSettings)
            NowPlayingSection(state.current, state.playback, onSeekTo)
            FunFactButton(onClick = onSpeakFunFact)
            if (state.djEnabled) {
                val focus = state.djFocus
                if (focus?.text != null) {
                    DjIntroCard(focus = focus, onDjToggle = onDjToggle)
                } else {
                    GeneratingDjCard(track = focus?.track ?: state.current)
                }
            } else {
                DjIntroCardOff(onDjToggle = onDjToggle)
            }
            QueueSection(
                current = state.current.copy(hasDjBadge = state.djFocus?.text != null),
                next = state.next,
                onEditPlaylist = onEditPlaylist,
                onQueueItemClick = onQueueItemClick,
            )
        }
        PlaybackBar(state.playback, onPlayPause, onSkipNext, onSkipPrevious)
        Spacer(Modifier.height(24.dp))
    }
}

// ── State B: Disconnected ─────────────────────────────────────────

@Composable
private fun DisconnectedScreen(
    isReAuth: Boolean,
    hasWebToken: Boolean = false,
    spotifyStatus: String = "",
    onConnectSpotify: () -> Unit,
    onOpenSpotify: () -> Unit = {},
) {
    val title = when {
        hasWebToken -> "Spotify vinculado · Conectando..."
        isReAuth -> "Necesitas volver a vincular Spotify"
        else -> "Vincular con Spotify"
    }
    val description = when {
        hasWebToken && spotifyStatus.isNotBlank() -> spotifyStatus
        hasWebToken -> "Esperando conexión con Spotify App Remote..."
        isReAuth -> "La sesión de Spotify ha expirado.\nVuelve a vincular para recuperar la cola y la voz del DJ."
        else -> "Para ver la cola de canciones y escuchar al DJ,\nnecesitas vincular tu cuenta de Spotify."
    }
    val buttonLabel = when {
        hasWebToken -> "Abrir Spotify"
        isReAuth -> "Volver a vincular Spotify"
        else -> "Abrir Spotify y vincular"
    }
    val primaryAction = if (hasWebToken) onOpenSpotify else onConnectSpotify

    Column(
        Modifier
            .fillMaxSize()
            .background(DjBg)
    ) {
        DisconnectedHeader()
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Row(
                Modifier.padding(bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(64.dp)
                        .shadow(12.dp, RoundedCornerShape(18.dp))
                        .clip(RoundedCornerShape(18.dp))
                        .background(Brush.linearGradient(listOf(DjBrand, DjBrand2))),
                    contentAlignment = Alignment.Center,
                ) { SparkleIcon(28.dp, Color.White) }

                Canvas(Modifier.size(40.dp, 32.dp)) {
                    val sw = 2.dp.toPx()
                    drawLine(DjTextMute, Offset(4f, size.height / 2), Offset(14f, size.height / 2), sw, StrokeCap.Round)
                    drawLine(DjTextMute, Offset(26f, size.height / 2), Offset(36f, size.height / 2), sw, StrokeCap.Round)
                    val bw = 2.4f.dp.toPx()
                    val y1 = size.height * 10f / 32f; val y2 = size.height * 22f / 32f
                    drawLine(DjBrand, Offset(14f, y1), Offset(14f, y2), bw, StrokeCap.Round)
                    drawLine(DjBrand, Offset(26f, y1), Offset(26f, y2), bw, StrokeCap.Round)
                }

                Box(
                    Modifier
                        .size(64.dp)
                        .alpha(0.7f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0x0AFFFFFF))
                        .border(1.dp, DjBorder, RoundedCornerShape(18.dp)),
                    contentAlignment = Alignment.Center,
                ) { SpotifyGlyphIcon(36.dp) }
            }

            Text(
                title,
                color = DjText, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                lineHeight = (20 * 1.4).sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.padding(bottom = 10.dp),
            )
            Text(
                description,
                color = DjTextDim, fontSize = 13.sp, lineHeight = (13 * 1.7).sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.padding(bottom = 28.dp),
            )

            Box(
                Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .shadow(10.dp, RoundedCornerShape(999.dp))
                    .clip(RoundedCornerShape(999.dp))
                    .background(SpotifyGreen)
                    .clickable(onClick = primaryAction),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SpotifyGlyphIcon(20.dp)
                    Text(buttonLabel, color = SpotifyFg, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, null, tint = SpotifyFg, modifier = Modifier.size(14.dp))
                }
            }

            if (hasWebToken) {
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .border(BorderStroke(1.dp, DjBorder), RoundedCornerShape(999.dp))
                        .background(Color(0x0AFFFFFF))
                        .clickable(onClick = onConnectSpotify),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Volver a vincular cuenta",
                        color = DjTextDim,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        Box(Modifier.alpha(0.35f)) {
            PlaybackBar(PlaybackState(), onPlayPause = {}, enabled = false)
        }
        Spacer(Modifier.height(24.dp))
    }
}

// ── State C: Generating ───────────────────────────────────────────

@Composable
private fun GeneratingScreen(
    state: ScreenState.Generating,
    djEnabled: Boolean,
    onOpenSpotify: () -> Unit,
    onEditPlaylist: () -> Unit,
    onPlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onDjToggle: () -> Unit,
    onOpenSettings: () -> Unit,
    onSpeakFunFact: () -> Unit,
) {
    Column(Modifier.fillMaxSize().glowBackground()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            MainHeader(onOpenSpotify, onOpenSettings)
            NowPlayingSection(state.current, state.playback, onSeekTo)
            FunFactButton(onClick = onSpeakFunFact)
            if (djEnabled) {
                val focus = state.djFocus
                if (focus?.text != null) {
                    DjIntroCard(focus = focus, onDjToggle = onDjToggle)
                } else {
                    GeneratingDjCard(track = state.current, onDjToggle = onDjToggle)
                }
            } else {
                DjIntroCardOff(onDjToggle = onDjToggle)
            }
            QueueSection(
                current = state.current,
                next = state.next,
                onEditPlaylist = onEditPlaylist,
            )
        }
        PlaybackBar(state.playback, onPlayPause, onSkipNext, onSkipPrevious)
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun FunFactButton(onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(DjBrandSoft)
            .border(BorderStroke(1.dp, DjBrandSoftBorder), RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SparkleIcon(14.dp, DjBrand2)
        Text(
            "Dato curioso de esta canción",
            color = DjBrand2,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

// ── Header ────────────────────────────────────────────────────────

@Composable
private fun MainHeader(onOpenSpotify: () -> Unit, onOpenSettings: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(48.dp)
            .padding(start = 16.dp, top = 8.dp, end = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PocketDjBadge(size = 28.dp)
        Spacer(Modifier.width(8.dp))
        Text(
            "Pocket DJ",
            color = DjText,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.3.sp,
        )
        Spacer(Modifier.weight(1f))
        SpotifyPill(onOpenSpotify)
        Spacer(Modifier.width(4.dp))
        IconButton(onClick = onOpenSettings, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Default.Settings, null, tint = DjTextDim, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun DisconnectedHeader() {
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(48.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Pocket DJ", color = DjTextDim, fontSize = 11.sp, letterSpacing = 0.4.sp)
            Text("Desconectado", color = DjTextMute, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun PocketDjBadge(size: Dp = 28.dp) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(DjBrand, DjBrand2))),
        contentAlignment = Alignment.Center,
    ) {
        SparkleIcon(size * 0.57f, Color.White)
    }
}

@Composable
private fun SpotifyPill(onClick: () -> Unit) {
    Row(
        Modifier
            .height(32.dp)
            .clip(RoundedCornerShape(999.dp))
            .border(BorderStroke(1.dp, DjBorder), RoundedCornerShape(999.dp))
            .background(Color(0x0FFFFFFF))
            .clickable(onClick = onClick)
            .padding(start = 8.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SpotifyGlyphIcon(16.dp)
        Text("Spotify", color = DjText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Icon(Icons.AutoMirrored.Filled.OpenInNew, null, tint = DjTextDim, modifier = Modifier.size(12.dp))
    }
}

// ── Now Playing ───────────────────────────────────────────────────

@Composable
private fun NowPlayingSection(
    track: TrackUiModel,
    playback: PlaybackState,
    onSeekTo: (Long) -> Unit,
) {
    val pct = if (playback.durationMs > 0) playback.positionMs.toFloat() / playback.durationMs else 0f
    var draggingRatio by remember { mutableStateOf<Float?>(null) }
    val displayPct = draggingRatio ?: pct

    val albumGlowInf = rememberInfiniteTransition(label = "albumGlow")
    val albumGlowAlpha by albumGlowInf.animateFloat(
        0.1f, 0.75f,
        infiniteRepeatable(tween(4000, easing = FastOutSlowInEasing), AnimRepeatMode.Reverse),
        "albumGlowAlpha",
    )
    val effectiveGlow = if (playback.isPlaying) albumGlowAlpha else 0f

    Column(Modifier.padding(start = 20.dp, top = 4.dp, end = 20.dp, bottom = 18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(72.dp)
                        .blur(20.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
                        .background(Color(0xFFFF7A59).copy(alpha = effectiveGlow), RoundedCornerShape(10.dp))
                )
                Box(
                    Modifier
                        .size(72.dp)
                        .shadow(8.dp, RoundedCornerShape(10.dp))
                        .clip(RoundedCornerShape(10.dp))
                ) {
                    val art = track.albumArt
                    if (art != null) {
                        Image(
                            bitmap = art.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        CoverArt(72.dp, track.coverColors, track.coverMotif, 10.dp)
                    }
                }
            }
            Column(Modifier.weight(1f)) {
                Text(track.title, color = DjText, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.artist, color = DjTextDim, fontSize = 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp))
            }
        }
        Spacer(Modifier.height(14.dp))
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(20.dp)
                .pointerInput(playback.durationMs) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            draggingRatio = (offset.x / size.width).coerceIn(0f, 1f)
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            draggingRatio = (change.position.x / size.width).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            draggingRatio?.let { onSeekTo((it * playback.durationMs).toLong()) }
                            draggingRatio = null
                        },
                        onDragCancel = {
                            draggingRatio = null
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val ratio = (offset.x / size.width).coerceIn(0f, 1f)
                        onSeekTo((ratio * playback.durationMs).toLong())
                    }
                }
        ) {
            val h = 3.dp.toPx(); val cy = size.height / 2
            drawRoundRect(ProgressTrack, Offset(0f, cy - h / 2), Size(size.width, h), CornerRadius(h))
            if (displayPct > 0) drawRoundRect(DjText, Offset(0f, cy - h / 2), Size(size.width * displayPct, h), CornerRadius(h))
            val thumbX = size.width * displayPct
            drawCircle(Color.White.copy(alpha = 0.28f), 9.dp.toPx(), Offset(thumbX, cy + 1.dp.toPx()))
            drawCircle(DjText, 6.dp.toPx(), Offset(thumbX, cy))
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(fmtMs(playback.positionMs), color = DjTextDim, fontSize = 11.sp)
            Text("-${fmtMs(playback.durationMs - playback.positionMs)}", color = DjTextDim, fontSize = 11.sp)
        }
    }
}

// ── DJ Intro Card ─────────────────────────────────────────────────

@Composable
private fun DjIntroCard(
    focus: DjFocusState,
    onDjToggle: () -> Unit,
) {
    val text = focus.text ?: ""
    val displayTrack = focus.track

    val edgeSweepInf = rememberInfiniteTransition(label = "edgeSweep")
    val sweepAlpha by edgeSweepInf.animateFloat(
        0.55f, 1.0f,
        infiniteRepeatable(tween(4000, easing = FastOutSlowInEasing), AnimRepeatMode.Reverse),
        "sweepAlpha",
    )

    Box(
        Modifier
            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
            .clip(RoundedCornerShape(18.dp))
            .drawBehind {
                drawRect(
                    Brush.verticalGradient(
                        0f to Color(0x21FF7A59),
                        0.6f to Color(0x0AFF7A59),
                        1f to Color(0x0FFF7A59),
                    )
                )
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(Color(0x0FFFB86B), Color.Transparent),
                        center = Offset(size.width * 0.2f, size.height * 0.15f),
                        radius = size.width * 0.4f,
                    )
                )
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(Color(0x0DFF7A59), Color.Transparent),
                        center = Offset(size.width * 0.8f, size.height * 0.85f),
                        radius = size.width * 0.5f,
                    )
                )
            }
            .border(1.dp, DjBrandSoftBorder, RoundedCornerShape(18.dp))
    ) {
        Column(Modifier.padding(start = 16.dp, top = 18.dp, end = 16.dp, bottom = 14.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(28.dp)
                        .drawBehind {
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(Color(0x40FF7A59), Color.Transparent),
                                    center = Offset(size.width / 2f, size.height / 2f),
                                    radius = size.width / 2f + 4.dp.toPx(),
                                )
                            )
                        }
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(DjBrand, DjBrand2))),
                    contentAlignment = Alignment.Center,
                ) { SparkleIcon(16.dp, Color.White) }
                Spacer(Modifier.width(10.dp))
                Text(
                    "Pocket DJ · Presentación",
                    color = DjBrand2, fontSize = 12.sp,
                    fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp,
                )
                Spacer(Modifier.weight(1f))
                DjToggle(on = true, onClick = onDjToggle)
            }
            val bracketStyle = SpanStyle(color = DjBrand2, fontWeight = FontWeight.Bold)
            Text(
                buildAnnotatedString {
                    pushStyle(bracketStyle); append("“"); pop()
                    append(text)
                    pushStyle(bracketStyle); append("”"); pop()
                },
                color = DjText, fontSize = 14.sp, lineHeight = (14 * 1.7).sp,
                letterSpacing = 0.1.sp,
            )
            CardFooter(displayTrack, generating = false)
        }

        Canvas(
            Modifier
                .fillMaxWidth()
                .height(1.5.dp)
                .align(Alignment.TopCenter)
                .alpha(sweepAlpha),
        ) {
            drawRect(
                Brush.horizontalGradient(
                    0f to Color.Transparent,
                    0.3f to Color(0xFFFF7A59),
                    0.5f to Color(0xFFFFB86B),
                    0.7f to Color(0xFFFF7A59),
                    1f to Color.Transparent,
                )
            )
        }
    }
}

@Composable
private fun DjIntroCardOff(onDjToggle: () -> Unit) {
    Row(
        Modifier
            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Brush.verticalGradient(listOf(Color(0x06FFFFFF), Color(0x03FFFFFF))))
            .border(1.dp, Color(0x0FFFFFFF), RoundedCornerShape(18.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(Color(0x0FFFFFFF))
                .border(1.dp, Color(0x0FFFFFFF), CircleShape),
            contentAlignment = Alignment.Center,
        ) { SparkleIcon(14.dp, DjTextMute) }
        Column(Modifier.weight(1f)) {
            Text("Presentación en pausa", color = DjTextDim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text("Actívalo para que el DJ hable entre canciones", color = DjTextMute, fontSize = 11.sp,
                modifier = Modifier.padding(top = 2.dp))
        }
        DjToggle(on = false, onClick = onDjToggle)
    }
}

@Composable
private fun DjToggle(on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(width = 42.dp, height = 24.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (on) DjBrand else Color(0x1FFFFFFF))
            .clickable(onClick = onClick)
    ) {
        Box(
            Modifier
                .padding(2.dp)
                .size(20.dp)
                .align(if (on) Alignment.CenterEnd else Alignment.CenterStart)
                .clip(CircleShape)
                .background(Color.White)
        )
    }
}

// ── Generating DJ Card ────────────────────────────────────────────

@Composable
private fun GeneratingDjCard(track: TrackUiModel, onDjToggle: () -> Unit = {}) {
    val inf = rememberInfiniteTransition(label = "pulse")
    val pulseScale by inf.animateFloat(1f, 1.12f,
        infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), AnimRepeatMode.Reverse), "scale")
    val pulseAlpha by inf.animateFloat(1f, 0.82f,
        infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), AnimRepeatMode.Reverse), "alpha")

    Column(
        Modifier
            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.verticalGradient(listOf(Color(0x1AFF7A59), Color(0x0AFF7A59))))
            .border(1.dp, DjBrandSoftBorder, RoundedCornerShape(16.dp))
            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 14.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(24.dp).scale(pulseScale).alpha(pulseAlpha)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(DjBrand, DjBrand2))),
                contentAlignment = Alignment.Center,
            ) { SparkleIcon(14.dp, Color.White) }
            Spacer(Modifier.width(8.dp))
            Text("Pocket DJ · Presentación", color = DjBrand2, fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp)
            Spacer(Modifier.width(6.dp))
            ThinkingDots()
            Spacer(Modifier.weight(1f))
            DjToggle(on = true, onClick = onDjToggle)
        }
        Column(verticalArrangement = Arrangement.spacedBy(9.dp), modifier = Modifier.padding(bottom = 6.dp)) {
            ShimmerLine(0.92f); ShimmerLine(1.0f); ShimmerLine(0.74f)
        }
        CardFooter(track, generating = true)
    }
}

@Composable
private fun CardFooter(track: TrackUiModel, generating: Boolean) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 14.dp)
            .drawBehind { drawLine(DjBrandSoftBorder, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }
            .padding(top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TrackThumbnail(32.dp, track, 4.dp)
        Column(Modifier.weight(1f)) {
            Text(track.title, color = DjText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, color = DjTextDim, fontSize = 11.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (generating) {
                AnimatedWaveBars(); Text("Preparando…", color = DjBrand2, fontSize = 11.sp)
            } else {
                MiniWaveBars(); Text("Antes de la canción", color = DjBrand2, fontSize = 11.sp)
            }
        }
    }
}

// ── Queue ─────────────────────────────────────────────────────────

@Composable
private fun QueueSection(
    current: TrackUiModel,
    next: List<TrackUiModel>,
    onEditPlaylist: () -> Unit,
    onQueueItemClick: ((TrackUiModel) -> Unit)? = null,
) {
    Column(Modifier.padding(horizontal = 8.dp).padding(top = 4.dp, bottom = 12.dp)) {
        QueueHeader(
            label = "A continuación",
            action = {
                Row(
                    Modifier.clickable(onClick = onEditPlaylist).padding(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SpotifyGlyphIcon(12.dp)
                    Text("Editar en Spotify", color = DjTextDim, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, null, tint = DjTextDim, modifier = Modifier.size(10.dp))
                }
            }
        )
        QueueRow(
            track = current,
            highlight = true,
            hasDjBadge = current.hasDjBadge,
            onClick = onQueueItemClick?.let { { it(current) } },
        )
        next.forEachIndexed { index, track ->
            QueueRow(
                track = track,
                highlight = false,
                hasDjBadge = track.hasDjBadge,
                isGenerating = index < 3 && !track.hasDjBadge,
                onClick = if (track.hasDjBadge && onQueueItemClick != null) {
                    { onQueueItemClick(track) }
                } else null,
            )
        }
    }
}

@Composable
private fun QueueHeader(label: String, action: (@Composable () -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, top = 10.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = DjText, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.2.sp)
        Spacer(Modifier.weight(1f))
        action?.invoke()
    }
}

@Composable
private fun TrackThumbnail(size: Dp, track: TrackUiModel, corner: Dp) {
    val art = track.albumArt
    val imageUrl = track.albumImageUrl
    when {
        art != null -> Image(
            bitmap = art.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).clip(RoundedCornerShape(corner)),
        )
        imageUrl != null -> AsyncImage(
            model = imageUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).clip(RoundedCornerShape(corner)),
        )
        else -> CoverArt(size, track.coverColors, track.coverMotif, corner)
    }
}

@Composable
private fun QueueRow(
    track: TrackUiModel,
    dim: Boolean = false,
    highlight: Boolean = false,
    hasDjBadge: Boolean = false,
    isGenerating: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val accentBrush = Brush.verticalGradient(listOf(DjBrand, DjBrand2))
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (dim) 0.5f else 1f)
            .clip(RoundedCornerShape(10.dp))
            .background(if (highlight) Color(0x0DFF7A59) else Color.Transparent)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .drawBehind {
                if (highlight) {
                    val lineW = 2.5.dp.toPx()
                    val vPad = 10.dp.toPx()
                    drawRect(
                        brush = accentBrush,
                        topLeft = Offset(0f, vPad),
                        size = Size(lineW, size.height - vPad * 2),
                    )
                }
            }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TrackThumbnail(44.dp, track, 5.dp)
        Column(Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    track.title, color = DjText,
                    fontSize = 14.sp,
                    fontWeight = if (highlight) FontWeight.SemiBold else FontWeight(500),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isGenerating) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(DjBrandSoft)
                            .border(1.dp, DjBrandSoftBorder, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) { ThinkingDots() }
                } else if (hasDjBadge) {
                    Text(
                        "DJ", color = DjBrand2, fontSize = 9.sp,
                        fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(DjBrandSoft)
                            .border(1.dp, DjBrandSoftBorder, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 2.5.dp),
                    )
                }
            }
            Text(
                track.artist, color = DjTextDim, fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

// ── Playback Bar ──────────────────────────────────────────────────

@Composable
private fun PlaybackBar(
    playback: PlaybackState,
    onPlayPause: () -> Unit,
    onSkipNext: () -> Unit = {},
    onSkipPrevious: () -> Unit = {},
    enabled: Boolean = true,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .drawBehind {
                drawLine(DjBorder, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx())
                drawRect(Brush.verticalGradient(listOf(Color(0x06FFFFFF), Color.Transparent)))
            }
            .padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(36.dp, Alignment.CenterHorizontally),
    ) {
        Box(
            Modifier
                .size(48.dp)
                .let { if (enabled) it.clickable(onClick = onSkipPrevious) else it },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.SkipPrevious, null, tint = DjText, modifier = Modifier.size(28.dp))
        }
        Box(
            Modifier
                .size(64.dp)
                .shadow(10.dp, CircleShape)
                .clip(CircleShape)
                .background(DjText)
                .let { if (enabled) it.clickable(onClick = onPlayPause) else it },
            contentAlignment = Alignment.Center,
        ) {
            val icon = if (playback.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow
            Icon(icon, null, tint = Color(0xFF0A0A0D), modifier = Modifier.size(28.dp))
        }
        Box(
            Modifier
                .size(48.dp)
                .let { if (enabled) it.clickable(onClick = onSkipNext) else it },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.SkipNext, null, tint = DjText, modifier = Modifier.size(28.dp))
        }
    }
}

// ── Cover Art placeholder ─────────────────────────────────────────

@Composable
private fun CoverArt(size: Dp, colors: List<Color>, motif: CoverMotif, cornerRadius: Dp) {
    val a = colors.getOrElse(0) { DjSurface }
    val b = colors.getOrElse(1) { DjBrand }
    val c = colors.getOrElse(2) { DjBrand2 }
    Box(
        Modifier
            .size(size)
            .shadow(8.dp, RoundedCornerShape(cornerRadius))
            .clip(RoundedCornerShape(cornerRadius))
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.linearGradient(listOf(a, b), Offset.Zero, Offset(this.size.width, this.size.height)))
            when (motif) {
                CoverMotif.Circle -> drawCircle(c.copy(alpha = 0.55f),
                    this.size.minDimension * 0.45f,
                    Offset(this.size.width * 0.8f, this.size.height * 0.8f))
                CoverMotif.Square -> {
                    val pad = this.size.minDimension * 0.12f
                    val s = this.size.minDimension * 0.46f
                    drawRect(c.copy(alpha = 0.7f), Offset(pad, pad), Size(s, s),
                        style = Stroke(maxOf(2f, this.size.minDimension * 0.04f)))
                }
                CoverMotif.Dot -> {
                    drawCircle(c.copy(alpha = 0.85f), this.size.minDimension * 0.09f,
                        Offset(this.size.width * 0.27f, this.size.height * 0.31f))
                    drawCircle(c.copy(alpha = 0.5f), this.size.minDimension * 0.16f,
                        Offset(this.size.width * 0.73f, this.size.height * 0.68f))
                }
                CoverMotif.Stripe -> {
                    val stripe = this.size.minDimension * 0.06f
                    val gap = this.size.minDimension * 0.18f
                    var x = -this.size.width
                    while (x < this.size.width * 2) {
                        drawLine(c.copy(alpha = 0.45f), Offset(x, 0f),
                            Offset(x + this.size.width, this.size.height), stripe)
                        x += gap
                    }
                }
                CoverMotif.Wave -> {
                    val w = this.size.width; val h = this.size.height
                    drawPath(Path().apply {
                        moveTo(0f, h * 0.65f); quadraticTo(w * 0.25f, h * 0.45f, w * 0.5f, h * 0.65f)
                        quadraticTo(w * 0.75f, h * 0.85f, w, h * 0.65f); lineTo(w, h); lineTo(0f, h); close()
                    }, c.copy(alpha = 0.55f))
                    drawPath(Path().apply {
                        moveTo(0f, h * 0.75f); quadraticTo(w * 0.25f, h * 0.55f, w * 0.5f, h * 0.75f)
                        quadraticTo(w * 0.75f, h * 0.95f, w, h * 0.75f); lineTo(w, h); lineTo(0f, h); close()
                    }, c.copy(alpha = 0.4f))
                }
            }
        }
    }
}

// ── Small graphic components ──────────────────────────────────────

@Composable
private fun SpotifyGlyphIcon(size: Dp = 16.dp) {
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension / 24f
        drawCircle(SpotifyGreen, 10 * s, Offset(12 * s, 12 * s))
        fun arc(x1: Float, y1: Float, cx1: Float, cy1: Float, cx2: Float, cy2: Float, x2: Float, y2: Float, sw: Float) {
            drawPath(Path().apply { moveTo(x1 * s, y1 * s); cubicTo(cx1 * s, cy1 * s, cx2 * s, cy2 * s, x2 * s, y2 * s) },
                SpotifyFg, style = Stroke(sw * s, cap = StrokeCap.Round))
        }
        arc(7f, 10.5f, 10.2f, 9.5f, 14f, 9.7f, 17f, 11.3f, 2f)
        arc(7.6f, 13.4f, 10.2f, 12.6f, 13.4f, 12.8f, 15.8f, 14.1f, 1.6f)
        arc(8.2f, 16f, 10.2f, 15.4f, 12.6f, 15.6f, 14.4f, 16.5f, 1.3f)
    }
}

@Composable
private fun SparkleIcon(size: Dp, tint: Color) {
    val path = remember {
        PathParser.createPathFromPathData(
            "M12 2l1.8 5.2L19 9l-5.2 1.8L12 16l-1.8-5.2L5 9l5.2-1.8L12 2z" +
                    "M19 14l.8 2.2L22 17l-2.2.8L19 20l-.8-2.2L16 17l2.2-.8L19 14z"
        ).asComposePath()
    }
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension / 24f
        scale(s, s, Offset.Zero) { drawPath(path, tint) }
    }
}


@Composable
private fun MiniWaveBars() {
    Row(Modifier.height(12.dp), horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        intArrayOf(4, 8, 5, 11, 7, 10, 4, 9, 6).forEach { h ->
            Box(Modifier.width(2.dp).height(h.dp).clip(RoundedCornerShape(1.dp))
                .background(Brush.verticalGradient(listOf(DjBrand, DjBrand2))))
        }
    }
}

@Composable
private fun AnimatedWaveBars() {
    Row(Modifier.height(12.dp), horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        repeat(9) { i ->
            val inf = rememberInfiniteTransition(label = "bar$i")
            val h by inf.animateFloat(3f, 12f,
                infiniteRepeatable(tween(900, i * 80, FastOutSlowInEasing), AnimRepeatMode.Reverse), "h$i")
            Box(Modifier.width(2.dp).height(h.dp).clip(RoundedCornerShape(1.dp))
                .background(Brush.verticalGradient(listOf(DjBrand, DjBrand2))))
        }
    }
}

@Composable
private fun ThinkingDots() {
    Row(Modifier.padding(start = 2.dp), horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { i ->
            val inf = rememberInfiniteTransition(label = "dot$i")
            val a by inf.animateFloat(0.25f, 1f,
                infiniteRepeatable(tween(1200, i * 150, FastOutSlowInEasing), AnimRepeatMode.Reverse), "a$i")
            Box(Modifier.size(4.dp).alpha(a).background(DjBrand2, CircleShape))
        }
    }
}

@Composable
private fun ShimmerLine(fraction: Float) {
    val inf = rememberInfiniteTransition(label = "shimmer")
    val progress by inf.animateFloat(0f, 1f,
        infiniteRepeatable(tween(1600, easing = LinearEasing)), "shimmerP")
    BoxWithConstraints(
        Modifier.fillMaxWidth(fraction).height(12.dp).clip(RoundedCornerShape(4.dp))
    ) {
        val w = constraints.maxWidth.toFloat()
        Canvas(Modifier.fillMaxSize()) {
            val x = (progress * 2f - 1f) * w
            drawRect(Brush.linearGradient(
                listOf(Color(0x1AFF7A59), Color(0x38FFB86B), Color(0x1AFF7A59)),
                Offset(x - w, 0f), Offset(x + w, 0f),
            ))
        }
    }
}

// ── TTS Overlay (G) ───────────────────────────────────────────────

@Composable
private fun TTSOverlaySheet(overlay: TTSOverlay, onSkip: () -> Unit) {
    val fullText = overlay.spokenSoFar
    var displayedChars by remember { mutableIntStateOf(0) }

    LaunchedEffect(fullText) {
        displayedChars = 0
        for (i in fullText.indices) {
            delay(80L)
            displayedChars = i + 1
        }
    }
    val displayText = fullText.take(displayedChars)
    val isTyping = displayedChars < fullText.length

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x80000000))
        )

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .drawBehind {
                    drawLine(DjBrandSoftBorder, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx())
                }
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(
                    Brush.verticalGradient(listOf(DjSurface, DjBg))
                )
                .padding(start = 20.dp, top = 16.dp, end = 20.dp, bottom = 32.dp)
        ) {
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0x38FFFFFF))
            )

            Spacer(Modifier.height(18.dp))

            val inf = rememberInfiniteTransition(label = "ttsHeaderPulse")
            val pulseScale by inf.animateFloat(
                1f, 1.1f,
                infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), AnimRepeatMode.Reverse),
                "ttsScale",
            )
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .size(28.dp)
                        .scale(pulseScale)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(DjBrand, DjBrand2))),
                    contentAlignment = Alignment.Center,
                ) { SparkleIcon(16.dp, Color.White) }
                Text(
                    "El DJ está hablando",
                    color = DjBrand2,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.4.sp,
                )
                Spacer(Modifier.weight(1f))
                AnimatedWaveBars()
            }

            Spacer(Modifier.height(14.dp))

            val textScrollState = rememberScrollState()
            LaunchedEffect(displayText) { textScrollState.animateScrollTo(textScrollState.maxValue) }
            val bracketStyle = SpanStyle(color = DjBrand2, fontWeight = FontWeight.Bold)
            Column(
                Modifier
                    .heightIn(max = 240.dp)
                    .verticalScroll(textScrollState),
            ) {
                Text(
                    buildAnnotatedString {
                        pushStyle(bracketStyle); append("“"); pop()
                        append(displayText)
                        if (isTyping) append("…")
                        pushStyle(bracketStyle); append("”"); pop()
                    },
                    color = DjText,
                    fontSize = 15.sp,
                    lineHeight = (15 * 1.7).sp,
                    letterSpacing = 0.1.sp,
                )
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 16.dp)
                    .height(1.dp)
                    .background(DjBorder)
            )

            val nextTrack = overlay.nextTrack
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    val inf = rememberInfiniteTransition(label = "overlayAlbumGlow")
                    val glowAlpha by inf.animateFloat(
                        0.15f, 0.6f,
                        infiniteRepeatable(tween(3000, easing = FastOutSlowInEasing), AnimRepeatMode.Reverse),
                        "overlayGlowAlpha",
                    )
                    Box(
                        Modifier
                            .size(56.dp)
                            .blur(16.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
                            .background(Color(0xFFFF7A59).copy(alpha = glowAlpha), RoundedCornerShape(10.dp))
                    )
                    Box(
                        Modifier
                            .size(56.dp)
                            .shadow(8.dp, RoundedCornerShape(10.dp))
                            .clip(RoundedCornerShape(10.dp))
                    ) {
                        TrackThumbnail(56.dp, nextTrack, 10.dp)
                    }
                }
                Column(Modifier.weight(1f)) {
                    if (nextTrack.title.isNotEmpty()) {
                        Text(
                            "Siguiente canción",
                            color = DjBrand2, fontSize = 10.sp,
                            fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp,
                            modifier = Modifier.padding(bottom = 2.dp),
                        )
                        Text(
                            nextTrack.title,
                            color = DjText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            nextTrack.artist,
                            color = DjTextDim, fontSize = 11.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Text(
                    "Omitir",
                    color = DjTextMute,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable(onClick = onSkip)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }
        }
    }
}

// ── Utilities ─────────────────────────────────────────────────────

private fun Modifier.glowBackground(): Modifier = this
    .background(DjBg)
    .drawBehind {
        drawRect(Brush.radialGradient(
            listOf(Color(0x2EFF7A59), Color.Transparent),
            Offset(size.width / 2f, 0f),
            size.width * 0.6f,
        ))
    }

private fun fmtMs(ms: Long): String {
    val s = (ms / 1000).toInt()
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}