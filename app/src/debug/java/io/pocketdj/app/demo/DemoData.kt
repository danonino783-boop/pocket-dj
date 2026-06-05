package io.pocketdj.app.demo

import androidx.compose.ui.graphics.Color
import io.pocketdj.app.ui.CoverMotif
import io.pocketdj.app.ui.DjFocusState
import io.pocketdj.app.ui.PlaybackState
import io.pocketdj.app.ui.ScreenState
import io.pocketdj.app.ui.TTSOverlay
import io.pocketdj.app.ui.TrackUiModel

/**
 * デモ画面の 1 スナップショット。実機スクショ撮影用。
 *
 * @param label 撮影者向けに画面上部へ表示する説明（スクショには含めなくてよい）
 */
data class DemoPattern(
    val label: String,
    val state: ScreenState,
    val ttsOverlay: TTSOverlay? = null,
    val djEnabled: Boolean = true,
)

/**
 * OSS 公開用デモのダミーデータ。
 *
 * 方針:
 * - アーティスト名・曲名はすべて架空。実在の楽曲・人物とは無関係。
 * - DJ 会話文は「実機が実際に出力する内容」に合わせる（高級 LLM 風の創作にしない）:
 *   - 曲紹介: 架空アーティストは Wikipedia 記事が無いため、実機では LLM ではなく
 *     TalkGeneratorService.buildFallbackTalk の定型文（短い 1 文）が選ばれる。それを再現。
 *   - あいさつ/タイムコール: RadioPerformanceService の greeting + time-call 定型文の連結を再現。
 *   - フリートーク: 端末から回収した実ログ（小型 Gemma の実出力）のうち、実在アーティスト・
 *     固有名詞を含まない著作権セーフなテーマ（SOCIAL_OBSERVATION）の生成テキストをそのまま使用。
 * - albumArt / albumImageUrl は一切設定しない → procedural cover art のみが描画され、
 *   実在のアルバムジャケットが映り込む余地が構造的に存在しない（DemoDataTest で保証）。
 *
 * このコードは debug ソースセットにのみ存在し、release APK には含まれない。
 */
object DemoData {

    // ── 架空トラック（procedural cover art の色とモチーフのみ） ──────────────

    private val trackMidnight = TrackUiModel(
        id = "demo-1",
        title = "真夜中のシグナル",
        artist = "ネオン・キャラバン",
        coverColors = listOf(Color(0xFF1B2A4A), Color(0xFF5B7BD6), Color(0xFFB388FF)),
        coverMotif = CoverMotif.Wave,
    )

    private val trackCoastline = TrackUiModel(
        id = "demo-2",
        title = "海岸線のメロディ",
        artist = "灯台レコーズ",
        coverColors = listOf(Color(0xFF0E3B43), Color(0xFF35C0A8), Color(0xFFBFF2E5)),
        coverMotif = CoverMotif.Circle,
    )

    private val trackPaperMoon = TrackUiModel(
        id = "demo-3",
        title = "Paper Moon Drive",
        artist = "Violet Harbor",
        coverColors = listOf(Color(0xFF3A1B4A), Color(0xFFB44CC0), Color(0xFFFFC2F0)),
        coverMotif = CoverMotif.Dot,
    )

    private val trackMorningCoffee = TrackUiModel(
        id = "demo-4",
        title = "あさやけコーヒー",
        artist = "さとう みのり",
        coverColors = listOf(Color(0xFF5A2E16), Color(0xFFE8924A), Color(0xFFFFE0B2)),
        coverMotif = CoverMotif.Stripe,
    )

    private val trackFerris = TrackUiModel(
        id = "demo-5",
        title = "Ferris Wheel",
        artist = "The Paper Planes",
        coverColors = listOf(Color(0xFF12303A), Color(0xFF3E8FB0), Color(0xFFBFE3F2)),
        coverMotif = CoverMotif.Square,
    )

    private val trackSlowdown = TrackUiModel(
        id = "demo-6",
        title = "スロウダウン",
        artist = "青写真",
        coverColors = listOf(Color(0xFF1A2438), Color(0xFF4A5C8A), Color(0xFF9FB0E0)),
        coverMotif = CoverMotif.Wave,
    )

    // ── DJ 会話文（実機の実出力に準拠） ──────────────────────────────────

    // 曲紹介: buildFallbackTalk の basic 定型文 "$op、${artist} の、${title} をお届けします。"
    // （架空アーティストは Wikipedia 記事が無く LLM 生成にならないため、これが実出力）
    private const val TALK_INTRO =
        "続いては、ネオン・キャラバン の、真夜中のシグナル をお届けします。"

    // あいさつ + タイムコール: RadioSettings.nightGreeting + TIME_CALL_TEMPLATES の連結（joinToString("")）
    private const val TALK_GREETING =
        "夜も深まってきましたね。この後も音楽をお楽しみください。ただいまの時刻は23時ちょうどです。"

    // フリートーク: 回収ログ freetalk_20260604_*（@95bdd24, theme=SOCIAL_OBSERVATION）の
    // === GENERATED === をそのまま引用。実在アーティスト・固有名詞を含まない小型 LLM の実出力。
    private const val TALK_FREETALK =
        "写真撮る前に何か食べてしまうことと、撮ってから食べるかで、その体験が全然違うんですよね。" +
            "先日、友達と旅行に行ったとき、とても綺麗な風景を撮ろうととても集中して立っていたんです。" +
            "その時、つい持っていたお菓子を口にしてしまったんですよ。" +
            "撮った後の写真と、そのお菓子を口にした時の感覚が、全然違うのが分かったんです。"

    private val nowPlaying = PlaybackState(
        isPlaying = true,
        positionMs = 72_000L,
        durationMs = 215_000L,
    )

    private val demoQueue = listOf(
        trackCoastline.copy(hasDjBadge = true),
        trackPaperMoon,
        trackMorningCoffee,
        trackFerris,
        trackSlowdown,
    )

    private const val PLAYLIST = "深夜の無限ラジオ"

    private val connectedBase = ScreenState.Connected(
        current = trackMidnight,
        previous = emptyList(),
        next = demoQueue,
        playlistName = PLAYLIST,
        djFocus = DjFocusState(track = trackMidnight, text = TALK_INTRO),
        playback = nowPlaying,
        djEnabled = true,
    )

    val patterns: List<DemoPattern> = listOf(
        // ① 曲紹介カード完成
        DemoPattern(
            label = "① 曲紹介カード",
            state = connectedBase,
        ),
        // ② DJトーク生成中（シマー）
        DemoPattern(
            label = "② 生成中",
            state = ScreenState.Generating(
                current = trackMidnight,
                previous = emptyList(),
                next = demoQueue,
                playlistName = PLAYLIST,
                playback = nowPlaying,
                djFocus = null,
            ),
        ),
        // ③ TTS 読み上げオーバーレイ（曲紹介）
        DemoPattern(
            label = "③ 読み上げ中（曲紹介）",
            state = connectedBase,
            ttsOverlay = TTSOverlay(
                spokenSoFar = TALK_INTRO,
                nextTrack = trackCoastline,
            ),
        ),
        // ④ タイムコール・あいさつ（次の曲表示なし）
        DemoPattern(
            label = "④ あいさつ・タイムコール",
            state = connectedBase,
            ttsOverlay = TTSOverlay(
                spokenSoFar = TALK_GREETING,
                nextTrack = emptyNextTrack(),
            ),
        ),
        // ⑤ フリートーク（次の曲表示なし）
        DemoPattern(
            label = "⑤ フリートーク",
            state = connectedBase,
            ttsOverlay = TTSOverlay(
                spokenSoFar = TALK_FREETALK,
                nextTrack = emptyNextTrack(),
            ),
        ),
        // ⑥ 未接続（オンボーディング）
        DemoPattern(
            label = "⑥ 未接続画面",
            state = ScreenState.Disconnected(isReAuth = false),
        ),
    )

    /** 次の曲を表示しないオーバーレイ用のプレースホルダー（title 空でサムネのみ描画）。 */
    private fun emptyNextTrack() = TrackUiModel(
        id = "demo-tts-next",
        title = "",
        artist = "",
        coverColors = listOf(Color(0xFF1A2438), Color(0xFF4A5C8A), Color(0xFF9FB0E0)),
        coverMotif = CoverMotif.Wave,
    )
}
