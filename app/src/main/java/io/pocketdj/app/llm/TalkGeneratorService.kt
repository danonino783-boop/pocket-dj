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

    private var engine: com.google.ai.edge.litertlm.Engine? = null
    private var conversation: com.google.ai.edge.litertlm.Conversation? = null

    suspend fun initialize() = withContext(Dispatchers.IO) {
        try {
            val modelFile = java.io.File(context.filesDir, MODEL_ASSET_PATH)
            if (!modelFile.exists()) {
                Log.i(TAG, "モデルファイルを assets から filesDir へコピー中（2.59 GB）")
                context.assets.open(MODEL_ASSET_PATH).use { input ->
                    modelFile.outputStream().use { output -> input.copyTo(output) }
                }
                Log.i(TAG, "コピー完了")
            }
            val engineConfig = com.google.ai.edge.litertlm.EngineConfig(
                modelPath = modelFile.absolutePath,
                backend = com.google.ai.edge.litertlm.Backend.CPU()
            )
            engine = com.google.ai.edge.litertlm.Engine(engineConfig)
            engine?.initialize()
            conversation = engine?.createConversation()
            isReady = true
            Log.i(TAG, "LiteRT-LM エンジン初期化完了")
        } catch (e: Exception) {
            Log.e(TAG, "LiteRT-LM エンジン初期化失敗: ${e.message}", e)
        }
    }

    suspend fun generateTalk(nextTrack: TrackInfo): String = withContext(Dispatchers.Default) {
        if (!isReady) return@withContext ""

        val prompt = buildPrompt(nextTrack)
        Log.d(TAG, "生成プロンプト: $prompt")
        (conversation?.sendMessage(prompt) as? String) ?: ""
    }

    fun close() {
        conversation = null
        engine?.close()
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
}
