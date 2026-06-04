package io.pocketdj.app.llm

import android.content.Context
import android.util.Log
import io.pocketdj.app.BuildConfig
import io.pocketdj.app.music.MusicMeta
import io.pocketdj.app.radio.FreeTalkTheme
import io.pocketdj.app.spotify.TrackInfo
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val TAG = "TalkGeneratorService"
private const val MODEL_ASSET_PATH = "gemma4e2b.litertlm"
private const val COPY_BUFFER_SIZE = 256 * 1024  // 256 KB
private const val STATION_NAME = "無限ラジオ"

sealed interface ModelState {
    data object Idle : ModelState
    data class Downloading(val progress: Float) : ModelState  // 0.0..1.0
    data object Loading : ModelState   // エンジン初期化中（コピー後）
    data object Ready : ModelState
    data object Failed : ModelState
}

open class TalkGeneratorService(private val context: Context) {

    private val generationMutex = Mutex()
    private val initMutex = Mutex()
    private val pendingGenerations = ConcurrentHashMap<String, CompletableDeferred<String>>()

    private val _isReadyFlow = MutableStateFlow(false)
    val isReadyFlow: StateFlow<Boolean> = _isReadyFlow.asStateFlow()

    private val _modelStateFlow = MutableStateFlow<ModelState>(ModelState.Idle)
    val modelStateFlow: StateFlow<ModelState> = _modelStateFlow.asStateFlow()

    var isReady: Boolean = false
        private set(value) {
            field = value
            _isReadyFlow.value = value
        }

    private var engine: com.google.ai.edge.litertlm.Engine? = null

    suspend fun initialize() = withContext(Dispatchers.IO) {
        initMutex.withLock {
            val current = _modelStateFlow.value
            if (current is ModelState.Ready || current is ModelState.Downloading || current is ModelState.Loading) return@withLock
            try {
                val modelFile = resolveModelFile()
                if (modelFile == null) {
                    _modelStateFlow.value = ModelState.Failed
                    Log.e(TAG, "モデルファイルが見つかりません")
                    return@withLock
                }
                _modelStateFlow.value = ModelState.Loading
                val engineConfig = com.google.ai.edge.litertlm.EngineConfig(
                    modelPath = modelFile.absolutePath,
                    backend = com.google.ai.edge.litertlm.Backend.CPU()
                )
                engine = com.google.ai.edge.litertlm.Engine(engineConfig)
                engine?.initialize()
                isReady = true
                _modelStateFlow.value = ModelState.Ready
                Log.i(TAG, "LiteRT-LM エンジン初期化完了")
            } catch (e: Exception) {
                _modelStateFlow.value = ModelState.Failed
                Log.e(TAG, "LiteRT-LM エンジン初期化失敗: ${e.message}", e)
            }
        }
    }

    /**
     * モデルファイルの場所を優先順位で解決する。
     * 1. filesDir（通常運用・Play Asset Delivery 転送後）
     * 2. /data/local/tmp/（adb push デバッグ運用）
     * 3. assets（バンドル同梱の場合は filesDir へコピーして返す）
     */
    private fun resolveModelFile(): java.io.File? {
        // 1. filesDir
        val inFiles = java.io.File(context.filesDir, MODEL_ASSET_PATH)
        if (inFiles.exists()) {
            Log.i(TAG, "モデル: filesDir から使用")
            return inFiles
        }
        // 2. /data/local/tmp (adb push デバッグ) — in-place 参照
        val inTmp = java.io.File("/data/local/tmp", MODEL_ASSET_PATH)
        if (inTmp.exists()) {
            Log.i(TAG, "モデル: /data/local/tmp から直接参照（デバッグ）")
            return inTmp
        }
        // 3. assets → filesDir へコピー
        return runCatching {
            Log.i(TAG, "モデル: assets から filesDir へコピー中")
            copyWithProgress(inFiles)
            Log.i(TAG, "コピー完了")
            inFiles
        }.getOrElse { e ->
            Log.e(TAG, "assets からのコピー失敗: ${e.message}")
            null
        }
    }

    /** 失敗後のリトライ。ファイルが壊れている場合は削除して再コピーする。 */
    suspend fun retryInitialize() = withContext(Dispatchers.IO) {
        if (_modelStateFlow.value is ModelState.Downloading || _modelStateFlow.value is ModelState.Loading) return@withContext
        val modelFile = java.io.File(context.filesDir, MODEL_ASSET_PATH)
        if (modelFile.exists()) modelFile.delete()
        isReady = false
        _modelStateFlow.value = ModelState.Idle
        initialize()
    }

    private fun copyWithProgress(dest: java.io.File) {
        val totalBytes = runCatching {
            context.assets.openFd(MODEL_ASSET_PATH).use { it.length }
        }.getOrDefault(-1L)

        context.assets.open(MODEL_ASSET_PATH).use { input ->
            dest.outputStream().use { output ->
                val buf = ByteArray(COPY_BUFFER_SIZE)
                var copied = 0L
                var read = input.read(buf)
                while (read >= 0) {
                    output.write(buf, 0, read)
                    copied += read
                    if (totalBytes > 0) {
                        _modelStateFlow.value = ModelState.Downloading(copied.toFloat() / totalBytes)
                    }
                    read = input.read(buf)
                }
            }
        }
    }

    /**
     * 曲紹介トークを生成する。
     * [musicYearInfo] が非null（アニバーサリー対象）の場合:
     *   - LLM成功: 本文のみ返す（締め文章なし）→ PlaybackController 側で anniversary + tail を付与
     *   - フォールバック: 締め文章なしの短い専用テンプレートを返す
     * [musicYearInfo] が null（通常）の場合:
     *   - LLM成功: 本文 + appendDjTail()（従来通り）
     *   - フォールバック: 既存テンプレート（締め込み済み・変更なし）
     */
    /**
     * 同一キーへの並行呼び出しを1回の生成にまとめるシングルフライトラッパー。
     * スキップ連打時に同一曲を複数回LLM生成するバグ（Issue #46）を防ぐ。
     */
    suspend fun generateTalkDeduped(
        key: String,
        nextTrack: TrackInfo,
        meta: MusicMeta? = null,
        richContext: String? = null,
        musicYearInfo: io.pocketdj.app.radio.MusicYearInfo? = null,
    ): String {
        pendingGenerations[key]?.let { return it.await() }

        val deferred = CompletableDeferred<String>()
        val existing = pendingGenerations.putIfAbsent(key, deferred)
        if (existing != null) return existing.await()

        return try {
            val result = generateTalk(nextTrack, meta, richContext, musicYearInfo)
            deferred.complete(result)
            result
        } catch (e: Exception) {
            deferred.completeExceptionally(e)
            throw e
        } finally {
            pendingGenerations.remove(key, deferred)
        }
    }

    open suspend fun generateTalk(
        nextTrack: TrackInfo,
        meta: MusicMeta? = null,
        richContext: String? = null,
        musicYearInfo: io.pocketdj.app.radio.MusicYearInfo? = null,
    ): String = withContext(Dispatchers.Default) {
        generationMutex.withLock {
            val isAnniversary = musicYearInfo != null

            // richContext がない場合はLLMをスキップして定型文を返す
            if (richContext == null) {
                val fallback = if (isAnniversary) buildAnniversaryFallbackTalk(nextTrack, meta)
                               else buildFallbackTalk(nextTrack, meta)
                Log.d(TAG, "richContextなし: フォールバック使用: $fallback")
                return@withLock fallback
            }

            val currentEngine = engine
            if (!isReady || currentEngine == null) {
                val fallback = if (isAnniversary) buildAnniversaryFallbackTalk(nextTrack, meta)
                               else buildFallbackTalk(nextTrack, meta)
                Log.d(TAG, "LLM未準備: フォールバック使用: $fallback")
                return@withLock fallback
            }

            val conv = try {
                currentEngine.createConversation()
            } catch (e: Exception) {
                Log.w(TAG, "createConversation失敗: ${e.message} → フォールバック使用")
                return@withLock if (isAnniversary) buildAnniversaryFallbackTalk(nextTrack, meta)
                               else buildFallbackTalk(nextTrack, meta)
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
                // アニバーサリー時は締め文章なし（PlaybackController 側で付与）
                val talk = if (isAnniversary) llmText else appendDjTail(llmText)
                Log.d(TAG, "LLM生成完了: $talk")
                talk
            } else {
                Log.w(TAG, "LLM生成失敗: フォールバック使用")
                if (isAnniversary) buildAnniversaryFallbackTalk(nextTrack, meta)
                else buildFallbackTalk(nextTrack, meta)
            }
        }
    }

    /** アニバーサリー時専用の短い紹介テンプレート（締め文章なし）。PlaybackControllerが後付けする。
     *  このパスは releaseYear が必ず非 null（anniversaryInfoFor で保証済み）。
     */
    private fun buildAnniversaryFallbackTalk(track: TrackInfo, meta: MusicMeta? = null): String {
        val openers = listOf("次は", "続いては", "お次は", "次の曲は")
        val op = openers.random()
        val releaseYear = meta?.releaseYear ?: track.releaseYear ?: return "$op、${track.artist} の、${track.title}。"
        return listOf(
            "$op、${releaseYear}年の ${track.artist}、${track.title}。",
            "$op、${track.artist}、${track.title}。${releaseYear}年のこの曲、",
        ).random()
    }

    private fun buildFallbackTalk(track: TrackInfo, meta: MusicMeta? = null): String {
        val openers = listOf(
            "次は",
            "続いては",
            "お次は",
            "次の曲は",
            "続いての曲は",
        )
        val op = openers.random()
        val basic = listOf(
            "$op、${track.artist} の、${track.title} をお届けします。",
            "$op、${track.artist} で、${track.title} をどうぞ。",
            "$op、${track.artist}、${track.title} をおおくりします。",
        )
        val withAlbumType = when (track.albumType) {
            "album" -> listOf(
                "$op、${track.artist} のアルバム『${track.album}』より、${track.title} をお届けします。",
                "$op、${track.artist} のアルバム『${track.album}』から、${track.title} をどうぞ。",
            )
            "single" -> listOf(
                "$op、${track.artist} のシングル、${track.title} をお届けします。",
                "$op、${track.artist} のシングル、${track.title} をどうぞ。",
            )
            else -> emptyList()
        }
        val releaseYear = meta?.releaseYear
        val withYear = if (releaseYear != null) listOf(
            "$op、${releaseYear}年リリース、${track.artist} の、${track.title} をお届けします。",
            "$op、${track.artist} の、${track.title}、${releaseYear}年の一曲をどうぞ。",
        ) else emptyList()
        val withYearAndAlbumType = if (releaseYear != null) when (track.albumType) {
            "album" -> listOf("$op、${releaseYear}年リリース、${track.artist} のアルバム『${track.album}』より、${track.title} をお届けします。")
            "single" -> listOf("$op、${releaseYear}年リリース、${track.artist} のシングル、${track.title} をどうぞ。")
            else -> emptyList()
        } else emptyList()
        val recentLabel = recentReleaseLabel(track.releaseDate)
        val withRecentRelease = if (recentLabel != null) listOf(
            "$op、${recentLabel}リリース、${track.artist} の、${track.title} をお届けします。",
            "$op、${track.artist} の、${track.title}、${recentLabel}のニューリリースです。どうぞ。",
            "$op、${track.artist} で、${track.title}、${recentLabel}にリリースされた曲をおおくりします。",
        ) else emptyList()
        // 最近のリリースは月レベルで優先紹介（必須ではない）
        return if (withRecentRelease.isNotEmpty()) {
            (withRecentRelease + withYearAndAlbumType + withAlbumType + basic).random()
        } else {
            (withYearAndAlbumType + withYear + withAlbumType + basic).random()
        }
    }

    private fun recentReleaseLabel(releaseDate: String?): String? {
        if (releaseDate == null) return null
        val parts = releaseDate.split("-")
        val year = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val month = parts.getOrNull(1)?.toIntOrNull()
        val today = java.time.LocalDate.now()
        val isRecent = if (month != null) {
            val day = parts.getOrNull(2)?.toIntOrNull() ?: 1
            val releaseLocalDate = runCatching { java.time.LocalDate.of(year, month, day) }.getOrNull() ?: return null
            year == today.year || !releaseLocalDate.isBefore(today.minusMonths(6))
        } else {
            year == today.year
        }
        if (!isRecent) return null
        return if (month != null) "${year}年${month}月" else "${year}年"
    }

    internal fun appendDjTail(text: String): String = text + randomDjTail()

    internal fun randomDjTail(): String = listOf(
        "それではお聞きください。",
        "どうぞお聞きください。",
        "どうぞ。",
    ).random()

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

    // ── FreeTalk ─────────────────────────────────────────────────────

    data class FreeTalkContext(
        val weekday: String,
        val month: Int,
        val day: Int,
        val season: String,
        val hour: Int,
        val recentArtists: List<String>,
        val recentGenres: List<String> = emptyList(),
        val selectedTheme: io.pocketdj.app.radio.FreeTalkTheme,
        val selectedAngle: String? = null,
        val material: String? = null,          // 外部素材（天気・Wikipedia・iTunes等）
        val artistContext: String? = null,
        val artistName: String? = null,
        val mentionDate: Boolean = true,
        val recentTalkSnippets: List<String> = emptyList(),
    )

    data class FreeTalkResult(
        val theme: String,
        val angle: String? = null,
        val text: String,
        val mentionedDate: Boolean = false,
    )

    suspend fun generateFreeTalk(ctx: FreeTalkContext): FreeTalkResult =
        withContext(Dispatchers.Default) {
            generationMutex.withLock {
                val currentEngine = engine
                if (!isReady || currentEngine == null) {
                    Log.d(TAG, "FreeTalk: LLM未準備 → フォールバック")
                    return@withLock buildFreeTalkFallback(ctx)
                }

                val conv = try {
                    currentEngine.createConversation()
                } catch (e: Exception) {
                    Log.w(TAG, "FreeTalk: createConversation失敗 → フォールバック: ${e.message}")
                    return@withLock buildFreeTalkFallback(ctx)
                }

                val prompt = buildFreeTalkPrompt(ctx)
                Log.d(TAG, "FreeTalk プロンプト: $prompt")
                val result = try {
                    conv.sendMessage(prompt)
                } finally {
                    runCatching { conv.close() }
                }
                val raw = extractText(result)
                if (raw != null) {
                    parseFreeTalkResult(raw, ctx).also {
                        Log.d(TAG, "FreeTalk生成完了: theme=${it.theme}, angle=${it.angle}")
                        Log.d(TAG, "FreeTalk本文: ${it.text}")
                        // if (BuildConfig.DEBUG) saveFreeTalkLog(prompt, it.text, it.theme, it.angle)
                    }
                } else {
                    Log.w(TAG, "FreeTalk: LLM出力なし → フォールバック")
                    buildFreeTalkFallback(ctx).also {
                        // if (BuildConfig.DEBUG) saveFreeTalkLog(prompt, "[FALLBACK] ${it.text}", it.theme, it.angle)
                    }
                }
            }
        }

    private fun buildFreeTalkPrompt(ctx: FreeTalkContext): String = when {
        ctx.selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.ANNIVERSARY && ctx.material != null ->
            buildAnniversaryPrompt(ctx)
        ctx.selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.MUSIC_RADIO && ctx.material != null ->
            buildMusicRadioPrompt(ctx)
        else -> buildDefaultFreeTalkPrompt(ctx)
    }

    private fun buildAnniversaryPrompt(ctx: FreeTalkContext): String {
        val dedupeRules = ctx.recentTalkSnippets.take(3)
            .joinToString("") { "\n- 「$it」で始めてはいけない" }
        return """
あなたは「$STATION_NAME」のFMラジオDJです。自然な口語体で「今日はなんの日」コーナーのフリートークをしてください。

今日は${ctx.weekday}曜日、${ctx.month}月${ctx.day}日（${ctx.season}）、${ctx.hour}時ごろです。

テーマ：今日はなんの日

【話の構成（必ずこの順で）】
1. 「今日は${ctx.month}月${ctx.day}日、〜の日や〜の日なんかがある日なんですよ」のように、
   日付と記念日を一緒に会話調でサラッと2〜4個列挙する
2. 「この中で気になったのが〜」と1つをピックアップして紹介する
3. そこから感想・連想・関連知識に自然に広げる

【今日の記念日・できごと】
${ctx.material}

【絶対に守るルール】
- 「すごく」「なんだか」はこのトーク内で一度も使ってはいけない
- 「〜んですよね」「〜かもしれません」を文末で連続して使わない（同じ語尾は2回以上連続禁止）
- 「BGMにしながら」「音楽をBGMに」等の表現は使わない（リスナーはすでに音楽を聴いている）
- 「はい、承知しました」「〜始めますね」等の前置き文を書かない
- 「（BGM…）」「---」等の舞台指示・記号・区切り文字を書かない
- 「さて、今日のテーマは〜」から始めない
- 「〜という日があります」「例えば〜があります」の語法は使わない
- 「海外の記念日は〜」等、記念日の選択理由を口にしない
- 書き出しは毎回変える。曜日・時刻・天気の情景描写から始めない$dedupeRules

【その他のルール】
- 400〜500文字で書く、段落分けせず1つながりの文章で
- 読点多め、TTS読み上げで自然な文体
- 感情を直接言語化する表現を自然に1つ入れる（「思わず〜」「ちょっと〜した気がして」等）
- 「皆さんいかがお過ごしですか」「ゆっくり流れていきましょう」等の定型句は使わない
- 【今日の記念日・できごと】に日本と海外の記念日が混在する場合、日本の記念日・年中行事を優先して取り上げる
- 記念日・できごとの内容は作り話・憶測禁止、事実をそのまま伝える

良い例：「今日は5月28日、花火の日にゴルフ記念日、業平忌なんかがある日なんですよ。この中で気になったのが花火の日で、1733年のこの日に隅田川で川開きの打ち上げ花火が行われたのが、日本の花火大会の起源とされているんですね。5月末に花火の起源があったとは意外で、思わずその夜の景色を想像してしまいました。」
悪い例①：「はい、承知いたしました。Pocket DJの時間ですよ。（BGM：軽快な曲がフェードイン）」
悪い例②：「今日の記念日についてご説明します。○○の日は○○年に○○によって制定されました。」
悪い例③：「さて、今日のテーマは「今日はなんの日」です。例えば、日本には業平忌という日があります。」
        """.trimIndent()
    }

    private fun buildMusicRadioPrompt(ctx: FreeTalkContext): String {
        val dedupeRules = ctx.recentTalkSnippets.take(3)
            .joinToString("") { "\n- 「$it」で始めてはいけない" }
        val step3 = if (ctx.selectedAngle != null)
            "3. チャートの中から気になる1曲かアーティストを選び、「${ctx.selectedAngle}」という切り口でトークを広げる"
        else
            "3. ランキングの中で気になる曲・アーティスト・傾向を1つ選んで、軽くトークを広げる"
        return """
あなたは「$STATION_NAME」のFMラジオDJです。自然な口語体でApple Musicランキング紹介のフリートークをしてください。

今日は${ctx.weekday}曜日、${ctx.month}月${ctx.day}日（${ctx.season}）、${ctx.hour}時ごろです。

テーマ：Apple Musicランキング紹介

【話の構成（必ずこの順で）】
1. 今日の日付（${ctx.month}月${ctx.day}日）を自然な形で伝える
2. 下記【チャート情報】のランキングを1位から順にすべて紹介する
$step3

【チャート情報】
${ctx.material}

【絶対に守るルール】
- 「すごく」「なんだか」はこのトーク内で一度も使ってはいけない
- 「〜んですよね」「〜かもしれません」を文末で連続して使わない（同じ語尾は2回以上連続禁止）
- 「BGMにしながら」「音楽をBGMに」等の表現は使わない（リスナーはすでに音楽を聴いている）
- 「はい、承知しました」「〜始めますね」等の前置き文を書かない
- 「（BGM…）」「---」等の舞台指示・記号・区切り文字を書かない
- 書き出しは毎回変える。曜日・時刻・天気の情景描写から始めない$dedupeRules

【その他のルール】
- 400〜500文字で書く、段落分けせず1つながりの文章で
- 読点多め、TTS読み上げで自然な文体
- 感情を直接言語化する表現を自然に1つ入れる（「思わず〜」「ちょっと〜した気がして」等）
- 「皆さんいかがお過ごしですか」「ゆっくり流れていきましょう」等の定型句は使わない
- 曲名・アーティスト名は【チャート情報】の通りに正確に使う
- チャート情報にない事実は付け加えない

良い例：「今日は○月○日、今週の日本Apple Musicチャートを見ていきましょう。1位は○○で○○、2位が○○の○○、3位は○○で○○、4位が○○の○○、5位は○○で○○となっています。この中で気になったのは1位の○○で、最近こういうサウンドが増えてきた気がして、ちょっとおもしろいなと思ったんですよね。」
悪い例①：「はい、承知いたしました。ランキング紹介を始めますね。」
悪い例②：「今週も素晴らしい曲が並んでいますね！感動的なラインナップです！」
        """.trimIndent()
    }

    private fun buildDefaultFreeTalkPrompt(ctx: FreeTalkContext): String {
        val hasMaterial = ctx.material != null ||
            (ctx.selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.ARTIST && ctx.artistContext != null) ||
            (ctx.selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.MUSIC_MEMORY && ctx.artistContext != null) ||
            (ctx.selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.GENRE && ctx.recentGenres.isNotEmpty()) ||
            (ctx.selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.PLAYLIST_CURATION &&
                (ctx.recentArtists.isNotEmpty() || ctx.recentGenres.isNotEmpty()))
        val charTarget = if (hasMaterial) "400〜500文字" else "150〜200文字"

        val dateLine = if (ctx.mentionDate) {
            "今日は${ctx.weekday}曜日、${ctx.month}月${ctx.day}日（${ctx.season}）、${ctx.hour}時ごろです。"
        } else {
            "今は${ctx.weekday}曜日（${ctx.season}）、${ctx.hour}時ごろです。"
        }

        val themeSection = buildString {
            append("テーマ：${ctx.selectedTheme.label}")
            ctx.selectedAngle?.let {
                append("\n切り口（主題）：$it　← この切り口を中心に話す")
            }
        }

        // 切り口がある場合、ラジオDJ定石の3段構成ガイドを付ける
        val flowGuide = if (ctx.selectedAngle != null) {
            "\n\n【話の流れ（参考）】\n切り口を入り口として、自分が実際に経験した具体的な場面・行動に展開し、自然な感想や余韻で着地する\n（きっかけ1〜2文 → 経験した行動・場面・感情3〜5文 → 感想・余韻1〜2文）"
        } else ""

        // WEATHER_MOOD は気圧・天気を主題にする、SOLAR_TERMS は節気を主題にする
        val materialLabel = when {
            ctx.selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.WEATHER_MOOD ->
                "今日の天気・気圧情報（気圧や天気が体調・気分に与える影響を中心に語ること）"
            ctx.selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.SOLAR_TERMS ->
                "今日の節気情報（節気の意味や季節の変わり目の感覚を中心に語ること）"
            ctx.selectedAngle != null && ctx.material != null ->
                "背景情報（話の雰囲気・きっかけとして1つ以上自然に触れること。主題は切り口）"
            else ->
                "素材（必ず1つ以上取り上げること）"
        }

        val materialSection = buildString {
            ctx.material?.let { append("\n【$materialLabel】\n$it") }
            if (ctx.selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.ARTIST && ctx.artistContext != null) {
                append("\n\n【アーティスト参考情報】\n${ctx.artistContext}")
                val nameRule = if (ctx.artistName != null) "アーティスト名「${ctx.artistName}」をトーク内で必ず1回以上明記すること。" else ""
                append("\nルール（アーティストテーマ）：${nameRule}参考情報の客観的な事実（デビュー年・出身・代表作等）を1〜2点盛り込む。アーティストに関する客観的な事実は参考情報の範囲内のみ使うこと。ただし「自分がいつ聴いた」「その時どう感じた」等のDJ自身の体験・感情はフィクションで構わない。")
            }
            if (ctx.selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.GENRE && ctx.recentGenres.isNotEmpty()) {
                append("\n\n【最近かかった曲のジャンル・タグ】\n${ctx.recentGenres.joinToString("、")}")
                append("\nルール（ジャンルテーマ）：上記タグに含まれるジャンルを具体的に取り上げる。ジャンルの特徴や歴史など客観的な情報を盛り込む。DJ自身がそのジャンルを聴き始めたきっかけ・体験・感情はフィクションで構わない。")
            }
            if (ctx.selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.PLAYLIST_CURATION) {
                if (ctx.recentArtists.isNotEmpty()) {
                    append("\n\n【最近かかったアーティスト】\n${ctx.recentArtists.take(5).joinToString("、")}")
                }
                if (ctx.recentGenres.isNotEmpty()) {
                    append("\n【最近かかったジャンル・タグ】\n${ctx.recentGenres.take(5).joinToString("、")}")
                }
                append("\nルール（選曲テーマ）：上記のアーティストやジャンルを「選んだ理由・流れ・気分との関係」の文脈で自然に使ってよい。曲紹介にならないよう選曲行動・感覚の話として語る。")
            }
            if (ctx.selectedTheme == io.pocketdj.app.radio.FreeTalkTheme.MUSIC_MEMORY && ctx.artistContext != null) {
                append("\n\n【アーティスト参考情報】\n${ctx.artistContext}")
                val nameRule = if (ctx.artistName != null) "アーティスト名「${ctx.artistName}」をトーク内で必ず1回以上明記すること。" else ""
                append("\nルール（音楽と記憶テーマ）：${nameRule}デビュー年・代表作など参考情報の客観的な事実を1点だけ使い、それを「自分の記憶・当時の感情・時間の流れ」との接点として語る。アーティスト紹介にならず、聴いていた頃の自分の体験や感情を中心に展開する。アーティストに関する客観的な事実は参考情報の範囲内のみ使うこと。DJ自身の体験・記憶・感情はフィクションで構わない。")
            }
        }

        // ARTIST / MUSIC_RADIO / MUSIC_MEMORY / PLAYLIST_CURATION はアーティスト名・曲名を素材として使うため除外
        val noArtistRule = when (ctx.selectedTheme) {
            io.pocketdj.app.radio.FreeTalkTheme.ARTIST,
            io.pocketdj.app.radio.FreeTalkTheme.MUSIC_RADIO,
            io.pocketdj.app.radio.FreeTalkTheme.MUSIC_MEMORY,
            io.pocketdj.app.radio.FreeTalkTheme.PLAYLIST_CURATION -> ""
            else -> "\n- 特定のアーティスト名・曲名は使わない（曲紹介と内容が重複するため）"
        }
        val noDateRule = if (!ctx.mentionDate) "\n- 今日の日付（○月○日）はトークの中で言わない" else ""
        val dedupeRules = ctx.recentTalkSnippets.take(3)
            .joinToString("") { "\n- 「$it」で始めてはいけない" }
        val openingVarietyRule =
            "\n- 書き出しは毎回変える。曜日・時刻・天気の情景描写から始めない（「水曜日の〜」「午後の〜」「今日は〜天気で〜」のような書き出し禁止）"
        val experienceRule =
            "\n- ポエムにしない。情景の「絵」を描くより「自分が○○した」という行動・場面から入ること" +
            "\n- 「〜したとき」「〜してたら」等、経験した出来事として語る（リスナーが「あるある」と思える日常の解像度で）"

        return """
あなたは「$STATION_NAME」のFMラジオDJです。自然な口語体でフリートークをしてください。

$dateLine
$themeSection$flowGuide$materialSection

【絶対に守るルール】
- 「すごく」「なんだか」はこのトーク内で一度も使ってはいけない
- 「〜んですよね」「〜かもしれません」を文末で連続して使わない（同じ語尾は2回以上連続禁止）
- 「BGMにしながら」「音楽をBGMに」等の表現は使わない（リスナーはすでに音楽を聴いている）
- 「はい、承知しました」「〜始めますね」等の前置き文を書かない
- 「（BGM…）」「---」等の舞台指示・記号・区切り文字を書かない$openingVarietyRule$experienceRule$dedupeRules

【その他のルール】
- $charTarget で書く、段落分けせず1つながりの文章で
- 読点多め、TTS読み上げで自然な文体
- 具体的な事実・数字・固有名詞を必ず1つ入れる
- 感情を直接言語化する表現を自然に1つ入れる（「思わず〜」「ちょっと〜した気がして」等）
- 感想・絶賛表現（「素敵」「感動的」「すごくないですか」等）は使わない
- 「皆さんいかがお過ごしですか」「ゆっくり流れていきましょう」等の定型句は使わない
- 時間帯に合った挨拶か、挨拶なしで本題から入る（9時なら「こんにちは」。夜に「こんばんは」は使わない）$noArtistRule$noDateRule

良い例：「去年の梅雨くらいから毎朝ストレッチをやろうと決めたんですよ。最初の1週間はちゃんとできてたんですけど、気づいたら3日坊主になってて、また今年も同じパターンで始めてるんですよね。なんか、毎回「今度こそ」って思うんですけど、それでまた始められる自分って、悪くないかなとも思ってるんですよ。」
悪い例①：「はい、承知いたしました。Pocket DJの時間ですよ。（BGM：軽快な曲がフェードイン）」
悪い例②：「皆さんいかがお過ごしでしょうか。今日もいい音楽とともにゆっくり流れていきましょう。」
悪い例③：「この静かな雨音をBGMにしながら、今日の気分を整理してみようと思います。」
悪い例④：「帰り道に、空がオレンジから赤に変わっていく瞬間って、なぜかいつもより少し足を止めたくなるんですよ。」（情景描写でポエム化した例）
        """.trimIndent()
    }

    private fun parseFreeTalkResult(raw: String, ctx: FreeTalkContext): FreeTalkResult {
        val text = raw.trim().ifBlank { buildFreeTalkFallback(ctx).text }
        return FreeTalkResult(
            theme = ctx.selectedTheme.name,
            angle = ctx.selectedAngle,
            text = postprocessFreeTalkText(text),
            mentionedDate = ctx.mentionDate,
        )
    }

    // Gemma 2B はネガティブ制約を守れないため、生成後に後処理する
    private fun postprocessFreeTalkText(text: String): String {
        var result = text
            .replace("なんだか", "どこか")
            .replace("すごく", "とても")
        // 禁止書き出し（曜日＋情景描写の1文目）を除去する
        val firstDot = result.indexOf('。')
        if (firstDot > 0) {
            val firstSentence = result.substring(0, firstDot)
            if (firstSentence.contains(Regex("[日月火水木金土]曜日"))) {
                result = result.substring(firstDot + 1).trimStart()
            }
        }
        // 降水量・mmの幻覚（Gemma 2B が小雨等から 0.1mm を生成する）を除去
        result = result
            .replace(Regex("降水量[^\n。、]{0,30}"), "")
            .replace(Regex("\\d+(?:\\.\\d+)?\\s?mm[^以]"), "")
        return result
    }

    // フリートークログ出力は一時的に無効化（呼び出し元も合わせてコメントアウト）
    // private fun saveFreeTalkLog(prompt: String, generatedText: String, theme: String? = null, angle: String? = null) {
    //     try {
    //         val dir = File(context.getExternalFilesDir(null), "freetalk_logs")
    //         dir.mkdirs()
    //         val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.JAPAN).format(Date())
    //         File(dir, "freetalk_$ts.txt").writeText(buildString {
    //             appendLine("=== META ===")
    //             appendLine("version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) @${BuildConfig.GIT_HASH}")
    //             if (theme != null) appendLine("theme: $theme")
    //             if (angle != null) appendLine("angle: $angle")
    //             appendLine()
    //             appendLine("=== PROMPT ===")
    //             appendLine(prompt)
    //             appendLine()
    //             appendLine("=== GENERATED ===")
    //             appendLine(generatedText)
    //         })
    //         Log.d(TAG, "FreeTalkログ保存: ${dir.absolutePath}/freetalk_$ts.txt")
    //     } catch (e: Exception) {
    //         Log.w(TAG, "FreeTalkログ保存失敗: ${e.message}")
    //     }
    // }

    private fun buildFreeTalkFallback(ctx: FreeTalkContext): FreeTalkResult {
        val theme = ctx.selectedTheme.name
        val textsWithDate = listOf(
            "はい、今は${ctx.month}月${ctx.day}日、${ctx.weekday}曜日です。${ctx.season}の季節、皆さんはいかがお過ごしでしょうか。今日もいい音楽とともに、ゆっくり流れていきましょう。どうぞ引き続きお楽しみください。",
        )
        val textsWithoutDate = listOf(
            "こんにちは、${ctx.weekday}曜日の${ctx.hour}時です。${ctx.season}らしい一日、音楽と一緒にお過ごしください。引き続き音楽をどうぞ。",
            "ただいまの時刻、${ctx.hour}時ごろです。${ctx.weekday}曜日の今日、いかがお過ごしですか。音楽と一緒に、ちょっとひと息ついてみてください。それでは次の曲もどうぞ。",
        )
        val texts = if (ctx.mentionDate) textsWithDate + textsWithoutDate else textsWithoutDate
        return FreeTalkResult(theme = theme, angle = ctx.selectedAngle, text = texts.random(), mentionedDate = ctx.mentionDate)
    }

    suspend fun generateNewsBulletin(headlines: List<String>): List<String> =
        withContext(Dispatchers.Default) {
            generationMutex.withLock {
                val currentEngine = engine
                if (!isReady || currentEngine == null) {
                    return@withLock applyNewsPrefix(headlines)
                }
                val prompt = buildString {
                    appendLine("以下のニュース見出し${headlines.size}件を、それぞれNHKアナウンサー調の丁寧な1文に変換してください。")
                    appendLine("各見出しを1行で出力してください（改行区切り）。")
                    appendLine("番号・前後の挨拶は不要。各行はニュース本文のみ。")
                    appendLine("【スタイルルール】")
                    appendLine("- 語尾は「〜しています」「〜されました」「〜となっています」「〜する見通しです」「〜の見込みです」等の丁寧語を使う")
                    appendLine("- 「〜している」「〜した」「〜する」等の普通形で終わらせない")
                    appendLine("- 感情・感想表現は使わず、客観的な事実のみ伝える")
                    appendLine()
                    headlines.forEachIndexed { i, title -> appendLine("${i + 1}. $title") }
                }
                val conv = try {
                    currentEngine.createConversation()
                } catch (e: Exception) {
                    return@withLock applyNewsPrefix(headlines)
                }
                val raw = try {
                    val result = conv.sendMessage(prompt)
                    extractText(result)
                } finally {
                    runCatching { conv.close() }
                }
                val lines = raw?.trim()
                    ?.lines()
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?.take(headlines.size)
                    ?: emptyList()
                if (lines.size == headlines.size) applyNewsPrefix(lines)
                else applyNewsPrefix(headlines)
            }
        }

    private fun applyNewsPrefix(items: List<String>): List<String> =
        items.mapIndexed { i, text ->
            when (i) {
                0              -> "1件目。$text"
                items.size - 1 -> "最後に、$text"
                else           -> "続いて、$text"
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
            「$STATION_NAME」のラジオDJとして、次の曲を1〜2文で自然に紹介してください。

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
