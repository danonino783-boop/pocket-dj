package io.pocketdj.app.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.pocketdj.app.ui.theme.DjAccentLine
import io.pocketdj.app.ui.theme.DjBg
import io.pocketdj.app.ui.theme.DjBorderSoft
import io.pocketdj.app.ui.theme.DjBrand
import io.pocketdj.app.ui.theme.DjText
import io.pocketdj.app.ui.theme.DjTextDim
import io.pocketdj.app.ui.theme.DjTextMute

private data class OssLibrary(val name: String, val license: String)

private val OSS_LIBRARIES = listOf(
    OssLibrary("Jetpack Compose / AndroidX / Material3", "Apache 2.0"),
    OssLibrary("Hilt (Dagger)", "Apache 2.0"),
    OssLibrary("Kotlin Coroutines", "Apache 2.0"),
    OssLibrary("OkHttp", "Apache 2.0"),
    OssLibrary("Coil", "Apache 2.0"),
    OssLibrary("ExoPlayer (Media3)", "Apache 2.0"),
    OssLibrary("LiteRT-LM", "Apache 2.0"),
)

@Composable
fun AboutScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val versionName = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrDefault("—")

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
                    "Acerca de esta app",
                    color = DjText,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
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
                .padding(horizontal = 16.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {

            val iconBitmap = remember {
                context.packageManager
                    .getApplicationIcon(context.packageName)
                    .toBitmap(width = 192, height = 192)
                    .asImageBitmap()
            }
            Image(
                painter = BitmapPainter(iconBitmap),
                contentDescription = null,
                modifier = Modifier
                    .size(80.dp)
                    .clip(RoundedCornerShape(18.dp)),
            )

            Spacer(Modifier.height(16.dp))

            Text(
                "Pocket DJ",
                color = DjText,
                fontSize = 26.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Versión $versionName",
                color = DjTextMute,
                fontSize = 13.sp,
            )

            Spacer(Modifier.height(36.dp))

            // ── Desarrollador ───────────────────────────────────────
            AboutSectionLabel("DESARROLLADOR")
            AboutLinkRow(
                label = "notdefine-soft",
                url = "https://notdefine.com/links/",
                onOpen = { url ->
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }
            )

            Spacer(Modifier.height(28.dp))

            // ── Tecnología ──────────────────────────────────────────
            AboutSectionLabel("TECNOLOGÍA")
            AboutInfoCard {
                AboutInfoRow("Comentarios musicales con IA", "LiteRT-LM")
                AboutInfoRow("Síntesis de voz (TTS)", "Android TTS")
                AboutInfoRow("Reproducción de música", "Spotify", divider = false)
            }

            Spacer(Modifier.height(28.dp))

            // ── Licencias de código abierto ─────────────────────────
            AboutSectionLabel("LICENCIAS DE CÓDIGO ABIERTO")
            AboutInfoCard {
                OSS_LIBRARIES.forEachIndexed { index, lib ->
                    AboutInfoRow(lib.name, lib.license, divider = index < OSS_LIBRARIES.lastIndex)
                }
            }

            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
private fun AboutSectionLabel(text: String) {
    Text(
        text,
        color = DjTextMute,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, bottom = 8.dp),
    )
}

@Composable
private fun AboutInfoCard(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Color(0xFF1A1A22), RoundedCornerShape(12.dp))
            .padding(horizontal = 16.dp),
    ) {
        content()
    }
}

@Composable
private fun AboutInfoRow(label: String, value: String, divider: Boolean = true) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = DjTextDim, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(value, color = DjText, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
    if (divider) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(DjBorderSoft))
    }
}

@Composable
private fun AboutLinkRow(label: String, url: String, onOpen: (String) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Color(0xFF1A1A22), RoundedCornerShape(12.dp))
            .clickable { onOpen(url) }
            .padding(horizontal = 16.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = DjBrand, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Filled.OpenInNew, null, tint = DjAccentLine, modifier = Modifier.size(16.dp))
    }
}