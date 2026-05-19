package io.pocketdj.app.llm

import android.content.Context
import android.util.Log
import io.pocketdj.app.music.MusicMeta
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
            isReady = true
            Log.i(TAG, "LiteRT-LM エンジン初期化完了")
        } catch (e: Exception) {
            Log.e(TAG, "LiteRT-LM エンジン初期化失敗: ${e.message}", e)
        }
    }

    suspend fun generateTalk(nextTrack: TrackInfo, meta: MusicMeta? = null): String = withContext(Dispatchers.Default) {
        generationMutex.withLock {
            val currentEngine = engine
            if (!isReady || currentEngine == null) {
                val fallback = buildFallbackTalk(nextTrack, meta)
                Log.d(TAG, "LLM未準備: フォールバック使用: $fallback")
                return@withLock fallback
            }

            val conv = try {
                currentEngine.createConversation()
            } catch (e: Exception) {
                Log.w(TAG, "createConversation失敗: ${e.message} → フォールバック使用")
                return@withLock buildFallbackTalk(nextTrack, meta)
            }

            val prompt = buildPrompt(nextTrack, meta)
            Log.d(TAG, "生成プロンプト: $prompt")
            val result = try {
                conv.sendMessage(prompt)
            } finally {
                runCatching { conv.close() }
            }
            val llmText = extractText(result)
            if (llmText != null) {
                Log.d(TAG, "LLM生成完了: $llmText")
                llmText
            } else {
                Log.w(TAG, "LLM生成失敗: フォールバック使用")
                buildFallbackTalk(nextTrack, meta)
            }
        }
    }

    private fun buildFallbackTalk(track: TrackInfo, meta: MusicMeta? = null): String {
        val openers = listOf("次は", "続いては", "お次は")
        val op = openers.random()
        val basic = listOf(
            "$op、${track.artist} の ${track.title} です。",
            "$op ${track.artist}、${track.title}。",
            "$op ${track.artist} で ${track.title}。",
        )
        val withYear = if (meta?.releaseYear != null) listOf(
            "$op ${meta.releaseYear}年リリース、${track.artist} の ${track.title} です。",
            "$op ${track.artist} で ${track.title}。${meta.releaseYear}年の作品です。",
        ) else emptyList()
        val withCountry = if (meta?.artistCountry != null && countryName(meta.artistCountry).isNotEmpty()) listOf(
            "$op、${countryName(meta.artistCountry)}出身の ${track.artist} で ${track.title}。",
        ) else emptyList()
        val withYearAndCountry = if (meta?.releaseYear != null && meta.artistCountry != null && countryName(meta.artistCountry).isNotEmpty()) listOf(
            "$op、${countryName(meta.artistCountry)}出身の ${track.artist}、${meta.releaseYear}年の ${track.title}。",
            "$op ${meta.releaseYear}年リリース、${track.artist} の ${track.title} です。",
        ) else emptyList()
        return (withYearAndCountry + withYear + withCountry + basic).random()
    }

    private fun extractText(result: Any?): String? {
        if (result == null) return null
        if (result is String) return result.takeIf { it.isNotBlank() }
        return try {
            val field = result.javaClass.getDeclaredField("contents")
            field.isAccessible = true
            field.get(result)?.toString()?.takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            Log.w(TAG, "extractText失敗: ${e.message}")
            null
        }
    }

    fun close() {
        engine?.close()
        engine = null
        isReady = false
    }

    private fun buildPrompt(track: TrackInfo, meta: MusicMeta?): String {
        val artistLine = buildString {
            append("アーティスト: ${track.artist}")
            val country = meta?.artistCountry?.let { countryName(it) }?.takeIf { it.isNotEmpty() }
            if (country != null) append("（${country}出身）")
        }
        val albumLine = buildString {
            append("アルバム: ${track.album}")
            if (meta?.releaseYear != null) append("（${meta.releaseYear}年リリース）")
        }
        val genreLine = if (meta?.tags?.isNotEmpty() == true) {
            meta.tags.take(3).joinToString("、")
        } else {
            track.genre
        }
        return """
            ラジオDJとして、次にかける曲を紹介してください。

            曲名: ${track.title}
            $artistLine
            $albumLine
            ジャンル: $genreLine
            人気度: ${track.popularity}/100

            ルール：
            - 日本語で1〜2文
            - 「次は」「続いては」「お次は」のいずれかでランダムに始める
            - 句点で終わる
            - アーティスト名・出身国・リリース年・ジャンルなど事実の情報を1〜2個だけ自然に盛り込む
            - 曲の内容・歌詞・感情・テーマについては想像で語らない

            良い例：
            - 「次は、アメリカ出身の Coldplay で、2008年リリースの Viva la Vida です。」
            - 「続いては、スウェーデン発のポップグループ ABBA で、Dancing Queen。」
            - 「お次は、オルタナティブロックの Radiohead で Creep です。」
            - 「次は Coldplay。アメリカ出身、2008年リリースの Viva la Vida をお届けします。」

            悪い例（やってはいけない）：
            - 「次は、切なさと希望が交錯する美しいバラードをお届けします。」← 曲内容の想像
            - 「次は、胸に響くメロディーが印象的な〜。」← 感情・雰囲気の想像
        """.trimIndent()
    }

    private fun countryName(code: String): String = when (code.uppercase()) {
        "US" -> "アメリカ"
        "GB" -> "イギリス"
        "JP" -> "日本"
        "SE" -> "スウェーデン"
        "AU" -> "オーストラリア"
        "CA" -> "カナダ"
        "DE" -> "ドイツ"
        "FR" -> "フランス"
        "IE" -> "アイルランド"
        "NO" -> "ノルウェー"
        "KR" -> "韓国"
        "NZ" -> "ニュージーランド"
        "IT" -> "イタリア"
        "ES" -> "スペイン"
        "NL" -> "オランダ"
        "DK" -> "デンマーク"
        "FI" -> "フィンランド"
        "BR" -> "ブラジル"
        "NG" -> "ナイジェリア"
        "JM" -> "ジャマイカ"
        "XW" -> ""
        else -> code
    }
}
