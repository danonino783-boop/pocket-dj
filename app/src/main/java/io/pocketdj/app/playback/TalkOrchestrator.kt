package io.pocketdj.app.playback

import android.util.Log
import io.pocketdj.app.llm.PersistentTalkCache
import io.pocketdj.app.llm.TalkCache
import io.pocketdj.app.llm.TalkGeneratorService
import io.pocketdj.app.llm.WikipediaArtistCache
import io.pocketdj.app.llm.WikipediaClient
import io.pocketdj.app.llm.WikipediaDayCache
import io.pocketdj.app.llm.WikipediaTrackCache
import io.pocketdj.app.music.MusicMetaClient
import io.pocketdj.app.radio.MusicYearRepository
import io.pocketdj.app.radio.RadioSettingsStore
import io.pocketdj.app.spotify.SpotifyService
import io.pocketdj.app.spotify.TrackInfo
import java.util.Calendar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "TalkOrchestrator"
private const val META_FETCH_TIMEOUT_MS = 8_000L
private const val WIKI_FETCH_TIMEOUT_MS = 5_000L
private const val MAX_RECENT_ARTISTS = 5
private const val PREFETCH_BACKGROUND_COUNT = 2

/**
 * 曲紹介トークの先読み生成・キャッシュ管理を担う。
 *
 * 責務:
 * - TalkCache (L1) および PersistentTalkCache (L2) の管理
 * - キューに基づくトーク先読み生成 (1曲目必須 + 2〜3曲目バックグラウンド)
 * - LLM未準備時のフォールバック生成と、LLM起動後の再生成
 * - WikipediaArtistCache のバックグラウンド先読み
 * - FreeTalk 生成に必要なコンテキスト (recentArtists / recentTags / Wikipedia) の提供
 */
@Singleton
class TalkOrchestrator @Inject constructor(
    private val spotifyService: SpotifyService,
    private val talkGeneratorService: TalkGeneratorService,
    private val musicMetaClient: MusicMetaClient,
    private val wikipediaClient: WikipediaClient,
    private val persistentTalkCache: PersistentTalkCache,
    private val radioSettingsStore: RadioSettingsStore,
    private val musicYearRepository: MusicYearRepository,
    private val wikipediaTrackCache: WikipediaTrackCache,
    private val wikipediaArtistCache: WikipediaArtistCache,
    private val wikipediaDayCache: WikipediaDayCache,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val talkCache = TalkCache()
    private var prefetchJob: Job? = null

    /** LLM未準備時にフォールバックを格納したキャッシュキーの集合（起動後再生成対象） */
    private val fallbackKeys = mutableSetOf<String>()

    /** Web API キューから取得した uri -> releaseYear のマップ。App Remote には含まれないため補完用 */
    private val trackYearMap = mutableMapOf<String, Int>()

    private val _recentArtists = ArrayDeque<String>()

    /** 直近最大5曲のアーティスト名。FreeTalk 素材選択に使用 */
    val recentArtists: List<String> get() = _recentArtists.toList()

    /** 直近曲の MusicBrainz タグ（重複排除）。FreeTalk 素材選択に使用 */
    val recentTags = LinkedHashSet<String>()

    /** 直前のARTISTトークで使ったアーティスト名（短時間被り防止用）。FreeTalk 生成時に参照・更新する */
    var lastUsedArtistForTalk: String? = null

    // ── Flows ─────────────────────────────────────────────────────────────────

    private val _talkFlow = MutableSharedFlow<Pair<TrackInfo?, String>>(replay = 0, extraBufferCapacity = 4)

    /** 先読み生成完了時に (nextTrack, talk) を emit するフロー */
    val talkFlow: SharedFlow<Pair<TrackInfo?, String>> = _talkFlow.asSharedFlow()

    /** トークがキャッシュされているトラックのキー集合 */
    val cachedTrackKeysFlow: StateFlow<Set<String>> = talkCache.keysFlow

    // ── キー・周年情報 ────────────────────────────────────────────────────────

    fun keyOf(track: TrackInfo): String =
        track.uri.takeIf { it.isNotBlank() } ?: "${track.title}::${track.artist}"

    fun trackYearFor(uri: String): Int? = trackYearMap[uri]

    fun anniversaryInfoFor(releaseYear: Int?): io.pocketdj.app.radio.MusicYearInfo? {
        if (releaseYear == null) return null
        if (!radioSettingsStore.settings.radioFeaturesEnabled) return null
        if (!radioSettingsStore.settings.anniversaryTalkEnabled) return null
        val elapsed = Calendar.getInstance().get(Calendar.YEAR) - releaseYear
        if (elapsed <= 0 || elapsed % 5 != 0) return null
        return musicYearRepository.get(releaseYear)
    }

    // ── キャッシュアクセス ────────────────────────────────────────────────────

    /**
     * L1→L2 の順でトークを検索して返し、L1 から削除する。
     * キャッシュミス時は null。
     */
    suspend fun getAndRemoveTalk(track: TrackInfo): String? {
        val l1 = talkCache.get(track)
        if (l1 != null) {
            talkCache.remove(track)
            return l1
        }
        return persistentTalkCache.get(keyOf(track))?.also {
            Log.d(TAG, "永続キャッシュヒット: ${track.title}")
        }
    }

    /** キャッシュを消費せず覗き見る（L1→L2）。再生前の UI 表示用 */
    suspend fun peekCachedTalk(uri: String, title: String, artist: String): String? {
        val key = uri.takeIf { it.isNotBlank() } ?: "$title::$artist"
        return talkCache.getByKey(key) ?: persistentTalkCache.get(key)
    }

    // ── Wikipedia ファサード（FreeTalk 生成から使用）─────────────────────────

    suspend fun getArtistContext(name: String): String? = wikipediaArtistCache.get(name)
    suspend fun getAllCachedArtistNames(): List<String> = wikipediaArtistCache.getAllArtistNames()
    suspend fun putArtistContext(name: String, ctx: String) { wikipediaArtistCache.put(name, ctx) }
    suspend fun fetchArtistContextFromWiki(name: String): String? =
        withTimeoutOrNull(WIKI_FETCH_TIMEOUT_MS) { wikipediaClient.fetchArtistContext(name) }

    suspend fun getDayArticle(month: Int, day: Int): String? = wikipediaDayCache.get(month, day)
    suspend fun putDayArticle(month: Int, day: Int, ctx: String) { wikipediaDayCache.put(month, day, ctx) }
    suspend fun fetchDayArticleFromWiki(month: Int, day: Int): String? =
        withTimeoutOrNull(WIKI_FETCH_TIMEOUT_MS) { wikipediaClient.fetchDayArticle(month, day) }

    // ── パイプライン ──────────────────────────────────────────────────────────

    /**
     * LLM起動完了を待ち、フォールバックとしてキャッシュされたトークを再生成する。
     * start() から launch {} で呼ぶこと。
     */
    fun startLlmReadyWatcher() {
        scope.launch { onLlmReady() }
    }

    private suspend fun onLlmReady() {
        talkGeneratorService.isReadyFlow.filter { it }.first()
        if (fallbackKeys.isEmpty()) {
            Log.d(TAG, "LLM起動完了: フォールバックなし")
            return
        }
        Log.d(TAG, "LLM起動完了: フォールバック${fallbackKeys.size}件を再生成")
        val keysToRegen = fallbackKeys.toSet()
        fallbackKeys.clear()

        val queue = try {
            spotifyService.getQueue()
        } catch (e: Exception) {
            Log.w(TAG, "LLM起動後キュー取得失敗: ${e.message}")
            return
        }
        for (track in queue) {
            if (!currentCoroutineContext().isActive) break
            val key = keyOf(track)
            if (key !in keysToRegen) continue
            if (talkCache.getByKey(key) == null) continue
            talkCache.remove(track)
            Log.d(TAG, "フォールバック再生成: ${track.title}")
            val meta = withTimeoutOrNull(META_FETCH_TIMEOUT_MS) {
                musicMetaClient.fetch(track.title, track.artist, track.releaseYear)
            }
            val richContext = wikipediaTrackCache.get(track.title, track.artist)
                ?: withTimeoutOrNull(WIKI_FETCH_TIMEOUT_MS) {
                    wikipediaClient.fetchTrackContext(
                        title = track.title,
                        artist = track.artist,
                        artistJaName = meta?.artistJaName,
                        country = meta?.artistCountry,
                    )
                }?.also { wikipediaTrackCache.put(track.title, track.artist, it) }
            val talk = talkGeneratorService.generateTalkDeduped(key, track, meta, richContext)
            if (currentCoroutineContext().isActive) {
                talkCache.put(track, talk)
                persistentTalkCache.put(keyOf(track), talk)
                Log.d(TAG, "フォールバック再生成完了: ${track.title}")
            }
        }
    }

    /**
     * 曲Aの再生開始時に次曲以降のトークを先読み生成する。
     * 1曲目は必須生成（talkFlow emit あり）、2〜3曲目はバックグラウンドでキャッシュに積む。
     */
    fun onTrackStarted(currentTrack: TrackInfo) {
        if (currentTrack.artist.isNotBlank()) {
            if (_recentArtists.size >= MAX_RECENT_ARTISTS) _recentArtists.removeFirst()
            _recentArtists.addLast(currentTrack.artist)
        }

        prefetchJob?.cancel()
        prefetchJob = scope.launch {
            Log.d(TAG, "キュー取得開始 (再生中: ${currentTrack.title})")
            val queue = spotifyService.getQueue()
            val nextTrack = queue.firstOrNull()
            if (nextTrack == null) Log.d(TAG, "次曲情報なし (Web API 未認証?): フォールバック紹介を使用")
            queue.forEach { t -> t.releaseYear?.let { yr -> trackYearMap[t.uri] = yr } }
            val trackForTalk = nextTrack ?: currentTrack

            // 1曲目（必須）
            val cached = talkCache.get(trackForTalk)
            val talk = if (cached != null) {
                Log.d(TAG, "キャッシュヒット: ${trackForTalk.title}")
                cached
            } else if (!talkGeneratorService.isReady) {
                Log.d(TAG, "LLM未準備: メタ取得スキップ → フォールバック: ${trackForTalk.title}")
                talkGeneratorService.generateTalk(trackForTalk).also {
                    talkCache.put(trackForTalk, it)
                    fallbackKeys.add(keyOf(trackForTalk))
                }
            } else {
                val meta = withTimeoutOrNull(META_FETCH_TIMEOUT_MS) {
                    musicMetaClient.fetch(trackForTalk.title, trackForTalk.artist, trackForTalk.releaseYear)
                }
                val richContext = wikipediaTrackCache.get(trackForTalk.title, trackForTalk.artist)
                    ?: withTimeoutOrNull(WIKI_FETCH_TIMEOUT_MS) {
                        wikipediaClient.fetchTrackContext(
                            title = trackForTalk.title,
                            artist = trackForTalk.artist,
                            artistJaName = meta?.artistJaName,
                            country = meta?.artistCountry,
                        )
                    }?.also { wikipediaTrackCache.put(trackForTalk.title, trackForTalk.artist, it) }
                meta?.tags?.let { recentTags.addAll(it) }
                Log.d(TAG, "先読み生成開始: ${trackForTalk.title} (meta=${meta != null}, richContext=${richContext?.length}文字)")
                val trackYear = trackForTalk.releaseYear ?: trackYearMap[trackForTalk.uri]
                talkGeneratorService.generateTalkDeduped(
                    keyOf(trackForTalk), trackForTalk, meta, richContext, anniversaryInfoFor(trackYear)
                ).also {
                    talkCache.put(trackForTalk, it)
                    persistentTalkCache.put(keyOf(trackForTalk), it)
                }
            }
            Log.d(TAG, "先読み完了: $talk")
            _talkFlow.emit(nextTrack to talk)

            // 2〜3曲目（バックグラウンド）
            for (upcoming in queue.drop(1).take(PREFETCH_BACKGROUND_COUNT)) {
                if (!isActive) break
                if (talkCache.get(upcoming) != null) {
                    Log.d(TAG, "バックグラウンドスキップ (キャッシュ済み): ${upcoming.title}")
                    continue
                }
                if (!talkGeneratorService.isReady) {
                    Log.d(TAG, "LLM未準備: バックグラウンドフォールバック: ${upcoming.title}")
                    val fallback = talkGeneratorService.generateTalk(upcoming)
                    if (isActive) {
                        talkCache.put(upcoming, fallback)
                        fallbackKeys.add(keyOf(upcoming))
                    }
                    continue
                }
                Log.d(TAG, "バックグラウンド生成開始: ${upcoming.title}")
                val bgMeta = withTimeoutOrNull(META_FETCH_TIMEOUT_MS) {
                    musicMetaClient.fetch(upcoming.title, upcoming.artist, upcoming.releaseYear)
                }
                val bgRichContext = wikipediaTrackCache.get(upcoming.title, upcoming.artist)
                    ?: withTimeoutOrNull(WIKI_FETCH_TIMEOUT_MS) {
                        wikipediaClient.fetchTrackContext(
                            title = upcoming.title,
                            artist = upcoming.artist,
                            artistJaName = bgMeta?.artistJaName,
                            country = bgMeta?.artistCountry,
                        )
                    }?.also { wikipediaTrackCache.put(upcoming.title, upcoming.artist, it) }
                bgMeta?.tags?.let { recentTags.addAll(it) }
                val upcomingYear = upcoming.releaseYear ?: trackYearMap[upcoming.uri]
                val bgTalk = talkGeneratorService.generateTalkDeduped(
                    keyOf(upcoming), upcoming, bgMeta, bgRichContext, anniversaryInfoFor(upcomingYear)
                )
                if (isActive) {
                    talkCache.put(upcoming, bgTalk)
                    persistentTalkCache.put(keyOf(upcoming), bgTalk)
                    Log.d(TAG, "バックグラウンド生成完了: ${upcoming.title}")
                }
            }

            // アーティスト Wikipedia をバックグラウンドでキャッシュ
            val artistsToCache = (queue.map { it.artist } + _recentArtists.toList())
                .filter { it.isNotBlank() }
                .distinct()
            if (artistsToCache.isNotEmpty()) {
                launch { prefetchArtistWikipedia(artistsToCache) }
            }
        }
    }

    fun cancelPrefetch() {
        prefetchJob?.cancel()
    }

    /**
     * ステールモード時のキャッシュミスで呼ぶ。再生をブロックせずLLMを生成し永続キャッシュに保存する。
     */
    fun backgroundLlmAndPersist(track: TrackInfo) {
        scope.launch {
            if (!talkGeneratorService.isReady) {
                Log.d(TAG, "ステール裏生成: LLM準備待ち (${track.title})")
                talkGeneratorService.isReadyFlow.filter { it }.first()
            }
            Log.d(TAG, "ステール裏生成開始: ${track.title}")
            val meta = withTimeoutOrNull(META_FETCH_TIMEOUT_MS) {
                musicMetaClient.fetch(track.title, track.artist, track.releaseYear)
            }
            val richContext = wikipediaTrackCache.get(track.title, track.artist)
                ?: withTimeoutOrNull(WIKI_FETCH_TIMEOUT_MS) {
                    wikipediaClient.fetchTrackContext(
                        title = track.title,
                        artist = track.artist,
                        artistJaName = meta?.artistJaName,
                        country = meta?.artistCountry,
                    )
                }?.also { wikipediaTrackCache.put(track.title, track.artist, it) }
            val talk = talkGeneratorService.generateTalk(track, meta, richContext)
            persistentTalkCache.put(keyOf(track), talk)
            Log.d(TAG, "ステール裏生成完了: ${track.title}")
        }
    }

    /**
     * キャッシュミス時にフォールバックトークを即時生成する（onTrackEnded のキャッシュミスパス用）。
     */
    suspend fun generateTalkImmediate(
        track: TrackInfo,
        musicYearInfo: io.pocketdj.app.radio.MusicYearInfo? = null,
    ): String = talkGeneratorService.generateTalkDeduped(keyOf(track), track, musicYearInfo = musicYearInfo)

    private suspend fun prefetchArtistWikipedia(artistNames: List<String>) {
        for (name in artistNames) {
            if (!currentCoroutineContext().isActive) break
            if (wikipediaArtistCache.contains(name)) continue
            try {
                val ctx = withTimeoutOrNull(WIKI_FETCH_TIMEOUT_MS) {
                    wikipediaClient.fetchArtistContext(name)
                }
                if (ctx != null) {
                    wikipediaArtistCache.put(name, ctx)
                    Log.d(TAG, "WikipediaArtistCache 保存: $name")
                }
            } catch (e: Exception) {
                Log.w(TAG, "WikipediaArtistCache フェッチ失敗: $name - ${e.message}")
            }
        }
    }
}
