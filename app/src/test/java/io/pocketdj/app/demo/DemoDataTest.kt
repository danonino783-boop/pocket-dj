package io.pocketdj.app.demo

import io.pocketdj.app.ui.DjFocusState
import io.pocketdj.app.ui.ScreenState
import io.pocketdj.app.ui.TTSOverlay
import io.pocketdj.app.ui.TrackUiModel
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * デモデータの不変条件テスト。
 *
 * 最重要: OSS 公開用スクショで実在のアルバムアートを一切映さないことを保証する。
 * 全パターンの全トラックで albumArt / albumImageUrl が null であることを検証する。
 */
class DemoDataTest {

    /** 1 パターンに含まれる全 TrackUiModel を収集する。 */
    private fun tracksOf(pattern: DemoPattern): List<TrackUiModel> {
        val tracks = mutableListOf<TrackUiModel>()
        when (val s = pattern.state) {
            is ScreenState.Connected -> {
                tracks += s.current
                tracks += s.previous
                tracks += s.next
                s.djFocus?.let { tracks += it.track }
            }
            is ScreenState.Generating -> {
                tracks += s.current
                tracks += s.previous
                tracks += s.next
                s.djFocus?.let { tracks += it.track }
            }
            is ScreenState.Disconnected -> Unit
        }
        pattern.ttsOverlay?.let { tracks += it.nextTrack }
        return tracks
    }

    @Test
    fun `パターンが1つ以上ある`() {
        assertTrue(DemoData.patterns.isNotEmpty())
    }

    @Test
    fun `全トラックが実アルバムアートを持たない`() {
        DemoData.patterns.forEach { pattern ->
            tracksOf(pattern).forEach { track ->
                assertNull(
                    "pattern='${pattern.label}' track='${track.title}' に albumArt が設定されている",
                    track.albumArt,
                )
                assertNull(
                    "pattern='${pattern.label}' track='${track.title}' に albumImageUrl が設定されている",
                    track.albumImageUrl,
                )
            }
        }
    }

    @Test
    fun `各トラックは procedural cover art 用の色を持つ`() {
        DemoData.patterns.forEach { pattern ->
            tracksOf(pattern).forEach { track ->
                assertTrue(
                    "pattern='${pattern.label}' track='${track.title}' に coverColors がない",
                    track.coverColors.isNotEmpty(),
                )
            }
        }
    }

    @Test
    fun `DJ会話テキストは空でない`() {
        val talkTexts = DemoData.patterns.flatMap { pattern ->
            buildList {
                (pattern.state as? ScreenState.Connected)?.djFocus?.text?.let { add(it) }
                pattern.ttsOverlay?.spokenSoFar?.let { add(it) }
            }
        }
        assertTrue("DJ会話テキストを含むパターンが1つもない", talkTexts.isNotEmpty())
        talkTexts.forEach { assertFalse("空の会話テキストがある", it.isBlank()) }
    }

    @Test
    fun `各パターンに説明ラベルがある`() {
        DemoData.patterns.forEach {
            assertFalse("ラベルが空のパターンがある", it.label.isBlank())
        }
    }
}
