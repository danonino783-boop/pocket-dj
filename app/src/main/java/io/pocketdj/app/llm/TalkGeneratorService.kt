package io.pocketdj.app.llm

import android.content.Context
import android.util.Log
import io.pocketdj.app.spotify.TrackInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val TAG = "TalkGeneratorService"
private const val MODEL_ASSET_PATH = "gemma4e2b.litertlm"

class TalkGeneratorService(private val context: Context) {

    private val generationMutex = Mutex()

    private val _isReadyFlow = MutableStateFlow(false)
    val isReadyFlow: StateFlow<Boolean> = _isReadyFlow.asStateFlow()

    var isReady: Boolean = false
        private set(value) {
            field = value
            _isReadyFlow.value = value
        }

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
        generationMutex.withLock {
            if (!isReady) {
                val fallback = buildFallbackTalk(nextTrack)
                Log.d(TAG, "LLM未準備: フォールバック使用: $fallback")
                return@withLock fallback
            }

            val prompt = buildPrompt(nextTrack)
            Log.d(TAG, "生成プロンプト: $prompt")
            (conversation?.sendMessage(prompt) as? String) ?: buildFallbackTalk(nextTrack)
        }
    }

    private fun buildFallbackTalk(track: TrackInfo): String {
        val basic = listOf(
            "次は、${track.artist} の ${track.title} です。",
            "続いては ${track.artist}、${track.title}。",
            "お次は ${track.artist} で ${track.title}。",
            "次の曲は ${track.artist} の ${track.title}。",
        )
        val withAlbum = listOf(
            "お次は ${track.artist} の ${track.title}、アルバム「${track.album}」からお送りします。",
            "次は ${track.artist}、アルバム「${track.album}」より ${track.title} です。",
            "${track.artist} のアルバム「${track.album}」から、${track.title}。",
        )
        val withPopularity = when {
            track.popularity >= 70 -> listOf(
                "人気曲、${track.artist} の ${track.title}。",
                "みんな大好き ${track.artist}、${track.title}。",
            )
            track.popularity in 1..30 -> listOf(
                "隠れた名曲、${track.artist} の ${track.title}。",
                "知る人ぞ知る ${track.artist}、${track.title}。",
            )
            else -> emptyList()
        }
        return (basic + withAlbum + withPopularity).random()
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
