package io.pocketdj.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import io.pocketdj.app.llm.ModelState
import io.pocketdj.app.radio.FREE_TALK_INTERVAL_MAX
import io.pocketdj.app.radio.FREE_TALK_INTERVAL_MIN
import io.pocketdj.app.radio.GREETING_MAX_LENGTH
import io.pocketdj.app.radio.PREFECTURE_LOCATIONS
import io.pocketdj.app.radio.RadioSettings
import io.pocketdj.app.radio.STATION_ID_MAX_ITEMS
import io.pocketdj.app.radio.STATION_ID_MAX_LENGTH
import io.pocketdj.app.radio.TimePeriod
import io.pocketdj.app.radio.prefectureByKey
import io.pocketdj.app.ui.theme.DjAccentLine
import io.pocketdj.app.ui.theme.DjBg
import io.pocketdj.app.ui.theme.DjBorder
import io.pocketdj.app.ui.theme.DjBorderSoft
import io.pocketdj.app.ui.theme.DjBrand
import io.pocketdj.app.ui.theme.DjBrand2
import io.pocketdj.app.ui.theme.DjBrandSoft
import io.pocketdj.app.ui.theme.DjBrandSoftBorder
import io.pocketdj.app.ui.theme.DjDanger
import io.pocketdj.app.ui.theme.DjLabel
import io.pocketdj.app.ui.theme.DjSubPanel
import io.pocketdj.app.ui.theme.DjSurface
import io.pocketdj.app.ui.theme.DjText
import io.pocketdj.app.ui.theme.DjTextDim
import io.pocketdj.app.ui.theme.DjTextMute
import io.pocketdj.app.ui.theme.SpotifyGreen
import io.pocketdj.app.radio.DjPersonality
import io.pocketdj.app.radio.StationReminder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import io.pocketdj.app.radio.NhkNewsRepository
import androidx.compose.ui.text.input.PasswordVisualTransformation
import io.pocketdj.app.llm.GeminiCloudClient
import io.pocketdj.app.tts.KokoroState
import io.pocketdj.app.tts.KokoroTtsEngine
import androidx.compose.material3.LinearProgressIndicator

@Composable
fun SettingsScreen(onBack: () -> Unit, onAbout: () -> Unit = {}) {
    BackHandler(onBack = onBack)
    val viewModel: SettingsViewModel = hiltViewModel()
    val radioSettings by viewModel.radioSettings.collectAsState()
    val sleepTimerEndMs by viewModel.sleepTimerEndMs.collectAsState()
    val modelState by viewModel.modelState.collectAsState()
    val hasCloudApiKey by viewModel.hasCloudApiKey.collectAsState()
    val isLlmReady = (modelState is ModelState.Ready) || (radioSettings.cloudLlmEnabled && hasCloudApiKey)
    var detailMode by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .background(DjBg)
    ) {
        // ── Header ──────────────────────────────────────────────────
        Column(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(start = 4.dp, end = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = DjText, modifier = Modifier.size(24.dp))
                }
                Text(
                    "Ajustes",
                    color = DjText,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                SettingsModeSwitch(detailMode = detailMode, onToggle = { detailMode = it })
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(DjBorderSoft)
            )
        }

        // ── Body ────────────────────────────────────────────────────
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp)
        ) {

  // Section 1: Voz del DJ
            SettingsSectionLabel("Voz del DJ")
            KokoroVoiceCard()
            Spacer(Modifier.height(8.dp))
            SettingsCard {
                SettingsSliderRow(
                    label = "Velocidad de voz",
                    value = radioSettings.ttsSpeechRate,
                    onValueChange = { viewModel.setSpeechRate(it) },
                    onValueChangeFinished = { viewModel.previewTts() },
                    valueRange = 0.75f..1.5f,
                    leftLabel = "Lenta",
                    rightLabel = "Rápida",
                    valueLabel = "${String.format("%.1f", radioSettings.ttsSpeechRate)}×",
                )
                SettingsDivider()
                SettingsSliderRow(
                    label = "Tono de voz",
                    value = radioSettings.ttsPitch,
                    onValueChange = { viewModel.setPitch(it) },
                    onValueChangeFinished = { viewModel.previewTts() },
                    valueRange = 0.75f..1.5f,
                    leftLabel = "Grave",
                    rightLabel = "Agudo",
                    valueLabel = "${String.format("%.1f", radioSettings.ttsPitch)}×",
                )
                SettingsDivider()
                SettingsSliderRow(
                    label = "Volumen de voz",
                    value = radioSettings.ttsVolume,
                    onValueChange = { viewModel.setVolume(it) },
                    onValueChangeFinished = { viewModel.previewTts() },
                    valueRange = 0.0f..1.0f,
                    leftLabel = "Bajo",
                    rightLabel = "Alto",
                    valueLabel = "${(radioSettings.ttsVolume * 100).toInt()}%",
                )
                SettingsDivider()
                SettingsToggleRow(
                    label = "Hablar sobre la música",
                    sub = "Baja el volumen de Spotify mientras el DJ presenta la canción, sin pausarla",
                    checked = radioSettings.audioDuckingEnabled,
                    onToggle = { viewModel.setAudioDuckingEnabled(!radioSettings.audioDuckingEnabled) },
                )
                SettingsDivider()
                Column(Modifier.padding(horizontal = 16.dp, vertical = 15.dp)) {
                    Text(
                        "Personalidad del DJ",
                        color = DjText,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "Define el tono con el que presenta canciones y charla",
                        color = DjTextDim,
                        fontSize = 12.5.sp,
                        modifier = Modifier.padding(top = 3.dp, bottom = 12.dp),
                    )
                    val items = DjPersonality.entries
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items.chunked(3).forEach { rowItems ->
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                rowItems.forEach { personality ->
                                    val selected = radioSettings.djPersonality == personality
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(9.dp))
                                            .then(
                                                if (selected) Modifier.background(Brush.linearGradient(listOf(DjBrand, DjBrand2)))
                                                else Modifier.background(Color(0x0FFFFFFF))
                                            )
                                            .border(1.dp, if (selected) Color.Transparent else DjBorder, RoundedCornerShape(9.dp))
                                            .clickable { viewModel.setDjPersonality(personality) }
                                            .padding(horizontal = 6.dp, vertical = 9.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            personality.label,
                                            color = if (selected) Color(0xFF2A1206) else DjTextDim,
                                            fontSize = 12.5.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Section 2: Modo descubrimiento
            SettingsSectionLabel("Modo descubrimiento")
            DiscoveryModeCard()

            SleepTimerCard(
                sleepTimerEndMs = sleepTimerEndMs,
                onSelectMinutes = { viewModel.setSleepTimer(it) },
            )

            RemindersCard(
                reminders = radioSettings.reminders,
                onAdd = { h, m, msg -> viewModel.addReminder(h, m, msg) },
                onRemove = { idx -> viewModel.removeReminder(idx) },
            )   

            // Section 3: Efectos de radio
            SettingsSectionLabel("Efectos de radio")
            RadioFeaturesToggleCard()
            Spacer(Modifier.height(8.dp))
            Box(Modifier.alpha(if (radioSettings.radioFeaturesEnabled) 1f else 0.45f)) {
                RadioPerformanceCard(detailMode = detailMode, isLlmReady = isLlmReady)
            }

            // Section 4: Locutor del programa
            SettingsSectionLabel("Locutor del programa")
            CloudLlmCard()
            Spacer(Modifier.height(8.dp))
            AiGenerationCard()
            Spacer(Modifier.height(8.dp))
            Box(Modifier.alpha(if (isLlmReady) 1f else 0.5f)) {
                FreeTalkCard(detailMode = detailMode, isLlmReady = isLlmReady)
            }

            // Section 5: Caché (solo modo detallado)
            if (detailMode) {
                SettingsSectionLabel("Caché")
                SettingsCard {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 15.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Caché de locuciones", color = DjText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f))
                        Text("24 elementos / 1.2 MB", color = DjTextDim, fontSize = 13.sp)
                    }
                    SettingsDivider()
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clickable { }
                            .padding(horizontal = 16.dp, vertical = 15.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("Limpiar caché", color = DjDanger, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Texto inferior
            Text(
                if (detailMode) "Modo detallado: muestra ajustes avanzados como intervalos, horarios y textos."
                else "Modo simple: muestra solo las opciones principales. Cambia a “Detallado” para ajustar todo.",
                color = DjTextMute,
                fontSize = 12.sp,
                lineHeight = 19.2.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 18.dp),
            )

            Spacer(Modifier.height(8.dp))

            // ── Acerca de esta app ───────────────────────────────────
            Box(
                Modifier
                    .fillMaxWidth()
                    .clickable { onAbout() }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Acerca de esta app",
                    color = DjTextDim,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

// ── Discovery Mode Card ───────────────────────────────────────────

@Composable
private fun DiscoveryModeCard(viewModel: SettingsViewModel = hiltViewModel()) {
    val radioSettings by viewModel.radioSettings.collectAsState()
    val focusManager = LocalFocusManager.current
    var uriDraft by remember(radioSettings.discoveryPlaylistUri) {
        mutableStateOf(radioSettings.discoveryPlaylistUri ?: "")
    }

    var mainUriDraft by remember(radioSettings.discoveryMainPlaylistUri) {
        mutableStateOf(radioSettings.discoveryMainPlaylistUri ?: "")
    }

    SettingsCard {
        SettingsToggleRow(
            label = "Modo descubrimiento",
            sub = "Intercala canciones de una playlist descargada automáticamente",
            checked = radioSettings.discoveryEnabled,
            onToggle = { viewModel.setDiscoveryEnabled(!radioSettings.discoveryEnabled) },
        )
        if (radioSettings.discoveryEnabled) {
            SettingsSubPanel {
                Text(
                    "Playlist de Spotify (URI o enlace)",
                    color = DjTextMute,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                OutlinedTextField(
                    value = uriDraft,
                    onValueChange = { raw ->
                        val normalized = normalizeSpotifyPlaylistUri(raw)
                        uriDraft = normalized
                        viewModel.setDiscoveryPlaylistUri(normalized.ifBlank { null })
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(color = DjText, fontSize = 13.sp),
                    placeholder = {
                        Text("spotify:playlist:...", color = DjTextMute, fontSize = 13.sp)
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DjBrand,
                        unfocusedBorderColor = DjBorder,
                        cursorColor = DjBrand2,
                    ),
                )
                Text(
                    "En Spotify: Compartir → Copiar enlace y pégalo aquí (se convierte solo).",
                    color = DjTextMute,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(top = 6.dp, bottom = 14.dp),
                )
                Text(
                    "Playlist principal (para regresar)",
                    color = DjTextMute,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                OutlinedTextField(
                    value = mainUriDraft,
                    onValueChange = { raw ->
                        val normalized = normalizeSpotifyPlaylistUri(raw)
                        mainUriDraft = normalized
                        viewModel.setDiscoveryMainPlaylistUri(normalized.ifBlank { null })
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(color = DjText, fontSize = 13.sp),
                    placeholder = {
                        Text("spotify:playlist:... (opcional)", color = DjTextMute, fontSize = 13.sp)
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DjBrand,
                        unfocusedBorderColor = DjBorder,
                        cursorColor = DjBrand2,
                    ),
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    "Frecuencia (cada cuántas canciones)",
                    color = DjTextMute,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 9.dp),
                )
                SongIntervalPills(
                    presets = listOf(2, 3, 5, 10),
                    currentValue = radioSettings.discoveryFrequency,
                    onSelect = { viewModel.setDiscoveryFrequency(it) },
                    suffix = "",
                )
            }
        }
    }
}

private fun normalizeSpotifyPlaylistUri(input: String): String {
    val trimmed = input.trim()
    val match = Regex("open\\.spotify\\.com/(?:intl-[a-z]+/)?playlist/([a-zA-Z0-9]+)").find(trimmed)
    return if (match != null) "spotify:playlist:${match.groupValues[1]}" else trimmed
}

// ── Mode Switch ───────────────────────────────────────────────────

@Composable
private fun SettingsModeSwitch(detailMode: Boolean, onToggle: (Boolean) -> Unit) {
    val brandGrad = Brush.linearGradient(listOf(DjBrand, DjBrand2))
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Vista", color = DjTextMute, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.4.sp)
        Row(
            Modifier
                .clip(RoundedCornerShape(11.dp))
                .background(Color(0x0FFFFFFF))
                .border(1.dp, DjBorder, RoundedCornerShape(11.dp))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            listOf(false to "Simple", true to "Detallado").forEach { (isDetail, label) ->
                val active = detailMode == isDetail
                Box(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .then(
                            if (active) Modifier.background(brandGrad)
                            else Modifier.background(Color.Transparent)
                        )
                        .clickable { onToggle(isDetail) }
                        .padding(horizontal = 11.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        color = if (active) Color(0xFF2A1206) else DjTextDim,
                        fontSize = 12.5.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
                        lineHeight = 13.sp,
                    )
                }
            }
        }
    }
}

// ── Radio Features Master Toggle ─────────────────────────────────

@Composable
private fun RadioFeaturesToggleCard(viewModel: SettingsViewModel = hiltViewModel()) {
    val radioSettings by viewModel.radioSettings.collectAsState()
    val on = radioSettings.radioFeaturesEnabled
    val brandGrad = Brush.linearGradient(listOf(DjBrand, DjBrand2))

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (on) DjBrandSoft else DjSurface)
            .border(1.dp, if (on) DjBrandSoftBorder else DjBorder, RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .then(
                    if (on) Modifier.background(brandGrad)
                    else Modifier.background(Color(0x0FFFFFFF))
                ),
            contentAlignment = Alignment.Center,
        ) {
            SparkleIconSettings(20.dp, if (on) Color.White else DjTextMute)
        }
        Column(Modifier.weight(1f)) {
            Text("Efectos de radio", color = DjText, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(
                "Al desactivarlo se detienen todos los segmentos inferiores excepto la presentación de canciones",
                color = DjTextDim,
                fontSize = 12.5.sp,
                lineHeight = 18.75.sp,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
        SettingsToggle(
            on = on,
            onClick = { viewModel.setRadioFeaturesEnabled(!on) },
        )
    }
}

// ── Radio Performance Card ────────────────────────────────────────

@Composable
private fun RadioPerformanceCard(
    detailMode: Boolean,
    isLlmReady: Boolean,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val radioSettings by viewModel.radioSettings.collectAsState()
    val featuresOn = radioSettings.radioFeaturesEnabled

    SettingsCard {
        // Anuncio de hora
        SettingsToggleRow(
            label = "Anuncio de hora",
            sub = "Dice la hora actual entre canciones",
            checked = radioSettings.timeCallEnabled,
            enabled = featuresOn,
            onToggle = { viewModel.setTimeCall(!radioSettings.timeCallEnabled) },
        )
        if (detailMode && featuresOn && radioSettings.timeCallEnabled) {
            SettingsSubPanel {
                Text("Intervalo", color = DjTextMute, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 9.dp))
                TimeCallIntervalRow(
                    intervalMinutes = radioSettings.timeCallIntervalMinutes,
                    onSelect = { viewModel.setTimeCallInterval(it) },
                )
            }
        }

        SettingsDivider()

        // Saludos según la hora
        SettingsToggleRow(
            label = "Saludos según la hora",
            sub = "Un saludo al cambiar entre mañana, tarde y noche",
            checked = radioSettings.greetingEnabled,
            enabled = featuresOn,
            onToggle = { viewModel.setGreeting(!radioSettings.greetingEnabled) },
        )
        if (detailMode && featuresOn && radioSettings.greetingEnabled) {
            SettingsSubPanel {
                Text("Horarios y frases de saludo", color = DjTextMute, fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 9.dp))
                PeriodHourSettings(
                    radioSettings = radioSettings,
                    onHourChange = viewModel::setPeriodHour,
                    onGreetingChange = viewModel::setPeriodGreeting,
                )
            }
        }

        SettingsDivider()

        // ID de estación
        SettingsToggleRow(
            label = "ID de estación",
            sub = "Anuncia periódicamente el nombre de tu radio",
            checked = radioSettings.stationIdEnabled,
            enabled = featuresOn,
            onToggle = { viewModel.setStationId(!radioSettings.stationIdEnabled) },
        )
        if (detailMode && featuresOn && radioSettings.stationIdEnabled) {
            SettingsSubPanel {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(bottom = 14.dp),
                ) {
                    Text("Cada", color = DjTextMute, fontSize = 12.5.sp, modifier = Modifier.width(38.dp))
                    SongIntervalPills(
                        presets = listOf(3, 5, 10),
                        currentValue = radioSettings.stationIdIntervalSongs,
                        onSelect = { viewModel.setStationIdInterval(it) },
                        suffix = " canc.",
                    )
                }
                Text("Nombre de estación y frases", color = DjTextMute, fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 9.dp))
                StationIdTextsEditor(
                    texts = radioSettings.stationIdTexts,
                    onChange = { viewModel.setStationIdTexts(it) },
                )
            }
        }

        SettingsDivider()

        // Bloque especial
        SettingsToggleRow(
            label = "Bloque especial",
            sub = "Anuncia periódicamente el nombre de la playlist",
            checked = radioSettings.featureHourEnabled,
            enabled = featuresOn,
            onToggle = { viewModel.setFeatureHour(!radioSettings.featureHourEnabled) },
        )
        if (detailMode && featuresOn && radioSettings.featureHourEnabled) {
            SettingsSubPanel {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Cada", color = DjTextMute, fontSize = 12.5.sp, modifier = Modifier.width(38.dp))
                    SongIntervalPills(
                        presets = listOf(5, 10, 15),
                        currentValue = radioSettings.featureHourIntervalSongs,
                        onSelect = { viewModel.setFeatureHourInterval(it) },
                        suffix = " canc.",
                    )
                }
            }
        }

        SettingsDivider()

        SettingsToggleRow(
            label = "Efemérides musicales",
            sub = "Comenta hitos como 5 o 10 años desde el lanzamiento",
            checked = radioSettings.anniversaryTalkEnabled,
            enabled = featuresOn,
            onToggle = { viewModel.setAnniversaryTalk(!radioSettings.anniversaryTalkEnabled) },
        )

        SettingsDivider()

        // Noticias
        SettingsToggleRow(
            label = "Noticias",
            sub = "Lee titulares filtrados en español entre canciones",
            checked = radioSettings.newsEnabled,
            enabled = featuresOn,
            onToggle = { viewModel.setNewsEnabled(!radioSettings.newsEnabled) },
        )
        if (featuresOn && radioSettings.newsEnabled) {
            val focusManager = LocalFocusManager.current
            SettingsSubPanel {
                Text(
                    "Categorías de interés",
                    color = DjTextMute,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 9.dp),
                )
                val categoryEntries = NhkNewsRepository.CATEGORY_LABELS.entries.toList()
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    categoryEntries.chunked(2).forEach { rowItems ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            rowItems.forEach { (key, label) ->
                                val selected = key in radioSettings.newsCategories
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(9.dp))
                                        .then(
                                            if (selected) Modifier.background(Brush.linearGradient(listOf(DjBrand, DjBrand2)))
                                            else Modifier.background(Color(0x0FFFFFFF))
                                        )
                                        .border(1.dp, if (selected) Color.Transparent else DjBorder, RoundedCornerShape(9.dp))
                                        .clickable { viewModel.toggleNewsCategory(key) }
                                        .padding(horizontal = 8.dp, vertical = 9.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        label,
                                        color = if (selected) Color(0xFF2A1206) else DjTextDim,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                            if (rowItems.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text(
                    "Solo si contiene (opcional, separa con comas)",
                    color = DjTextMute,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                OutlinedTextField(
                    value = radioSettings.newsIncludeKeywords,
                    onValueChange = { viewModel.setNewsIncludeKeywords(it) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(color = DjText, fontSize = 13.sp),
                    placeholder = {
                        Text("Ej. ia, ciencia, música, cine (vacío = todas)", color = DjTextMute, fontSize = 12.5.sp)
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DjBrand,
                        unfocusedBorderColor = DjBorder,
                        cursorColor = DjBrand2,
                    ),
                )

                Spacer(Modifier.height(12.dp))
                Text(
                    "Bloquear palabras (separa con comas)",
                    color = DjTextMute,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                OutlinedTextField(
                    value = radioSettings.newsExcludeKeywords,
                    onValueChange = { viewModel.setNewsExcludeKeywords(it) },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 3,
                    textStyle = androidx.compose.ui.text.TextStyle(color = DjText, fontSize = 13.sp),
                    placeholder = {
                        Text("Ej. política, violencia, farándula", color = DjTextMute, fontSize = 12.5.sp)
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DjBrand,
                        unfocusedBorderColor = DjBorder,
                        cursorColor = DjBrand2,
                    ),
                )

                if (detailMode) {
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "Horarios de lectura",
                        color = DjTextMute,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 9.dp),
                    )
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0x08FFFFFF))
                            .border(1.dp, DjBorder, RoundedCornerShape(10.dp)),
                    ) {
                        listOf(
                            Triple("Mañana (6:00–11:00)", radioSettings.newsMorningEnabled) { viewModel.setNewsMorningEnabled(!radioSettings.newsMorningEnabled) },
                            Triple("Mediodía (12:00–15:00)", radioSettings.newsNoonEnabled) { viewModel.setNewsNoonEnabled(!radioSettings.newsNoonEnabled) },
                            Triple("Tarde (17:00–20:00)", radioSettings.newsEveningEnabled) { viewModel.setNewsEveningEnabled(!radioSettings.newsEveningEnabled) },
                            Triple("Noche (21:00–24:00)", radioSettings.newsNightEnabled) { viewModel.setNewsNightEnabled(!radioSettings.newsNightEnabled) },
                        ).forEachIndexed { i, (label, checked, toggle) ->
                            if (i > 0) Box(Modifier.fillMaxWidth().padding(start = 14.dp).height(1.dp).background(DjBorder))
                            SettingsToggleRow(label = label, checked = checked, enabled = featuresOn, onToggle = toggle)
                        }
                    }
                }
            }
        }

        SettingsDivider()

        // Pronóstico del clima
        SettingsToggleRow(
            label = "Pronóstico del clima",
            sub = "Informa el clima de hoy (6–12 h) y el de mañana (18–24 h)",
            checked = radioSettings.weatherForecastEnabled,
            enabled = featuresOn,
            onToggle = { viewModel.setWeatherForecastEnabled(!radioSettings.weatherForecastEnabled) },
        )

        SettingsDivider()

        // Ubicación del clima
        WeatherLocationRow(
            locationKey = radioSettings.weatherLocationKey,
            enabled = featuresOn && radioSettings.weatherForecastEnabled,
            onSelect = { viewModel.setWeatherLocation(it) },
        )
    }
}

// ── Free Talk Card ────────────────────────────────────────────────

@Composable
private fun FreeTalkCard(
    detailMode: Boolean,
    isLlmReady: Boolean,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val radioSettings by viewModel.radioSettings.collectAsState()
    val featuresOn = radioSettings.radioFeaturesEnabled
    val freeTalkEnabled = featuresOn && isLlmReady

    SettingsCard {
        SettingsToggleRow(
            label = "Charla libre",
            sub = when {
                !isLlmReady -> "Activa el “Locutor completo” para usar esta función"
                else        -> "El DJ intercala charlas de 3 a 5 min sobre temas variados"
            },
            checked = radioSettings.freeTalkEnabled,
            enabled = freeTalkEnabled,
            onToggle = { viewModel.setFreeTalkEnabled(!radioSettings.freeTalkEnabled) },
        )
        if (detailMode && freeTalkEnabled && radioSettings.freeTalkEnabled) {
            SettingsSubPanel {
                Text("Frecuencia", color = DjTextMute, fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 9.dp))
                FreeTalkFrequencyRow(
                    intervalMinutes = radioSettings.freeTalkIntervalMinutes,
                    onSelect = { viewModel.setFreeTalkIntervalMinutes(it) },
                )
            }
        }
    }
}

// ── AI Generation Card ────────────────────────────────────────────

// ── Cloud LLM Card (Gemini API) ───────────────────────────────────

@Composable
private fun CloudLlmCard(viewModel: SettingsViewModel = hiltViewModel()) {
    val radioSettings by viewModel.radioSettings.collectAsState()
    val hasApiKey by viewModel.hasCloudApiKey.collectAsState()
    val testResult by viewModel.cloudTestResult.collectAsState()
    val isTesting by viewModel.isTestingCloud.collectAsState()
    val cloudLastError by viewModel.cloudLastError.collectAsState()
    val focusManager = LocalFocusManager.current
    var apiKeyDraft by remember { mutableStateOf("") }
    val maskedKey = remember(hasApiKey) { viewModel.getMaskedCloudApiKey() }

    SettingsCard {
        SettingsToggleRow(
            label = "Gemini API (en la nube)",
            sub = when {
                radioSettings.cloudLlmEnabled && hasApiKey ->
                    "Activa con Wi-Fi o datos · Modelo: ${radioSettings.cloudLlmModel}"
                hasApiKey ->
                    "Clave guardada (desactivada)"
                else ->
                    "Usa Google AI Studio cuando tengas internet para presentaciones y charla libre"
            },
            checked = radioSettings.cloudLlmEnabled,
            onToggle = { viewModel.setCloudLlmEnabled(!radioSettings.cloudLlmEnabled) },
        )

        SettingsDivider()

        Column(Modifier.padding(16.dp)) {
            if (hasApiKey) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = SpotifyGreen,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        "Clave guardada: $maskedKey",
                        color = SpotifyGreen,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "Borrar",
                        color = DjDanger,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clickable { viewModel.clearCloudApiKey() }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }
            }

            OutlinedTextField(
                value = apiKeyDraft,
                onValueChange = { apiKeyDraft = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                textStyle = androidx.compose.ui.text.TextStyle(color = DjText, fontSize = 13.sp),
                placeholder = {
                    Text(
                        if (hasApiKey) "Pegar nueva API key para reemplazar" else "Pega tu API key de Google AI Studio (AIza...)",
                        color = DjTextMute,
                        fontSize = 12.5.sp,
                    )
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = DjBrand,
                    unfocusedBorderColor = DjBorder,
                    cursorColor = DjBrand2,
                ),
            )

            Spacer(Modifier.height(10.dp))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Brush.horizontalGradient(listOf(DjBrand, DjBrand2)))
                        .clickable {
                            if (apiKeyDraft.isNotBlank()) {
                                viewModel.saveCloudApiKey(apiKeyDraft)
                                apiKeyDraft = ""
                                focusManager.clearFocus()
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Guardar clave",
                        color = Color(0xFF1A0A05),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }

                Box(
                    Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0x0FFFFFFF))
                        .border(1.dp, DjBorder, RoundedCornerShape(10.dp))
                        .clickable {
                            if (hasApiKey && !isTesting) viewModel.testCloudConnection()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (isTesting) "Probando…" else "Probar conexión",
                        color = if (hasApiKey) DjText else DjTextMute,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(
                "Modelo de Gemini",
                color = DjTextMute,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                GeminiCloudClient.MODEL_OPTIONS.forEach { (modelId, label) ->
                    val selected = radioSettings.cloudLlmModel == modelId
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .then(
                                if (selected) Modifier.background(Brush.linearGradient(listOf(DjBrand, DjBrand2)))
                                else Modifier.background(Color(0x0FFFFFFF))
                            )
                            .border(1.dp, if (selected) Color.Transparent else DjBorder, RoundedCornerShape(9.dp))
                            .clickable { viewModel.setCloudLlmModel(modelId) }
                            .padding(horizontal = 6.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            color = if (selected) Color(0xFF2A1206) else DjTextDim,
                            fontSize = 11.5.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            testResult?.let { (ok, msg) ->
                Text(
                    msg,
                    color = if (ok) SpotifyGreen else DjBrand2,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 10.dp),
                )
            } ?: cloudLastError?.let { err ->
                if (radioSettings.cloudLlmEnabled) {
                    Text(
                        "Último aviso nube: $err",
                        color = DjBrand2,
                        fontSize = 11.5.sp,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AiGenerationCard(viewModel: SettingsViewModel = hiltViewModel()) {
    val modelState by viewModel.modelState.collectAsState()
    val modelError by viewModel.modelError.collectAsState()
    val isReady = modelState is ModelState.Ready
    val isDownloading = modelState is ModelState.Downloading || modelState is ModelState.Loading
    val brandGrad = Brush.linearGradient(listOf(DjBrand, DjBrand2))
    val modelPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importLocalModel(uri)
    }

    SettingsCard {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(13.dp),
        ) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(brandGrad),
                contentAlignment = Alignment.Center,
            ) { SparkleIconSettings(20.dp, Color.White) }
            Column(Modifier.weight(1f)) {
                Text("Locutor completo (IA offline)", color = DjText, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text("Gemma 4 E2B · 2.5 GB", color = DjTextDim, fontSize = 12.5.sp,
                    modifier = Modifier.padding(top = 2.dp))
            }
            SettingsToggle(on = isReady, disabled = isDownloading, onClick = {})
        }
        SettingsDivider()

        when (val s = modelState) {
            is ModelState.Idle, is ModelState.Failed -> {
                Column(Modifier.padding(16.dp)) {
                    if (s is ModelState.Failed) {
                        Text(
                            "No se encontró el archivo del modelo o falló la carga",
                            color = DjBrand2, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(bottom = if (modelError != null) 6.dp else 12.dp),
                        )
                        modelError?.let { err ->
                            Text(
                                err,
                                color = DjTextDim,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                                modifier = Modifier.padding(bottom = 12.dp),
                            )
                        }
                    }
                    BrandGradButton(
                        label = "Importar gemma4e2b.litertlm",
                        onClick = { modelPickerLauncher.launch(arrayOf("*/*")) },
                    )
                    Spacer(Modifier.height(10.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0x0FFFFFFF))
                            .border(1.dp, DjBorder, RoundedCornerShape(10.dp))
                            .clickable {
                                if (s is ModelState.Failed) viewModel.retryDownload()
                                else viewModel.downloadModel()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (s is ModelState.Failed) "Reintentar carga existente" else "Cargar si ya está instalado",
                            color = DjTextDim,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Text(
                        "Selecciona el archivo .litertlm guardado en tu teléfono para activar charla libre y presentaciones sin internet.",
                        color = DjTextMute,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    )
                }
            }
            is ModelState.Downloading -> {
                val progress = s.progress
                val copiedGb = String.format("%.1f", progress * 2.5f)
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Importando modelo…", color = DjTextDim, fontSize = 13.sp)
                        Text("$copiedGb GB / 2.5 GB", color = DjTextMute, fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(10.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0x14FFFFFF))
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(progress.coerceIn(0f, 1f))
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Brush.horizontalGradient(listOf(DjBrand, DjBrand2)))
                        )
                    }
                }
            }
            is ModelState.Loading -> {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 15.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Inicializando motor LiteRT-LM…", color = DjTextDim, fontSize = 13.sp, modifier = Modifier.weight(1f))
                }
            }
            is ModelState.Ready -> {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = SpotifyGreen,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        "Listo (offline activo)", color = SpotifyGreen, fontSize = 13.sp,
                        fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

// ── Sub-components for detail expansions ─────────────────────────

@Composable
private fun FreeTalkFrequencyRow(intervalMinutes: Int, onSelect: (Int) -> Unit) {
    val presets = listOf(
        "Baja"   to 60,
        "Normal" to 30,
        "Alta"   to 15,
        "Máxima" to FREE_TALK_INTERVAL_MIN,
    )
    Column {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            presets.forEach { (label, minutes) ->
                val selected = intervalMinutes == minutes
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .then(
                            if (selected) Modifier.background(Brush.linearGradient(listOf(DjBrand, DjBrand2)))
                            else Modifier.background(Color(0x0FFFFFFF))
                        )
                        .border(1.dp, if (selected) Color.Transparent else DjBorder, RoundedCornerShape(9.dp))
                        .clickable { onSelect(minutes) }
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        label,
                        color = if (selected) Color(0xFF2A1206) else DjTextDim,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        "${minutes} min",
                        color = if (selected) Color(0xB32A1206) else DjTextMute,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("Intervalo", color = DjTextDim, fontSize = 13.sp)
            Spacer(Modifier.weight(1f))
            Text(
                "$intervalMinutes",
                color = DjBrand2,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = 22.sp,
            )
            Text("min", color = DjBrand2, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }

        Spacer(Modifier.height(10.dp))

        Slider(
            value = (FREE_TALK_INTERVAL_MAX - intervalMinutes).toFloat(),
            onValueChange = { onSelect(FREE_TALK_INTERVAL_MAX - it.toInt()) },
            valueRange = 0f..(FREE_TALK_INTERVAL_MAX - FREE_TALK_INTERVAL_MIN).toFloat(),
            steps = FREE_TALK_INTERVAL_MAX - FREE_TALK_INTERVAL_MIN - 1,
            modifier = Modifier.fillMaxWidth(),
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = DjBrand,
                inactiveTrackColor = DjBorder,
            ),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${FREE_TALK_INTERVAL_MAX} min (menos)", color = DjTextMute, fontSize = 11.5.sp)
            Text("${FREE_TALK_INTERVAL_MIN} min (más)", color = DjTextMute, fontSize = 11.5.sp)
        }
    }
}

@Composable
private fun WeatherLocationRow(locationKey: String, enabled: Boolean, onSelect: (String) -> Unit) {
    val current = prefectureByKey(locationKey)
    var expanded by remember { mutableStateOf(false) }

    Box(
        Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.55f)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .then(if (enabled) Modifier.clickable { expanded = true } else Modifier)
                .padding(horizontal = 16.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text("Ubicación del clima", color = DjText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text("Usada para el pronóstico y comentarios del DJ", color = DjTextDim, fontSize = 12.5.sp,
                    modifier = Modifier.padding(top = 3.dp))
            }
            Row(
                Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(Color(0x0FFFFFFF))
                    .border(1.dp, DjBorder, RoundedCornerShape(9.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(current.name, color = DjBrand2, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Canvas(Modifier.size(15.dp)) {
                    val s = size.minDimension / 24f
                    val path = Path().apply {
                        moveTo(6 * s, 9 * s)
                        lineTo(12 * s, 15 * s)
                        lineTo(18 * s, 9 * s)
                    }
                    drawPath(path, color = DjTextMute, style = Stroke(width = 2.2f * s, cap = StrokeCap.Round))
                }
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier
                .background(DjSurface)
                .border(1.dp, DjBorder, RoundedCornerShape(12.dp))
                .width(160.dp)
                .heightIn(max = 320.dp),
        ) {
            Column(
                modifier = Modifier
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                PREFECTURE_LOCATIONS.forEach { loc ->
                    val selected = loc.key == locationKey
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(loc.key); expanded = false }
                            .background(if (selected) DjBrand.copy(alpha = 0.15f) else Color.Transparent)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Text(
                            loc.name,
                            color = if (selected) DjBrand2 else DjText,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TimeCallIntervalRow(intervalMinutes: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        listOf(15, 30, 60).forEach { minutes ->
            val selected = intervalMinutes == minutes
            Box(
                Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .then(
                        if (selected) Modifier.background(Brush.linearGradient(listOf(DjBrand, DjBrand2)))
                        else Modifier.background(Color(0x0FFFFFFF))
                    )
                    .border(1.dp, if (selected) Color.Transparent else DjBorder, RoundedCornerShape(9.dp))
                    .clickable { onSelect(minutes) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "$minutes min",
                    color = if (selected) Color(0xFF2A1206) else DjTextDim,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun SongIntervalPills(presets: List<Int>, currentValue: Int, onSelect: (Int) -> Unit, suffix: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        presets.forEach { preset ->
            val selected = currentValue == preset
            Box(
                Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .then(
                        if (selected) Modifier.background(Brush.linearGradient(listOf(DjBrand, DjBrand2)))
                        else Modifier.background(Color(0x0FFFFFFF))
                    )
                    .border(1.dp, if (selected) Color.Transparent else DjBorder, RoundedCornerShape(9.dp))
                    .clickable { onSelect(preset) }
                    .padding(horizontal = 13.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "$preset$suffix",
                    color = if (selected) Color(0xFF2A1206) else DjTextDim,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun StationIdTextsEditor(texts: List<String>, onChange: (List<String>) -> Unit) {
    val focusManager = LocalFocusManager.current
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        texts.forEachIndexed { index, text ->
            var draft by remember(text) { mutableStateOf(text) }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { new ->
                        if (new.length <= STATION_ID_MAX_LENGTH) {
                            draft = new
                            onChange(texts.toMutableList().also { it[index] = new })
                        }
                    },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(color = DjText, fontSize = 14.sp),
                    placeholder = {
                        Text("Frase de la estación", color = DjTextMute, fontSize = 13.sp)
                    },
                    suffix = {
                        Text(
                            "${draft.length}/$STATION_ID_MAX_LENGTH",
                            color = if (draft.length >= STATION_ID_MAX_LENGTH) DjBrand2 else DjTextMute,
                            fontSize = 11.sp,
                        )
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DjBrand,
                        unfocusedBorderColor = DjBorder,
                        cursorColor = DjBrand2,
                    ),
                )
                if (texts.size > 1) {
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0x0FFFFFFF))
                            .border(1.dp, DjBorder, RoundedCornerShape(6.dp))
                            .clickable { onChange(texts.toMutableList().also { it.removeAt(index) }) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("×", color = DjDanger, fontSize = 14.sp)
                    }
                }
            }
        }
        if (texts.size < STATION_ID_MAX_ITEMS) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(9.dp))
                    .background(Color(0x0AFFFFFF))
                    .border(1.dp, DjBorder, RoundedCornerShape(9.dp))
                    .clickable { onChange(texts + "") }
                    .padding(vertical = 9.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Canvas(Modifier.size(15.dp)) {
                    val s = size.minDimension / 24f
                    drawLine(Color(0xFF9B9BA7), Offset(12 * s, 5 * s), Offset(12 * s, 19 * s), strokeWidth = 2.2f * s, cap = StrokeCap.Round)
                    drawLine(Color(0xFF9B9BA7), Offset(5 * s, 12 * s), Offset(19 * s, 12 * s), strokeWidth = 2.2f * s, cap = StrokeCap.Round)
                }
                Spacer(Modifier.width(6.dp))
                Text("Agregar frase", color = DjTextDim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun PeriodHourSettings(
    radioSettings: RadioSettings,
    onHourChange: (TimePeriod, Int) -> Unit,
    onGreetingChange: (TimePeriod, String) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    data class PeriodRow(val period: TimePeriod, val label: String, val hour: Int, val greeting: String)
    val periods = listOf(
        PeriodRow(TimePeriod.MORNING, "Mañana",   radioSettings.morningHour, radioSettings.morningGreeting),
        PeriodRow(TimePeriod.NOON,    "Mediodía", radioSettings.noonHour,    radioSettings.noonGreeting),
        PeriodRow(TimePeriod.EVENING, "Tarde",    radioSettings.eveningHour, radioSettings.eveningGreeting),
        PeriodRow(TimePeriod.NIGHT,   "Noche",    radioSettings.nightHour,   radioSettings.nightGreeting),
    )
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        periods.forEach { row ->
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    Text(row.label, color = DjBrand2, fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.width(68.dp))
                    // Botón −
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(Color(0x12FFFFFF))
                            .border(1.dp, DjBorder, RoundedCornerShape(7.dp))
                            .clickable { if (row.hour > 0) onHourChange(row.period, row.hour - 1) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Canvas(Modifier.size(14.dp)) {
                            val s = size.minDimension / 24f
                            drawLine(Color(0xFFC4C4CE), Offset(5 * s, 12 * s), Offset(19 * s, 12 * s), 2.2f * s, cap = StrokeCap.Round)
                        }
                    }
                    Text(
                        String.format("%02d:00", row.hour),
                        color = DjText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.width(52.dp),
                        textAlign = TextAlign.Center,
                    )
                    // Botón ＋
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(Color(0x12FFFFFF))
                            .border(1.dp, DjBorder, RoundedCornerShape(7.dp))
                            .clickable { if (row.hour < 23) onHourChange(row.period, row.hour + 1) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Canvas(Modifier.size(14.dp)) {
                            val s = size.minDimension / 24f
                            drawLine(Color(0xFFC4C4CE), Offset(12 * s, 5 * s), Offset(12 * s, 19 * s), 2.2f * s, cap = StrokeCap.Round)
                            drawLine(Color(0xFFC4C4CE), Offset(5 * s, 12 * s), Offset(19 * s, 12 * s), 2.2f * s, cap = StrokeCap.Round)
                        }
                    }
                }

                var draft by remember(row.greeting) { mutableStateOf(row.greeting) }
                OutlinedTextField(
                    value = draft,
                    onValueChange = { new ->
                        if (new.length <= GREETING_MAX_LENGTH) {
                            draft = new
                            onGreetingChange(row.period, new)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(color = DjText, fontSize = 14.sp),
                    placeholder = {
                        Text("Saludo (máx. ${GREETING_MAX_LENGTH} caracteres)", color = DjTextMute, fontSize = 13.sp)
                    },
                    suffix = {
                        Text(
                            "${draft.length}/${GREETING_MAX_LENGTH}",
                            color = if (draft.length >= GREETING_MAX_LENGTH) DjBrand2 else DjTextMute,
                            fontSize = 11.sp,
                        )
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DjBrand,
                        unfocusedBorderColor = DjBorder,
                        cursorColor = DjBrand2,
                    ),
                )
            }
        }
    }
}

// ── Shared Settings UI components ─────────────────────────────────

@Composable
private fun SettingsSectionLabel(text: String) {
    val brandGrad = Brush.linearGradient(listOf(DjBrand, DjBrand2))
    Row(
        Modifier.padding(start = 4.dp, top = 26.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(13.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(brandGrad)
        )
        Text(
            text,
            color = DjLabel,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp,
        )
    }
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(DjSurface)
            .border(1.dp, DjBorder, RoundedCornerShape(16.dp)),
    ) {
        content()
    }
}

@Composable
private fun SettingsDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp)
            .height(1.dp)
            .background(DjBorder),
    )
}

@Composable
private fun SettingsSubPanel(content: @Composable () -> Unit) {
    Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(DjSubPanel)
                .border(1.dp, DjBorderSoft, RoundedCornerShape(12.dp))
                .padding(start = 16.dp, end = 14.dp, top = 13.dp, bottom = 14.dp),
        ) {
            content()
        }
        Box(
            Modifier
                .matchParentSize()
                .padding(top = 12.dp, bottom = 12.dp),
        ) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .width(3.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(2.dp))
                    .background(DjAccentLine),
            )
        }
    }
}

@Composable
private fun SettingsSliderRow(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    leftLabel: String,
    rightLabel: String,
    valueLabel: String,
) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 15.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, color = DjText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f))
            Text(valueLabel, color = DjBrand2, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(12.dp))
        Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            modifier = Modifier.fillMaxWidth(),
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = DjBrand,
                inactiveTrackColor = Color(0x24FFFFFF),
            ),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(leftLabel, color = DjTextMute, fontSize = 12.sp)
            Text(rightLabel, color = DjTextMute, fontSize = 12.sp)
        }
    }
}

@Composable
private fun SettingsToggleRow(
    label: String,
    sub: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    onToggle: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.55f)
            .padding(horizontal = 16.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                label, color = DjText,
                fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
            )
            if (sub != null) {
                Text(sub, color = DjTextDim, fontSize = 12.5.sp, lineHeight = 18.75.sp,
                    modifier = Modifier.padding(top = 4.dp))
            }
        }
        SettingsToggle(on = checked, disabled = !enabled, onClick = onToggle)
    }
}

@Composable
private fun SettingsToggle(on: Boolean, disabled: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .size(width = 46.dp, height = 26.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (on) DjBrand else Color(0x2EFFFFFF))
            .then(if (!disabled) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        Box(
            Modifier
                .padding(3.dp)
                .size(20.dp)
                .align(if (on) Alignment.CenterEnd else Alignment.CenterStart)
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}

@Composable
private fun BrandGradButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.horizontalGradient(listOf(DjBrand, DjBrand2)))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Color(0xFF1A0A05), fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SparkleIconSettings(size: androidx.compose.ui.unit.Dp, tint: Color) {
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension / 24f
        val miniPath = Path().apply {
            moveTo(19 * s, 14 * s); lineTo(19.8f * s, 16.2f * s); lineTo(22 * s, 17 * s)
            lineTo(19.8f * s, 17.8f * s); lineTo(19 * s, 20 * s); lineTo(18.2f * s, 17.8f * s)
            lineTo(16 * s, 17 * s); lineTo(18.2f * s, 16.2f * s); close()
        }
        drawPath(miniPath, tint)
        val starPath = Path().apply {
            moveTo(12 * s, 2 * s); lineTo(13.8f * s, 7.2f * s); lineTo(19 * s, 9 * s)
            lineTo(13.8f * s, 10.8f * s); lineTo(12 * s, 16 * s); lineTo(10.2f * s, 10.8f * s)
            lineTo(5 * s, 9 * s); lineTo(10.2f * s, 7.2f * s); close()
        }
        drawPath(starPath, tint)
    }
}

@Composable
private fun SleepTimerCard(
    sleepTimerEndMs: Long?,
    onSelectMinutes: (Int?) -> Unit,
) {
    val options: List<Pair<String, Int?>> = listOf(
        "Off" to null,
        "15 min" to 15,
        "30 min" to 30,
        "45 min" to 45,
        "60 min" to 60,
    )
    val remainingMin = sleepTimerEndMs?.let { end ->
        ((end - System.currentTimeMillis()).coerceAtLeast(0L) / 60_000L + 1L).toInt()
    }

    Text(
        "TEMPORIZADOR DE APAGADO",
        color = DjTextMute,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
        modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 8.dp),
    )
    SettingsCard {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 15.dp)) {
            Text(
                if (remainingMin != null) "Se apagará en aprox. $remainingMin min"
                else "Detiene la música con una despedida del DJ",
                color = if (remainingMin != null) DjBrand else DjTextDim,
                fontSize = 12.5.sp,
                modifier = Modifier.padding(bottom = 12.dp),
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                options.forEach { (label, mins) ->
                    val isSelected = (mins == null && sleepTimerEndMs == null)
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .then(
                                if (isSelected) Modifier.background(Brush.linearGradient(listOf(DjBrand, DjBrand2)))
                                else Modifier.background(Color(0x0FFFFFFF))
                            )
                            .border(1.dp, if (isSelected) Color.Transparent else DjBorder, RoundedCornerShape(9.dp))
                            .clickable { onSelectMinutes(mins) }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            color = if (isSelected) Color(0xFF2A1206) else DjTextDim,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}
    @Composable
private fun RemindersCard(
    reminders: List<StationReminder>,
    onAdd: (Int, Int, String) -> Unit,
    onRemove: (Int) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    var hourText by remember { mutableStateOf("18") }
    var minuteText by remember { mutableStateOf("00") }
    var messageText by remember { mutableStateOf("") }

    Text(
        "AVISOS Y RECORDATORIOS",
        color = DjTextMute,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
        modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 8.dp),
    )
    SettingsCard {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 15.dp)) {
            Text(
                "El DJ mencionará tus avisos entre canciones al llegar la hora (máx. 5)",
                color = DjTextDim,
                fontSize = 12.5.sp,
                modifier = Modifier.padding(bottom = 12.dp),
            )

            reminders.forEachIndexed { index, r ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val timeStr = "%02d:%02d".format(r.hour, r.minute)
                    Text(
                        timeStr,
                        color = DjBrand,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(end = 10.dp),
                    )
                    Text(
                        r.message,
                        color = DjText,
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "Quitar",
                        color = DjTextMute,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .clickable { onRemove(index) }
                            .padding(start = 8.dp, top = 4.dp, bottom = 4.dp),
                    )
                }
                SettingsDivider()
            }

            if (reminders.size < 5) {
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = hourText,
                        onValueChange = { if (it.length <= 2 && it.all(Char::isDigit)) hourText = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("Hora", fontSize = 11.sp) },
                        textStyle = androidx.compose.ui.text.TextStyle(color = DjText, fontSize = 13.sp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = DjBrand,
                            unfocusedBorderColor = DjBorder,
                            cursorColor = DjBrand2,
                        ),
                    )
                    OutlinedTextField(
                        value = minuteText,
                        onValueChange = { if (it.length <= 2 && it.all(Char::isDigit)) minuteText = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("Min", fontSize = 11.sp) },
                        textStyle = androidx.compose.ui.text.TextStyle(color = DjText, fontSize = 13.sp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = DjBrand,
                            unfocusedBorderColor = DjBorder,
                            cursorColor = DjBrand2,
                        ),
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = messageText,
                    onValueChange = { if (it.length <= 80) messageText = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("Ej. Tomar agua o salir a clase", color = DjTextMute, fontSize = 13.sp) },
                    textStyle = androidx.compose.ui.text.TextStyle(color = DjText, fontSize = 13.sp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DjBrand,
                        unfocusedBorderColor = DjBorder,
                        cursorColor = DjBrand2,
                    ),
                )
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(9.dp))
                        .background(Brush.linearGradient(listOf(DjBrand, DjBrand2)))
                        .clickable {
                            val h = hourText.toIntOrNull()?.coerceIn(0, 23) ?: 12
                            val m = minuteText.toIntOrNull()?.coerceIn(0, 59) ?: 0
                            if (messageText.isNotBlank()) {
                                onAdd(h, m, messageText)
                                messageText = ""
                                focusManager.clearFocus()
                            }
                        }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Agregar recordatorio",
                        color = Color(0xFF2A1206),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
   }
}
    // ── Kokoro Neural Voice Card (Offline CPU) ───────────────────────

@Composable
private fun KokoroVoiceCard(viewModel: SettingsViewModel = hiltViewModel()) {
    val radioSettings by viewModel.radioSettings.collectAsState()
    val kokoroState by viewModel.kokoroState.collectAsState()
    val archivePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importKokoroArchive(uri)
    }

    SettingsCard {
        SettingsToggleRow(
            label = "Voz neuronal Kokoro (offline)",
            sub = when (val s = kokoroState) {
                is KokoroState.Ready ->
                    if (radioSettings.kokoroTtsEnabled) "Activa en CPU · Sin cuotas ni internet"
                    else "Instalada (desactivada, usando voz del sistema)"
                is KokoroState.Downloading -> s.status
                is KokoroState.Loading -> "Cargando motor Kokoro en CPU…"
                is KokoroState.Failed -> "Error al cargar Kokoro"
                is KokoroState.NotInstalled -> "Voz cálida de cabina (~334 MB, descarga única por Wi-Fi)"
            },
            checked = radioSettings.kokoroTtsEnabled && kokoroState is KokoroState.Ready,
            onToggle = {
                if (kokoroState is KokoroState.Ready) {
                    viewModel.setKokoroEnabled(!radioSettings.kokoroTtsEnabled)
                }
            },
        )

        SettingsDivider()

        Column(Modifier.padding(16.dp)) {
            when (val s = kokoroState) {
                is KokoroState.Downloading -> {
                    Text(
                        s.status,
                        color = DjText,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    LinearProgressIndicator(
                        progress = { s.progress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = DjBrand,
                        trackColor = Color(0x1AFFFFFF),
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Cancelar",
                        color = DjDanger,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clickable { viewModel.cancelKokoroInstall() }
                            .padding(vertical = 4.dp),
                    )
                }

                is KokoroState.Loading -> {
                    Text(
                        "Inicializando voz Kokoro en CPU…",
                        color = DjTextDim,
                        fontSize = 12.5.sp,
                    )
                }

                is KokoroState.Ready -> {
                    Text(
                        "Voz en español",
                        color = DjTextMute,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        KokoroTtsEngine.SPANISH_VOICES.forEach { (sid, label) ->
                            val selected = radioSettings.kokoroSpeakerId == sid
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(9.dp))
                                    .then(
                                        if (selected) Modifier.background(Brush.linearGradient(listOf(DjBrand, DjBrand2)))
                                        else Modifier.background(Color(0x0FFFFFFF))
                                    )
                                    .border(1.dp, if (selected) Color.Transparent else DjBorder, RoundedCornerShape(9.dp))
                                    .clickable { viewModel.setKokoroSpeakerId(sid) }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    label,
                                    color = if (selected) Color(0xFF2A1206) else DjTextDim,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    SettingsToggleRow(
                        label = "Calidez de cabina FM",
                        sub = "Realce sutil en graves para dar cuerpo de micrófono",
                        checked = radioSettings.kokoroWarmthEnabled,
                        onToggle = { viewModel.setKokoroWarmthEnabled(!radioSettings.kokoroWarmthEnabled) },
                    )

                    Spacer(Modifier.height(12.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            Modifier
                                .weight(1f)
                                .height(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Brush.horizontalGradient(listOf(DjBrand, DjBrand2)))
                                .clickable { viewModel.previewKokoroVoice() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "Probar voz",
                                color = Color(0xFF1A0A05),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Box(
                            Modifier
                                .height(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0x0FFFFFFF))
                                .border(1.dp, DjBorder, RoundedCornerShape(10.dp))
                                .clickable { viewModel.deleteKokoroModel() }
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "Eliminar",
                                color = DjDanger,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                is KokoroState.NotInstalled, is KokoroState.Failed -> {
                    if (s is KokoroState.Failed) {
                        Text(
                            s.reason,
                            color = DjBrand2,
                            fontSize = 11.5.sp,
                            modifier = Modifier.padding(bottom = 10.dp),
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            Modifier
                                .weight(1f)
                                .height(42.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Brush.horizontalGradient(listOf(DjBrand, DjBrand2)))
                                .clickable { viewModel.downloadKokoroModel() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "Descargar Kokoro (~334 MB)",
                                color = Color(0xFF1A0A05),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Box(
                            Modifier
                                .height(42.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0x0FFFFFFF))
                                .border(1.dp, DjBorder, RoundedCornerShape(10.dp))
                                .clickable { archivePicker.launch(arrayOf("*/*")) }
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "Importar",
                                color = DjText,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}