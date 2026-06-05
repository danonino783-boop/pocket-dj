# アーキテクチャ

## 技術スタック

| 要素 | 採用技術 |
|---|---|
| 言語 | Kotlin |
| DI | Hilt |
| 非同期処理 | Kotlin Coroutines |
| LLM 推論 | LiteRT-LM (`com.google.ai.edge.litertlm` 0.10.2) |
| LLM モデル | Google Gemma 4 E2B（`.litertlm`） |
| TTS | Android TextToSpeech API（MVP） |
| Spotify 連携 | Spotify Android SDK（App Remote）+ Spotify Web API |
| HTTP クライアント | OkHttp 4.12.0 |
| トークン保存 | EncryptedSharedPreferences（security-crypto 1.0.0） |

## レイヤー構成

```
app/src/main/java/io/pocketdj/app/
├── PocketDjApplication.kt   # @HiltAndroidApp — アプリ起動・LLM/TTS 初期化
├── MainActivity.kt           # @AndroidEntryPoint — UI エントリポイント・OAuth 起動判定・DjForegroundService 起動
├── DjForegroundService.kt    # @AndroidEntryPoint — ForegroundService (mediaPlayback型) · PlaybackController 管理
├── di/
│   └── AppModule.kt          # Hilt シングルトン定義
├── music/
│   ├── MusicMeta.kt          # 楽曲追加情報データクラス（リリース年・出身国・タグ）
│   └── MusicMetaClient.kt    # MusicBrainz API クライアント（OkHttp使用）
├── spotify/
│   ├── SpotifyService.kt         # インターフェース + SpotifyServiceStub
│   ├── SpotifyServiceImpl.kt     # Spotify App Remote SDK 実装
│   ├── SpotifyAuthActivity.kt    # OAuth 2.0 PKCE 認証（Custom Tabs 起動 + callback 受信）
│   ├── auth/
│   │   ├── TokenProvider.kt      # トークン取得・リフレッシュのインターフェース
│   │   ├── TokenStore.kt         # トークン永続化のインターフェース
│   │   ├── SpotifyTokenStore.kt  # EncryptedSharedPreferences 実装
│   │   ├── SpotifyAuthManager.kt # PKCE フロー実装（TokenProvider 実装）
│   │   └── PkceHelper.kt         # code_verifier/challenge 生成（SHA-256 + BASE64URL）
│   └── web/
│       └── SpotifyWebApiClient.kt # /me/player/queue 呼び出し・401 自動リフレッシュ
├── llm/
│   └── TalkGeneratorService.kt  # LiteRT-LM ラッパー・プロンプト構築
├── tts/
│   ├── TtsService.kt            # インターフェース（Kokoro 等への差し替え口）
│   └── AndroidTtsService.kt     # Android TextToSpeech 実装
└── playback/
    ├── PlaybackController.kt    # 先読み生成・再生制御オーケストレーター・パイプライン起動
    └── AudioFocusHelper.kt      # AudioFocus 管理（AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK）
```

## コンポーネント責務

### SpotifyService（インターフェース）

Spotify App Remote SDK を抽象化する。

- `trackFlow: Flow<TrackInfo>` — 新しいトラック開始時に emit（URI 変化で検知）
- `connect()` / `disconnect()`
- `pause()` / `resume()`
- `getCurrentTrack(): TrackInfo?` — 最後に受信した PlayerState から返す
- `getNextTrack(): TrackInfo?` — `SpotifyWebApiClient` で `/me/player/queue` を呼び出して返す

`SpotifyServiceImpl` が SDK 実装。テスト・SDK 非接続時は `SpotifyServiceStub`。

### MusicMetaClient

MusicBrainz API から楽曲の追加情報を取得する。

- `fetch(title, artist): MusicMeta?` — recording 検索 → artist ルックアップの2ステップで取得
- 取得内容: リリース年・アーティスト出身国（ISO 3166-1）・ジャンルタグ（最大5件）
- レート制限対応: 2リクエスト間に 1.1 秒の delay を挿入
- タイムアウトは呼び出し側で `withTimeoutOrNull(3_000)` で制御
- 取得失敗時は `null` を返し、呼び出し側はフォールバック動作（meta なしのトーク生成）

### TalkGeneratorService

LiteRT-LM のラッパー。

- `initialize()` — モデルロード（`Application#onCreate` で呼び出す想定）
- `generateTalk(nextTrack: TrackInfo, meta: MusicMeta? = null): String` — プロンプト構築 → テキスト生成
- `close()` — モデル解放

**プロンプトテンプレート:**

```
次の曲を紹介する一言を作ってください。

曲名: {title}
アーティスト: {artist}（{country}出身）  ← MusicMeta があれば付加
アルバム: {album}（{year}年リリース）    ← MusicMeta があれば付加
ジャンル: {tags} または {genre}          ← MusicMeta.tags 優先
人気度: {popularity}/100

ルール：
- 日本語1文のみ
- 「次は」で始める
- 句点で終わる
- 追加情報は自然に使ってよい（全部使わなくてもよい）
```

max_tokens: 150（暴走防止）

### TtsService（インターフェース）

Android TextToSpeech API を抽象化する。将来 Kokoro-82M / Piper への差し替え口。

- `initialize()` — TTS エンジン初期化（`Application#onCreate` で呼び出す想定）
- `speak(text: String)` — テキストを音声合成して再生し、完了まで suspend
- `shutdown()` — TTS エンジン解放

MVP 実装は `AndroidTtsService`（Locale.JAPAN）。

### DjForegroundService

`PlaybackController` のライフサイクルを管理するフォアグラウンドサービス。

- `foregroundServiceType="mediaPlayback"` で宣言し、`ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK` で前景化
- `onCreate()` — 通知チャンネル作成 → `startForeground()` → `PlaybackController.start()`
- `onDestroy()` — `PlaybackController.cancel()`
- `MainActivity.onResume()` が `startForegroundService()` で起動する
- 画面消灯・バックグラウンド化後もシステムが生存を保証し、Spotify App Remote コールバックを継続受信できる

### PlaybackController

3 サービスを組み合わせた再生制御の中心。`DjForegroundService` が保持し、ライフサイクルを管理する。

- `start()` — `SpotifyService.connect()` → `trackFlow` 購読を開始しパイプラインを起動
- `onTrackStarted(nextTrack)` — 曲 A 再生開始時に曲 B のトークをバックグラウンド先読み
- `onTrackEnded()` — 曲 A 終了時にバッファ確認 → AudioFocus 取得 → Spotify 停止 → TTS 再生 → Spotify 再開 → AudioFocus 解放
- `cancel()` — パイプライン停止・先読みキャンセル・バッファクリア

### AudioFocusHelper

TTS 再生前後の AudioFocus 管理。

- `requestFocus()` — `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` でリクエスト（他アプリは duck 可）
- `abandonFocus()` — TTS 完了後（finally ブロック）に必ず呼ぶ
- minSdk=31 のため `AudioFocusRequest` API を直接使用

### DemoActivity / DemoData（debug 専用）

OSS 公開用スクリーンショットを実機レンダリングで撮影するためのデモ画面。`src/debug` ソースセットにのみ存在し、release APK には含まれない。

- `PocketDjScreen` は描画本体を `PocketDjScreenContent` / `TTSOverlayLayer`（ともに `internal`・ステートレス）に分離しており、`DemoActivity` はこれらを ViewModel なしで再利用する。
- `DemoData` は架空のアーティスト・曲名・創作 DJ トークのみを持ち、`albumArt` / `albumImageUrl` を一切設定しない（procedural cover art のみ描画）。
- 「実アルバムアートを映さない」不変条件は `DemoDataTest`（`src/test`）で検証する。debug 変種でコンパイルされるため `src/debug` の `DemoData` を参照できる。

## データフロー

```
[MainActivity.onResume]
      ├─ startForegroundService(DjForegroundService) → PlaybackController.start()
      └─ トークン無効 → SpotifyAuthActivity 起動
                              ↓ (OAuth 2.0 PKCE)
                        Custom Tabs → accounts.spotify.com/authorize
                              ↓ pocketdj://callback?code=XXX
                        SpotifyAuthManager.exchangeCode() → トークン保存
                              ↓ finish() → MainActivity.onResume 再実行

PlaybackController.start()
      ↓
SpotifyService.connect() → trackFlow.collect()
      ↓ トラック変更ごとに
PlaybackController.onTrackStarted(currentTrack)
      ↓（バックグラウンド Coroutine）
SpotifyService.getNextTrack()
      ↓ SpotifyWebApiClient → GET /me/player/queue（Bearer トークン）
TalkGeneratorService.generateTalk(nextTrack) → talkBuffer に保持

PlaybackController.onTrackEnded()
      ├─ バッファあり → AudioFocusHelper.requestFocus()
      │               → SpotifyService.pause()
      │               → TtsService.speak() [suspend — 再生完了まで待機]
      │               → SpotifyService.resume()
      │               → AudioFocusHelper.abandonFocus()  ← finally で保証
      └─ バッファなし or AudioFocus 失敗 → スキップ（次曲を即再生）
```

## 状態遷移

```
[アプリ起動]
    ↓
[Gemma 4 E2B モデルロード（LiteRT-LM・バックグラウンド）]
[TTS 初期化]
    ↓
[MainActivity.onResume]
    ├─ startForegroundService(DjForegroundService)
    │       ↓ DjForegroundService.onCreate()
    │       → 通知表示（mediaPlayback 型前景化）
    │       → PlaybackController.start() → Spotify 接続
    └─ SpotifyAuthActivity → ブラウザ OAuth → 完了後 onResume 再実行
    ↓ trackFlow 購読開始
[曲 A 再生中]
    ↓ onTrackStarted(A) → getNextTrack() → Web API で曲 B 取得 → talkBuffer に保持
[画面消灯・バックグラウンド化]
    ↓ DjForegroundService 継続動作 → Spotify コールバック継続受信
[曲 B 再生開始]
    ├─ バッファあり → AudioFocus 取得 → Spotify 一時停止 → 「次はB」再生 → 再開
    └─ バッファなし → スキップ → 曲 B そのまま再生
[DjForegroundService.onDestroy]
    ↓
PlaybackController.cancel() / TalkGeneratorService.close()
```

## DI グラフ（Hilt SingletonComponent）

```
AppModule
├── OkHttpClient         → タイムアウト設定済みシングルトン
├── TokenStore           → SpotifyTokenStore（EncryptedSharedPreferences）
├── SpotifyAuthManager   → TokenProvider 実装（clientId, redirectUri, TokenStore, OkHttpClient）
├── SpotifyWebApiClient  → OkHttpClient + SpotifyAuthManager（TokenProvider として注入）
├── SpotifyService       → SpotifyServiceImpl（App Remote SDK + SpotifyWebApiClient）
├── TalkGeneratorService → Context を受け取り LiteRT-LM を初期化
├── TtsService           → AndroidTtsService（将来 Kokoro 等へ差し替え）
├── AudioFocusHelper     → Context を受け取り AudioFocus を管理
└── MusicMetaClient      → OkHttpClient（既存シングルトン再利用）

# 以下は AppModule の @Provides ではなく @Inject constructor で配線される
# （依存はすべて AppModule の @Provides で解決可能）
TalkOrchestrator     → @Singleton @Inject — SpotifyService + TalkGeneratorService + 各種 Cache 等
PlaybackController   → @Singleton @Inject — SpotifyService + TalkOrchestrator + TtsService + 各種 Repository/Scheduler 等
```

## テスト方針

- `PlaybackController` はインターフェース経由で依存しているため mockk で単体テスト可能
- Android フレームワーク（`android.util.Log` 等）は `testOptions { unitTests { isReturnDefaultValues = true } }` で回避
- `Dispatchers.Main` は `StandardTestDispatcher` に差し替えてテスト
- `SpotifyWebApiClient` は `TokenProvider` インターフェースに依存するため `FakeTokenProvider`（plain Kotlin class）でテスト可能（MockK ByteBuddy 問題を回避）
- `SpotifyWebApiClient` の HTTP テストは `MockWebServer` を使用。`org.json.JSONObject` が unit test で stub になる問題を回避するため `testImplementation("org.json:json")` を追加

## 将来フェーズ

| フェーズ | 内容 |
|---|---|
| F-10 | 天気読み上げ（Open-Meteo API） |
| F-11 | ニュース読み上げ（NewsAPI + LLM 要約） |
| F-12 | TTS 高品質化（Kokoro-82M / Piper） |
| F-13 | Bonsai 対応（PrismML Bonsai Android SDK） |
