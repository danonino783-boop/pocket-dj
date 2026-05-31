package io.pocketdj.app.ui.theme

import androidx.compose.ui.graphics.Color

// ── Design token colors ──
val DjBg = Color(0xFF0B0B10)
val DjSurface = Color(0xFF1A1A22)         // 旧 #16161C → カードを持ち上げ文字を浮かせる
val DjSurface2 = Color(0xFF23232E)
val DjSubPanel = Color(0xFF13131A)        // 詳細サブパネルの沈んだ背景
val DjBorder = Color(0x1EFFFFFF)          // 旧 0.06 → 区切り線を視認可能に (0.12)
val DjBorderSoft = Color(0x14FFFFFF)      // rgba(255,255,255,0.08)

val DjText = Color(0xFFF6F6F8)            // 主テキスト
val DjTextDim = Color(0xFFC4C4CE)         // 旧 #A1A1AA → サブ説明文を明るく
val DjTextMute = Color(0xFF9B9BA7)        // 旧 #6B6B74 → 最小ラベルも読める明度に
val DjLabel = Color(0xFFDADAE2)           // セクションラベル（強調）

val DjBrand = Color(0xFFFF7A59)           // Pocket DJ sunset primary
val DjBrand2 = Color(0xFFFFC078)          // 旧 #FFB86B → 値ラベルの可読性を少し上げる
val DjBrandSoft = Color(0x24FF7A59)       // rgba(255,122,89,0.14)
val DjBrandSoftBorder = Color(0x52FF7A59) // rgba(255,122,89,0.32)
val DjAccentLine = Color(0x8CFF7A59)      // rgba(255,122,89,0.55) - サブパネル左線

val SpotifyGreen = Color(0xFF3BE07A)      // 旧 #1ED760 → 暗背景での文字可読性UP
val SpotifyFg = Color(0xFF0A0A0D)
val DjDanger = Color(0xFFFF7B7B)          // 旧 #FF6B6B

// ── Derived constants ──
val ProgressTrack = Color(0x1EFFFFFF)    // rgba(255,255,255,0.12)
val PlayButtonShadow = Color(0x2EFFFFFF) // rgba(255,255,255,0.18)
val GlowOverlay = Color(0x2EFF7A59)      // rgba(255,122,89,0.18) for bg glow
val DarkOverlay = Color(0x59000000)      // rgba(0,0,0,0.35)
val SurfaceOverlay = Color(0x0AFFFFFF)   // rgba(255,255,255,0.06) surface tint
