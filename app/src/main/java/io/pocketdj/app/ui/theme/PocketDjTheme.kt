package io.pocketdj.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val DjColorScheme = darkColorScheme(
    background = DjBg,
    surface = DjSurface,
    surfaceVariant = DjSurface2,
    primary = DjBrand,
    secondary = DjBrand2,
    onBackground = DjText,
    onSurface = DjText,
    onPrimary = SpotifyFg,
    outline = DjBorder,
)

@Composable
fun PocketDjTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DjColorScheme,
        content = content,
    )
}
