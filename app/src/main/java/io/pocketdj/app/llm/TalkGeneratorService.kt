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

    suspend fun generateTalk(
        nextTrack: TrackInfo,
        meta: MusicMeta? = null,
        richContext: String? = null,
    ): String = withContext(Dispatchers.Default) {
        generationMutex.withLock {
            // richContext がない場合はLLMをスキップして定型文を返す
            if (richContext == null) {
                val fallback = buildFallbackTalk(nextTrack, meta)
                Log.d(TAG, "richContextなし: フォールバック使用: $fallback")
                return@withLock fallback
            }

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

            val prompt = buildPrompt(nextTrack, meta, richContext)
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

    private fun buildPrompt(track: TrackInfo, meta: MusicMeta?, richContext: String): String {
        val artistLine = buildString {
            append("アーティスト: ${track.artist}")
            val country = meta?.artistCountry?.let { countryName(it) }?.takeIf { it.isNotEmpty() }
            if (country != null) append("（${country}出身）")
        }
        return """
            ラジオDJとして、次の曲を1〜2文で自然に紹介してください。

            曲名: ${track.title}
            $artistLine

            【参考情報】
            $richContext

            ルール：
            - 「次は」「続いては」「お次は」のいずれかでランダムに始める
            - 必ず句点（。）で終わる
            - 参考情報の客観的な事実を1つだけ盛り込み、1文で完結させる
            - 曲名・アーティスト名を必ず含める（アーティスト名に「さん」「氏」等の敬称は付けない）
            - 感想・評価・主観的な表現は一切使わない（「素敵な」「魅力」「心に響く」「中毒性」等は禁止）
            - 参考情報にない内容は絶対に書かない
            - 参考情報が日本語以外の場合は内容を日本語に翻訳して使用すること

            【事実の選び方・優先順位】
            以下の順で参考情報に含まれる事実を1つ選ぶこと：
            1. タイアップ情報（ドラマ・映画・CMの主題歌・挿入歌・テーマ曲）
            2. 制作エピソード（制作背景・ユニークな制作過程・場所）
            3. 著名なコラボレーター（プロデューサー・参加アーティスト）
            4. リリース情報（1〜3が参考情報にない場合のみ使用）

            例：「次は、TBS系ドラマ『アンナチュラル』の主題歌として話題になった、米津玄師の Lemon です。」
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
