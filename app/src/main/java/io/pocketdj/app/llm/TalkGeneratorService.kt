package io.pocketdj.app.llm

import android.content.Context
import android.util.Log
import io.pocketdj.app.spotify.TrackInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "TalkGeneratorService"
private const val MODEL_ASSET_PATH = "gemma4e2b.task"
private const val MAX_TOKENS = 150

class TalkGeneratorService(private val context: Context) {

    var isReady: Boolean = false
        private set

    // MediaPipe LlmInference インスタンス（モデルファイル配置後に初期化）
    // private var llmInference: LlmInference? = null

    fun initialize() {
        // TODO: モデルファイル (assets/$MODEL_ASSET_PATH) が存在する場合に初期化
        // val options = LlmInference.LlmInferenceOptions.builder()
        //     .setModelPath("/$MODEL_ASSET_PATH")
        //     .setMaxTokens(MAX_TOKENS)
        //     .build()
        // llmInference = LlmInference.createFromOptions(context, options)
        Log.d(TAG, "TalkGeneratorService: モデルファイル未配置のためスタブモードで動作")
        isReady = true
    }

    suspend fun generateTalk(nextTrack: TrackInfo): String = withContext(Dispatchers.Default) {
        if (!isReady) return@withContext ""

        val prompt = buildPrompt(nextTrack)
        Log.d(TAG, "生成プロンプト: $prompt")

        // TODO: llmInference?.generateResponse(prompt) に差し替える
        stubGenerate(nextTrack)
    }

    fun close() {
        // llmInference?.close()
        isReady = false
    }

    private fun buildPrompt(track: TrackInfo): String = """
        次の曲を紹介する一言を作ってください。

        曲名: ${track.title}
        アーティスト: ${track.artist}
        アルバム: ${track.album}
        ジャンル: ${track.genre}
        人気度: ${track.popularity}/100

        ルール：
        - 日本語1文のみ
        - 「次は」で始める
        - 句点で終わる
    """.trimIndent()

    private fun stubGenerate(track: TrackInfo): String =
        "次は${track.artist}の「${track.title}」です。"
}
