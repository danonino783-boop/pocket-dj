package io.pocketdj.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import io.pocketdj.app.ui.theme.DjBg
import io.pocketdj.app.ui.theme.DjBorder
import io.pocketdj.app.ui.theme.DjBrand
import io.pocketdj.app.ui.theme.DjBrand2
import io.pocketdj.app.ui.theme.DjBrandSoft
import io.pocketdj.app.ui.theme.DjBrandSoftBorder
import io.pocketdj.app.ui.theme.DjDanger
import io.pocketdj.app.ui.theme.DjSurface
import io.pocketdj.app.ui.theme.DjText
import io.pocketdj.app.ui.theme.DjTextDim
import io.pocketdj.app.ui.theme.DjTextMute
import io.pocketdj.app.ui.theme.SpotifyGreen

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val viewModel: SettingsViewModel = hiltViewModel()
    val radioSettings by viewModel.radioSettings.collectAsState()
    val modelState by viewModel.modelState.collectAsState()
    val isLlmReady = modelState is ModelState.Ready
    var detailMode by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .background(DjBg)
    ) {
        // ── Header ──────────────────────────────────────────────────
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(48.dp)
                .padding(start = 4.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = DjText, modifier = Modifier.size(22.dp))
            }
            Text(
                "設定",
                color = DjText,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
            )
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { detailMode = !detailMode },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (detailMode) "簡易" else "詳細",
                    color = DjBrand2,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        // ── Body ────────────────────────────────────────────────────
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp)
        ) {

            // Section 1: 読み上げ（常時表示）
            SettingsSectionLabel("読み上げ")
            SettingsCard {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    // 話速
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("読み上げ速度", color = DjText, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f))
                        Text(
                            "${String.format("%.1f", radioSettings.ttsSpeechRate)}×",
                            color = DjBrand2, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Slider(
                        value = radioSettings.ttsSpeechRate,
                        onValueChange = { viewModel.setSpeechRate(it) },
                        onValueChangeFinished = { viewModel.previewTts() },
                        valueRange = 0.75f..1.5f,
                        modifier = Modifier.fillMaxWidth(),
                        colors = SliderDefaults.colors(
                            thumbColor = DjBrand2,
                            activeTrackColor = DjBrand,
                            inactiveTrackColor = Color(0x14FFFFFF),
                        ),
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("遅め", color = DjTextMute, fontSize = 11.sp)
                        Text("速め", color = DjTextMute, fontSize = 11.sp)
                    }

                    // ピッチ
                    SettingsDivider()
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("ピッチ", color = DjText, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f))
                        Text(
                            "${String.format("%.1f", radioSettings.ttsPitch)}×",
                            color = DjBrand2, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Slider(
                        value = radioSettings.ttsPitch,
                        onValueChange = { viewModel.setPitch(it) },
                        onValueChangeFinished = { viewModel.previewTts() },
                        valueRange = 0.75f..1.5f,
                        modifier = Modifier.fillMaxWidth(),
                        colors = SliderDefaults.colors(
                            thumbColor = DjBrand2,
                            activeTrackColor = DjBrand,
                            inactiveTrackColor = Color(0x14FFFFFF),
                        ),
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("低め", color = DjTextMute, fontSize = 11.sp)
                        Text("高め", color = DjTextMute, fontSize = 11.sp)
                    }

                    // 音量
                    SettingsDivider()
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("読み上げ音量", color = DjText, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f))
                        Text(
                            "${(radioSettings.ttsVolume * 100).toInt()}%",
                            color = DjBrand2, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Slider(
                        value = radioSettings.ttsVolume,
                        onValueChange = { viewModel.setVolume(it) },
                        onValueChangeFinished = { viewModel.previewTts() },
                        valueRange = 0.0f..1.0f,
                        modifier = Modifier.fillMaxWidth(),
                        colors = SliderDefaults.colors(
                            thumbColor = DjBrand2,
                            activeTrackColor = DjBrand,
                            inactiveTrackColor = Color(0x14FFFFFF),
                        ),
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("小さく", color = DjTextMute, fontSize = 11.sp)
                        Text("大きく", color = DjTextMute, fontSize = 11.sp)
                    }
                }
            }

            // Section 2: ラジオ演出
            SettingsSectionLabel("ラジオ演出")
            RadioFeaturesToggleCard()
            Spacer(Modifier.height(8.dp))
            RadioPerformanceCard(detailMode = detailMode, isLlmReady = isLlmReady)

            // Section 3: AI生成（常時表示）
            SettingsSectionLabel("AI 生成")
            AiGenerationCard()
            Spacer(Modifier.height(8.dp))
            FreeTalkCard(detailMode = detailMode, isLlmReady = isLlmReady)

            if (detailMode) {

            // Section 4: キャッシュ
            SettingsSectionLabel("キャッシュ")
            SettingsCard {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("DJトークキャッシュ", color = DjText, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f))
                    Text("24 件 / 1.2 MB", color = DjTextMute, fontSize = 12.sp)
                }
                SettingsDivider()
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clickable { }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("キャッシュをクリア", color = DjDanger, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            } // end detailMode (AI生成・キャッシュ)

            Spacer(Modifier.height(24.dp))
        }
    }
}

// ── Radio Features Master Toggle ─────────────────────────────────

@Composable
private fun RadioFeaturesToggleCard(viewModel: SettingsViewModel = hiltViewModel()) {
    val radioSettings by viewModel.radioSettings.collectAsState()
    SettingsCard {
        SettingsToggleRow(
            label = "ラジオ機能",
            sub = if (radioSettings.radioFeaturesEnabled) "曲紹介・フリートーク・ニュースなどを有効化"
                  else "オフ時は曲紹介のみ再生されます",
            checked = radioSettings.radioFeaturesEnabled,
            enabled = true,
            onToggle = { viewModel.setRadioFeaturesEnabled(!radioSettings.radioFeaturesEnabled) },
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
        // タイムコール
        SettingsToggleRow(
            label = "タイムコール",
            sub = "曲間に現在の時刻をアナウンス",
            checked = radioSettings.timeCallEnabled,
            enabled = featuresOn,
            onToggle = { viewModel.setTimeCall(!radioSettings.timeCallEnabled) },
        )
        if (detailMode && featuresOn && radioSettings.timeCallEnabled) {
            SettingsDivider()
            TimeCallIntervalRow(
                intervalMinutes = radioSettings.timeCallIntervalMinutes,
                onSelect = { viewModel.setTimeCallInterval(it) },
            )
        }

        SettingsDivider()

        // 時間帯あいさつ
        SettingsToggleRow(
            label = "時間帯あいさつ",
            sub = "朝・昼・夕・夜の切り替わりに一言",
            checked = radioSettings.greetingEnabled,
            enabled = featuresOn,
            onToggle = { viewModel.setGreeting(!radioSettings.greetingEnabled) },
        )
        if (detailMode && featuresOn && radioSettings.greetingEnabled) {
            SettingsDivider()
            PeriodHourSettings(
                radioSettings = radioSettings,
                onHourChange = viewModel::setPeriodHour,
                onGreetingChange = viewModel::setPeriodGreeting,
            )
        }

        SettingsDivider()

        // ステーション ID
        SettingsToggleRow(
            label = "ステーション ID",
            sub = "定期的にラジオ局名を読み上げ",
            checked = radioSettings.stationIdEnabled,
            enabled = featuresOn,
            onToggle = { viewModel.setStationId(!radioSettings.stationIdEnabled) },
        )
        if (detailMode && featuresOn && radioSettings.stationIdEnabled) {
            SettingsDivider()
            SongIntervalRow(
                label = "間隔",
                presets = listOf(3, 5, 10),
                currentValue = radioSettings.stationIdIntervalSongs,
                onSelect = { viewModel.setStationIdInterval(it) },
            )
            SettingsDivider()
            StationIdTextsEditor(
                texts = radioSettings.stationIdTexts,
                onChange = { viewModel.setStationIdTexts(it) },
            )
        }

        SettingsDivider()

        // 特集アワー演出
        SettingsToggleRow(
            label = "特集アワー演出",
            sub = "プレイリスト名を定期的にアナウンス",
            checked = radioSettings.featureHourEnabled,
            enabled = featuresOn,
            onToggle = { viewModel.setFeatureHour(!radioSettings.featureHourEnabled) },
        )
        if (detailMode && featuresOn && radioSettings.featureHourEnabled) {
            SettingsDivider()
            SongIntervalRow(
                label = "間隔",
                presets = listOf(5, 10, 15),
                currentValue = radioSettings.featureHourIntervalSongs,
                onSelect = { viewModel.setFeatureHourInterval(it) },
            )
        }

        SettingsDivider()
        SettingsToggleRow(
            label = "音楽アニバーサリートーク",
            sub = "リリースから5年・10年などの節目を紹介",
            checked = radioSettings.anniversaryTalkEnabled,
            enabled = featuresOn,
            onToggle = { viewModel.setAnniversaryTalk(!radioSettings.anniversaryTalkEnabled) },
        )
        SettingsDivider()
        SettingsToggleRow(
            label = "ニュース読み上げ",
            sub = "NHKニュースを朝・昼・夕方・夜の各1回、曲間に読み上げ",
            checked = radioSettings.newsEnabled,
            enabled = featuresOn,
            onToggle = { viewModel.setNewsEnabled(!radioSettings.newsEnabled) },
        )
        if (detailMode && featuresOn && radioSettings.newsEnabled) {
            SettingsDivider()
            SettingsToggleRow(
                label = "朝（6〜11時）",
                checked = radioSettings.newsMorningEnabled,
                enabled = featuresOn,
                onToggle = { viewModel.setNewsMorningEnabled(!radioSettings.newsMorningEnabled) },
            )
            SettingsDivider()
            SettingsToggleRow(
                label = "昼（12〜15時）",
                checked = radioSettings.newsNoonEnabled,
                enabled = featuresOn,
                onToggle = { viewModel.setNewsNoonEnabled(!radioSettings.newsNoonEnabled) },
            )
            SettingsDivider()
            SettingsToggleRow(
                label = "夕方（17〜20時）",
                checked = radioSettings.newsEveningEnabled,
                enabled = featuresOn,
                onToggle = { viewModel.setNewsEveningEnabled(!radioSettings.newsEveningEnabled) },
            )
            SettingsDivider()
            SettingsToggleRow(
                label = "夜（21〜24時）",
                checked = radioSettings.newsNightEnabled,
                enabled = featuresOn,
                onToggle = { viewModel.setNewsNightEnabled(!radioSettings.newsNightEnabled) },
            )
        }
        SettingsDivider()
        SettingsToggleRow(
            label = "天気予報読み上げ",
            sub = "6〜12時は今日の天気、18〜24時は明日の天気を曲間にお知らせします",
            checked = radioSettings.weatherForecastEnabled,
            enabled = featuresOn,
            onToggle = { viewModel.setWeatherForecastEnabled(!radioSettings.weatherForecastEnabled) },
        )
    }
}

@Composable
private fun FreeTalkFrequencyRow(intervalMinutes: Int, onSelect: (Int) -> Unit) {
    val presets = listOf(
        "少ない" to 60,
        "普通"   to 30,
        "多い"   to 15,
        "とても多い" to 5,
    )
    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text("挿入頻度", color = DjTextMute, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            presets.forEach { (label, minutes) ->
                val selected = intervalMinutes == minutes
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) DjBrand else Color(0x0FFFFFFF))
                        .border(1.dp, if (selected) DjBrand else DjBorder, RoundedCornerShape(8.dp))
                        .clickable { onSelect(minutes) }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        color = if (selected) Color.White else DjTextDim,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Slider(
                value = (FREE_TALK_INTERVAL_MAX - intervalMinutes).toFloat(),
                onValueChange = { onSelect(FREE_TALK_INTERVAL_MAX - it.toInt()) },
                valueRange = 0f..(FREE_TALK_INTERVAL_MAX - FREE_TALK_INTERVAL_MIN).toFloat(),
                steps = FREE_TALK_INTERVAL_MAX - FREE_TALK_INTERVAL_MIN - 1,
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(
                    thumbColor = DjBrand,
                    activeTrackColor = DjBrand,
                    inactiveTrackColor = DjBorder,
                ),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                "${intervalMinutes}分",
                color = DjTextDim,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun WeatherLocationRow(locationKey: String, onSelect: (String) -> Unit) {
    val current = prefectureByKey(locationKey)
    var expanded by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { expanded = true }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text("天気の取得地点", color = DjText, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text("フリートーク天気素材に使用", color = DjTextMute, fontSize = 11.sp,
                    modifier = Modifier.padding(top = 3.dp))
            }
            Text(current.name, color = DjBrand2, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text("▾", color = DjTextMute, fontSize = 12.sp)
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
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("間隔", color = DjTextMute, fontSize = 12.sp, modifier = Modifier.width(32.dp))
        listOf(15, 30, 60).forEach { minutes ->
            val selected = intervalMinutes == minutes
            Box(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) DjBrand else Color(0x0FFFFFFF))
                    .border(1.dp, if (selected) DjBrand else DjBorder, RoundedCornerShape(8.dp))
                    .clickable { onSelect(minutes) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "${minutes}分",
                    color = if (selected) Color.White else DjTextDim,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}

@Composable
private fun SongIntervalRow(label: String, presets: List<Int>, currentValue: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, color = DjTextMute, fontSize = 12.sp, modifier = androidx.compose.ui.Modifier.width(32.dp))
        presets.forEach { preset ->
            val selected = currentValue == preset
            Box(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) DjBrand else Color(0x0FFFFFFF))
                    .border(1.dp, if (selected) DjBrand else DjBorder, RoundedCornerShape(8.dp))
                    .clickable { onSelect(preset) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "${preset}曲",
                    color = if (selected) Color.White else DjTextDim,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
        Spacer(Modifier.weight(1f))
        // スピナー
        Box(
            Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0x0FFFFFFF))
                .border(1.dp, DjBorder, RoundedCornerShape(6.dp))
                .clickable { if (currentValue > 1) onSelect(currentValue - 1) },
            contentAlignment = Alignment.Center,
        ) {
            Text("−", color = DjTextDim, fontSize = 14.sp)
        }
        Text(
            "$currentValue",
            color = DjText,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = androidx.compose.ui.Modifier.width(28.dp),
            textAlign = TextAlign.Center,
        )
        Box(
            Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0x0FFFFFFF))
                .border(1.dp, DjBorder, RoundedCornerShape(6.dp))
                .clickable { if (currentValue < 99) onSelect(currentValue + 1) },
            contentAlignment = Alignment.Center,
        ) {
            Text("＋", color = DjTextDim, fontSize = 14.sp)
        }
    }
}

@Composable
private fun StationIdTextsEditor(texts: List<String>, onChange: (List<String>) -> Unit) {
    val focusManager = LocalFocusManager.current
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        texts.forEachIndexed { index, text ->
            if (index > 0) Spacer(Modifier.height(6.dp))
            var draft by remember(text) { mutableStateOf(text) }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                    textStyle = androidx.compose.ui.text.TextStyle(color = DjText, fontSize = 13.sp),
                    placeholder = {
                        Text("ステーションID文言", color = DjTextMute, fontSize = 12.sp)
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
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0x0FFFFFFF))
                    .border(1.dp, DjBorder, RoundedCornerShape(8.dp))
                    .clickable { onChange(texts + "") }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("＋ 追加", color = DjTextDim, fontSize = 13.sp)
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
        PeriodRow(TimePeriod.MORNING, "朝", radioSettings.morningHour, radioSettings.morningGreeting),
        PeriodRow(TimePeriod.NOON,    "昼", radioSettings.noonHour,    radioSettings.noonGreeting),
        PeriodRow(TimePeriod.EVENING, "夕", radioSettings.eveningHour, radioSettings.eveningGreeting),
        PeriodRow(TimePeriod.NIGHT,   "夜", radioSettings.nightHour,   radioSettings.nightGreeting),
    )
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        periods.forEachIndexed { idx, row ->
            if (idx > 0) Spacer(Modifier.height(10.dp))

            // 境界時刻 row
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(row.label, color = DjTextMute, fontSize = 12.sp, modifier = Modifier.width(24.dp))
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0x0FFFFFFF))
                        .border(1.dp, DjBorder, RoundedCornerShape(6.dp))
                        .clickable { if (row.hour > 0) onHourChange(row.period, row.hour - 1) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("−", color = DjTextDim, fontSize = 14.sp)
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    String.format("%02d時", row.hour),
                    color = DjText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.width(40.dp),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0x0FFFFFFF))
                        .border(1.dp, DjBorder, RoundedCornerShape(6.dp))
                        .clickable { if (row.hour < 23) onHourChange(row.period, row.hour + 1) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("＋", color = DjTextDim, fontSize = 14.sp)
                }
            }

            // 挨拶文入力 row
            Spacer(Modifier.height(4.dp))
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
                textStyle = androidx.compose.ui.text.TextStyle(
                    color = DjText,
                    fontSize = 13.sp,
                ),
                placeholder = {
                    Text("挨拶文（最大${GREETING_MAX_LENGTH}文字）", color = DjTextMute, fontSize = 12.sp)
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
            label = "フリートーク",
            sub = when {
                !featuresOn -> "ラジオ機能がオフです"
                !isLlmReady -> "AI モデルの初期化が必要です"
                else        -> "AIが自由なテーマで 3〜5 分のトークを挿入"
            },
            checked = radioSettings.freeTalkEnabled,
            enabled = freeTalkEnabled,
            onToggle = { viewModel.setFreeTalkEnabled(!radioSettings.freeTalkEnabled) },
        )
        if (detailMode && freeTalkEnabled && radioSettings.freeTalkEnabled) {
            SettingsDivider()
            FreeTalkFrequencyRow(
                intervalMinutes = radioSettings.freeTalkIntervalMinutes,
                onSelect = { viewModel.setFreeTalkIntervalMinutes(it) },
            )
            SettingsDivider()
            WeatherLocationRow(
                locationKey = radioSettings.weatherLocationKey,
                onSelect = { viewModel.setWeatherLocation(it) },
            )
        }
    }
}

// ── AI Generation Card ────────────────────────────────────────────

@Composable
private fun AiGenerationCard(viewModel: SettingsViewModel = hiltViewModel()) {
    val modelState by viewModel.modelState.collectAsState()
    val isReady = modelState is ModelState.Ready
    val isDownloading = modelState is ModelState.Downloading || modelState is ModelState.Loading

    SettingsCard {
        // AI DJ Toggle row
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Brush.linearGradient(listOf(DjBrand, DjBrand2))),
                contentAlignment = Alignment.Center,
            ) { SparkleIconSettings(18.dp, Color.White) }
            Column(Modifier.weight(1f)) {
                Text("AI DJトーク", color = DjText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text("Gemma 4 E2B · 2.5 GB", color = DjTextMute, fontSize = 11.sp,
                    modifier = Modifier.padding(top = 2.dp))
            }
            SettingsToggle(on = isReady, disabled = isDownloading, onClick = {})
        }
        SettingsDivider()

        // Body — varies by state
        when (val s = modelState) {
            is ModelState.Idle, is ModelState.Failed -> {
                Column(Modifier.padding(16.dp)) {
                    if (s is ModelState.Failed) {
                        Text(
                            "初期化に失敗しました",
                            color = DjBrand2, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(bottom = 12.dp),
                        )
                    }
                    BrandGradButton(
                        label = if (s is ModelState.Failed) "再試行" else "モデルを初期化",
                        onClick = { if (s is ModelState.Failed) viewModel.retryDownload() else viewModel.downloadModel() },
                    )
                    if (s is ModelState.Idle) {
                        Text(
                            "モデルは既にアプリに同梱されています",
                            color = DjTextMute, fontSize = 11.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                        )
                    }
                }
            }
            is ModelState.Downloading -> {
                val progress = s.progress
                val copiedGb = String.format("%.1f", progress * 2.5f)
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("コピー中…", color = DjTextDim, fontSize = 12.sp)
                        Text("$copiedGb GB / 2.5 GB", color = DjTextMute, fontSize = 12.sp)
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
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("初期化中…", color = DjTextDim, fontSize = 12.sp, modifier = Modifier.weight(1f))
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
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "準備完了", color = SpotifyGreen, fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

// ── Shared Settings UI components ─────────────────────────────────

@Composable
private fun SettingsSectionLabel(text: String) {
    Text(
        text,
        color = DjTextMute,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
        modifier = Modifier.padding(start = 4.dp, top = 24.dp, bottom = 8.dp),
    )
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
private fun SettingsToggleRow(
    label: String,
    sub: String? = null,
    comingSoon: Boolean = false,
    checked: Boolean,
    enabled: Boolean = true,
    onToggle: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (!enabled) Modifier.then(Modifier) else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    label, color = if (enabled) DjText else DjTextDim,
                    fontSize = 14.sp, fontWeight = FontWeight.Medium,
                )
                if (comingSoon) ComingSoonBadge()
            }
            if (sub != null) {
                Text(sub, color = DjTextMute, fontSize = 11.sp,
                    modifier = Modifier.padding(top = 3.dp))
            }
        }
        SettingsToggle(on = checked, disabled = !enabled, onClick = onToggle)
    }
}

@Composable
private fun SettingsToggle(on: Boolean, disabled: Boolean = false, onClick: () -> Unit) {
    val alpha = if (disabled) 0.5f else 1f
    Box(
        Modifier
            .size(width = 42.dp, height = 24.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (on) DjBrand else Color(0x1FFFFFFF))
            .then(if (!disabled) Modifier.clickable(onClick = onClick) else Modifier)
            .then(Modifier.then(Modifier)), // opacity via parent if needed
    ) {
        Box(
            Modifier
                .padding(2.dp)
                .size(20.dp)
                .align(if (on) Alignment.CenterEnd else Alignment.CenterStart)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = alpha)),
        )
    }
}

@Composable
private fun ComingSoonBadge() {
    Text(
        "Coming Soon",
        color = DjBrand2,
        fontSize = 9.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.6.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(DjBrandSoft)
            .border(1.dp, DjBrandSoftBorder, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.5.dp),
    )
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
    androidx.compose.foundation.Canvas(Modifier.size(size)) {
        val path = androidx.compose.ui.graphics.Path()
        val s = this.size.minDimension / 24f
        // outer star
        val outerD = "M12 2l1.8 5.2L19 9l-5.2 1.8L12 16l-1.8-5.2L5 9l5.2-1.8L12 2z"
        // mini star
        path.moveTo(19 * s, 14 * s)
        path.lineTo(19.8f * s, 16.2f * s)
        path.lineTo(22 * s, 17 * s)
        path.lineTo(19.8f * s, 17.8f * s)
        path.lineTo(19 * s, 20 * s)
        path.lineTo(18.2f * s, 17.8f * s)
        path.lineTo(16 * s, 17 * s)
        path.lineTo(18.2f * s, 16.2f * s)
        path.close()
        drawPath(path, tint)
        // outer star
        val starPath = androidx.compose.ui.graphics.Path().apply {
            moveTo(12 * s, 2 * s)
            lineTo(13.8f * s, 7.2f * s)
            lineTo(19 * s, 9 * s)
            lineTo(13.8f * s, 10.8f * s)
            lineTo(12 * s, 16 * s)
            lineTo(10.2f * s, 10.8f * s)
            lineTo(5 * s, 9 * s)
            lineTo(10.2f * s, 7.2f * s)
            close()
        }
        drawPath(starPath, tint)
    }
}
