package io.pocketdj.app.llm

import android.content.Context
import android.util.Log
import io.pocketdj.app.spotify.TrackInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "TalkGeneratorService"
private const val MODEL_ASSET_PATH = "gemma4e2b.litertlm"

class TalkGeneratorService(private val context: Context) {

    var isReady: Boolean = false
        private set

    // LiteRT-LM Engine インスタンス（モデルファイル配置後に初期化）
    // private var engine: com.google.ai.edge.litertlm.Engine? = null
    // private var conversation: com.google.ai.edge.litertlm.Conversation? = null

    fun initialize() {
        // TODO: モデルファイル (assets/$MODEL_ASSET_PATH) が存在する場合に初期化
        // assets/ から filesDir へコピーしてからパスを渡す（LiteRT-LM は実ファイルパスが必要）
        // val modelFile = java.io.File(context.filesDir, MODEL_ASSET_PATH)
        // if (!modelFile.exists()) {
        //     context.assets.open(MODEL_ASSET_PATH).use { input ->
        //         modelFile.outputStream().use { output -> input.copyTo(output) }
        //     }
        // }
        // val engineConfig = com.google.ai.edge.litertlm.EngineConfig(
        //     modelPath = modelFile.absolutePath,
        //     backend = com.google.ai.edge.litertlm.Backend.CPU()
        // )
        // engine = com.google.ai.edge.litertlm.Engine(engineConfig)
        // engine?.initialize()  // バックグラウンドスレッドで実行（最大10秒程度）
        // conversation = engine?.createConversation()
        Log.d(TAG, "TalkGeneratorService: モデルファイル未配置のためスタブモードで動作")
        isReady = true
    }

    suspend fun generateTalk(nextTrack: TrackInfo): String = withContext(Dispatchers.Default) {
        if (!isReady) return@withContext ""

        val prompt = buildPrompt(nextTrack)
        Log.d(TAG, "生成プロンプト: $prompt")

        // TODO: conversation?.sendMessage(prompt) に差し替える
        stubGenerate(nextTrack)
    }

    fun close() {
        // conversation = null
        // engine?.close()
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
