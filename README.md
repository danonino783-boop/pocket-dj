# pocket-dj

# PRD: Spotify AI パーソナリティアプリ

## 概要

Spotifyのプレイリスト再生中、曲と曲の間にオンデバイスAIが次の曲を紹介するAndroidアプリ。
クラウド通信なし・完全オンデバイス動作。将来的にニュース・天気の読み上げにも対応予定。

---

## 背景・目的

- ラジオのDJ体験をSpotifyで再現する
- LLMはオンデバイスで動作させることでAPIコストゼロ・スケール問題なしを実現
- 不特定多数のユーザーが利用しても追加コストが発生しない構造

---

## ターゲット端末

- **開発・検証機**: Google Pixel 7 Pro（Tensor G2、12GB RAM）
- **最低動作スペック**: RAM 8GB以上、Android 12以上
- Gemini Nano非対応端末を主なターゲットとする

---

## 機能要件

### MVP（最初にリリースする範囲）

#### F-01: Spotify連携
- Spotify Android SDKを使用
- 現在再生中の曲情報を取得（曲名・アーティスト・アルバム・ジャンル・人気度）
- キュー（次の曲）情報を取得: `GET /me/player/queue`
- 曲終了イベントを検知

#### F-02: 先読み生成
- 曲Aの再生開始時に曲Bの紹介トークを生成開始（バックグラウンド）
- 生成完了した音声をバッファに保持
- 曲A終了時にバッファ済み音声を即再生 → 曲B再生開始
- 生成が間に合わなかった場合はトークなしで曲Bを即再生（スキップ許容）

#### F-03: オンデバイスLLM
- **モデル**: Gemma 4 E2B（MediaPipe LLM Inference API）
- **初期化**: Application#onCreateで実施（起動遅延を最小化）
- **max_tokens**: 150（ループ・暴走防止）
- **プロンプトテンプレート**:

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

#### F-04: TTS（音声合成）
- Android標準TextToSpeech APIを使用（MVP）
- 言語: 日本語（`Locale.JAPAN`）
- 将来的にKokoro等の高品質TTSへ差し替え可能な設計にする

#### F-05: 音声再生制御
- LLMトーク再生中はSpotifyを一時停止（`SpotifyAppRemote.playerApi.pause()`）
- トーク再生完了後にSpotify再開（`SpotifyAppRemote.playerApi.resume()`）
- AudioFocusの適切な管理（他アプリとの競合回避）

### 将来フェーズ（MVP後）

#### F-10: 天気読み上げ
- Open-Meteo API（無料・無制限）で現在地の天気取得
- 朝一曲目の前など特定タイミングで読み上げ

#### F-11: ニュース読み上げ
- NewsAPI等でヘッドラインを取得
- LLMで要約してから読み上げ

#### F-12: TTS高品質化
- Kokoro-82M または Piper（Sherpa-ONNX経由）に差し替え

#### F-13: Bonsai対応
- PrismML Bonsai Android SDK対応時に切り替え検討
- Bonsai 1.7B（0.24GB）が対応すれば大幅な軽量化が可能

---

## 非機能要件

| 項目 | 要件 |
|---|---|
| トーク生成時間 | 曲再生中（3〜4分）に完了すること |
| 初回起動 | モデルロード完了まで待機（初回のみ許容） |
| オフライン動作 | LLM・TTS部分は完全オフライン動作 |
| ストレージ | Gemma 4 E2Bモデルファイル分を確保（要確認） |
| バッテリー | バックグラウンド生成時のバッテリー消費を最小化 |

---

## アーキテクチャ

```
┌─────────────────────────────────────┐
│           Android App               │
│                                     │
│  SpotifyService                     │
│  ├── 曲終了イベント検知              │
│  ├── 現在曲メタデータ取得            │
│  └── 次曲メタデータ取得（キュー）    │
│           ↓                         │
│  TalkGeneratorService（バックグラウンド）│
│  ├── Gemma 4 E2B（MediaPipe）        │
│  ├── プロンプト構築                  │
│  └── 生成テキスト → TTSバッファ      │
│           ↓                         │
│  PlaybackController                 │
│  ├── Spotify一時停止                 │
│  ├── TTSバッファ再生                 │
│  └── Spotify再開                    │
└─────────────────────────────────────┘
```

---

## 技術スタック

| 要素 | 採用技術 |
|---|---|
| 言語 | Kotlin |
| LLM推論 | MediaPipe LLM Inference API |
| LLMモデル | Gemma 4 E2B |
| TTS | Android TextToSpeech API（MVP） |
| Spotify連携 | Spotify Android SDK（App Remote） |
| 非同期処理 | Kotlin Coroutines |
| DI | Hilt |

---

## 状態遷移

```
[アプリ起動]
    ↓
[Gemma 4 E2Bモデルロード]
    ↓
[Spotify接続]
    ↓
[曲A再生開始]
    ↓ 同時にバックグラウンドで
[曲Bの紹介トーク生成 → TTSバッファ]
    ↓
[曲A終了]
    ├─ バッファあり → トーク再生 → 曲B開始 → 曲C生成開始...
    └─ バッファなし → 曲B即開始 → 曲C生成開始...
```

---

## 未解決事項（Claude Codeへの引き継ぎ事項）

- [ ] Gemma 4 E2BのMediaPipe `.task`ファイルの配布方法（APK同梱 vs 初回DL）
- [ ] Spotify SDK利用規約の確認（曲間への割り込み再生の可否）
- [ ] AudioFocus管理の詳細設計
- [ ] max_tokensの最適値調整（150で暴走が止まるか検証）
- [ ] ユーザーがトークをスキップできるUI

---

## 開発ステップ

### Step 1: LLM単体動作確認
Gemma 4 E2B + MediaPipeでプロンプト → 日本語テキスト生成の確認

### Step 2: TTS動作確認
生成テキスト → Android TTSで音声再生の確認

### Step 3: Spotify連携
曲終了イベント取得 + キュー（次曲）メタデータ取得の確認

### Step 4: パイプライン結合
先読み生成 → バッファ → Spotify一時停止 → TTS再生 → Spotify再開

### Step 5: 安定化
暴走防止・スキップ処理・AudioFocus・エッジケース対応
