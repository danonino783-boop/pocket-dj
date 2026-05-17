# アーキテクチャ

## 技術スタック

| 要素 | 採用技術 |
|---|---|
| 言語 | Kotlin |
| DI | Hilt |
| 非同期処理 | Kotlin Coroutines |
| LLM 推論 | MediaPipe LLM Inference API |
| LLM モデル | Gemma 4 E2B |
| TTS | Android TextToSpeech API（MVP） |
| Spotify 連携 | Spotify Android SDK（App Remote） |

## レイヤー構成

```
app/src/main/java/io/pocketdj/app/
├── PocketDjApplication.kt   # @HiltAndroidApp — アプリ起動・LLM/TTS 初期化
├── MainActivity.kt           # @AndroidEntryPoint — UI エントリポイント
├── di/
│   └── AppModule.kt          # Hilt シングルトン定義
├── spotify/
│   ├── SpotifyService.kt     # インターフェース + SpotifyServiceStub
│   └── SpotifyServiceImpl.kt # Spotify App Remote SDK 実装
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
- `getNextTrack(): TrackInfo?` — App Remote SDK は非対応（常に null）。Web API 連携は将来対応

`SpotifyServiceImpl` が SDK 実装。テスト・SDK 非接続時は `SpotifyServiceStub`。

### TalkGeneratorService

MediaPipe LLM Inference API のラッパー。

- `initialize()` — モデルロード（`Application#onCreate` で呼び出す想定）
- `generateTalk(nextTrack: TrackInfo): String` — プロンプト構築 → テキスト生成
- `close()` — モデル解放

**プロンプトテンプレート:**

```
次の曲を紹介する一言を作ってください。

曲名: {title}
アーティスト: {artist}
アルバム: {album}
ジャンル: {genre}
人気度: {popularity}/100

ルール：
- 日本語1文のみ
- 「次は」で始める
- 句点で終わる
```

max_tokens: 150（暴走防止）

### TtsService（インターフェース）

Android TextToSpeech API を抽象化する。将来 Kokoro-82M / Piper への差し替え口。

- `initialize()` — TTS エンジン初期化（`Application#onCreate` で呼び出す想定）
- `speak(text: String)` — テキストを音声合成して再生し、完了まで suspend
- `shutdown()` — TTS エンジン解放

MVP 実装は `AndroidTtsService`（Locale.JAPAN）。

### PlaybackController

3 サービスを組み合わせた再生制御の中心。

- `start()` — `SpotifyService.connect()` → `trackFlow` 購読を開始しパイプラインを起動
- `onTrackStarted(nextTrack)` — 曲 A 再生開始時に曲 B のトークをバックグラウンド先読み
- `onTrackEnded()` — 曲 A 終了時にバッファ確認 → AudioFocus 取得 → Spotify 停止 → TTS 再生 → Spotify 再開 → AudioFocus 解放
- `cancel()` — パイプライン停止・先読みキャンセル・バッファクリア

### AudioFocusHelper

TTS 再生前後の AudioFocus 管理。

- `requestFocus()` — `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` でリクエスト（他アプリは duck 可）
- `abandonFocus()` — TTS 完了後（finally ブロック）に必ず呼ぶ
- minSdk=31 のため `AudioFocusRequest` API を直接使用

## データフロー

```
[MainActivity.onCreate]
      ↓
PlaybackController.start()
      ↓
SpotifyService.connect() → trackFlow.collect()
      ↓ トラック変更ごとに
PlaybackController.onTrackEnded()
      ├─ バッファあり → AudioFocusHelper.requestFocus()
      │               → SpotifyService.pause()
      │               → TtsService.speak() [suspend — 再生完了まで待機]
      │               → SpotifyService.resume()
      │               → AudioFocusHelper.abandonFocus()  ← finally で保証
      └─ バッファなし or AudioFocus 失敗 → スキップ（次曲を即再生）
      ↓
SpotifyService.getNextTrack() が non-null なら onTrackStarted(nextTrack)
      ↓（バックグラウンド Coroutine）
TalkGeneratorService.generateTalk() → talkBuffer に保持
```

> **SDK 制約**: `SpotifyAppRemote` はキュー情報を提供しないため `getNextTrack()` は常に null。
> 先読みバッファは常に空となり、MVP では全トーク挿入がスキップされる。
> Spotify Web API 連携（将来フェーズ）で `getNextTrack()` が実装されると自動的に有効化される。

## 状態遷移

```
[アプリ起動]
    ↓
[Gemma 4 E2B モデルロード（バックグラウンド）]
[TTS 初期化]
    ↓
PlaybackController.start() → Spotify 接続
    ↓ trackFlow 購読開始
[曲 B 再生開始]
    ├─ バッファあり（将来）→ AudioFocus 取得 → Spotify 一時停止 → トーク再生 → 再開
    └─ バッファなし（MVP）→ スキップ → 曲 B そのまま再生
[onDestroy]
    ↓
PlaybackController.cancel() / TalkGeneratorService.close()
```

## DI グラフ（Hilt SingletonComponent）

```
AppModule
├── SpotifyService       → SpotifyServiceImpl（Spotify App Remote SDK 実装）
├── TalkGeneratorService → Context を受け取り LiteRT-LM を初期化
├── TtsService           → AndroidTtsService（将来 Kokoro 等へ差し替え）
├── AudioFocusHelper     → Context を受け取り AudioFocus を管理
└── PlaybackController   → SpotifyService + TalkGeneratorService + TtsService + AudioFocusHelper
```

## テスト方針

- `PlaybackController` はインターフェース経由で依存しているため mockk で単体テスト可能
- Android フレームワーク（`android.util.Log` 等）は `testOptions { unitTests { isReturnDefaultValues = true } }` で回避
- `Dispatchers.Main` は `StandardTestDispatcher` に差し替えてテスト

## 将来フェーズ

| フェーズ | 内容 |
|---|---|
| F-10 | 天気読み上げ（Open-Meteo API） |
| F-11 | ニュース読み上げ（NewsAPI + LLM 要約） |
| F-12 | TTS 高品質化（Kokoro-82M / Piper） |
| F-13 | Bonsai 対応（PrismML Bonsai Android SDK） |
