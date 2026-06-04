package io.pocketdj.app.demo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.pocketdj.app.ui.PocketDjScreenContent
import io.pocketdj.app.ui.ScreenState
import io.pocketdj.app.ui.TTSOverlayLayer
import io.pocketdj.app.ui.theme.PocketDjTheme

/**
 * OSS 公開用スクショ撮影専用のデモ画面（debug ビルドのみ）。
 *
 * 架空データ ([DemoData]) で各画面パターンを実機レンダリングで表示する。
 * blur グローやアニメーションを含む本物の見た目を撮影できる。
 *
 * 操作:
 * - ピルをタップ: 次のパターンへ
 * - ピルを長押し: ピルを隠す（クリーンなスクショ用）／もう一度長押しで再表示
 */
class DemoActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PocketDjTheme {
                DemoRoot()
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DemoRoot() {
    val patterns = DemoData.patterns
    var index by remember { mutableIntStateOf(0) }
    var chromeVisible by remember { mutableStateOf(true) }
    val pattern = patterns[index]

    Box(Modifier.fillMaxSize()) {
        PocketDjScreenContent(
            state = pattern.state,
            djEnabled = pattern.djEnabled,
            // 撮影中の誤操作で状態が変わらないよう、操作系コールバックは未接続のまま
        )
        TTSOverlayLayer(ttsOverlay = pattern.ttsOverlay, onSkip = {})

        if (chromeVisible) {
            Text(
                "${pattern.label}  (${index + 1}/${patterns.size})  ・タップで次へ／長押しで非表示",
                color = Color.White,
                fontSize = 11.sp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xCC000000))
                    .combinedClickable(
                        onClick = { index = (index + 1) % patterns.size },
                        onLongClick = { chromeVisible = false },
                    )
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        } else {
            // 非表示中は画面全体を透明なジェスチャー層にする（小さなヒットエリアだと当たらず
            // 復帰できないため）。タップで次のパターン、長押しでピルを再表示。
            // indication=null でリップルを出さないのでスクショには一切写らない。
            Box(
                Modifier
                    .fillMaxSize()
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { index = (index + 1) % patterns.size },
                        onLongClick = { chromeVisible = true },
                    )
            )
        }
    }
}
