# Pocket DJ

> **Pocket DJ** — An Android app that turns your Spotify playlists into a personal radio show: an on-device LLM introduces each upcoming track between songs, like a DJ. Fully on-device, no cloud.

Spotify のプレイリスト再生中、曲と曲の間にオンデバイス AI が次の曲を紹介する Android アプリです。
ラジオの DJ 体験を Spotify で再現することを目指しています。LLM・TTS はすべて端末上で動作し、
紹介トークの生成にクラウド AI を使いません（楽曲メタの補完で MusicBrainz / Wikipedia を参照します）。

---

## ⚠️ このアプリについて（公開ステータス）

**本アプリは Google Play などのアプリストアでは配布できません。**

Spotify の Developer Terms では、Spotify SDK / API を利用したアプリの一般公開・商用配布に制約があり、
本アプリの「曲間に DJ トークを割り込ませる」体験はストア配布の要件を満たせないと判断しました。
そのため本リポジトリは、**技術記事の題材** および **自分でビルドして使うための OSS** として公開しています。

利用するには、後述の手順に従って **各自で Spotify Developer 登録・ビルド** する必要があります。

---

## 主な機能

- **曲間 DJ トーク**: 再生中の曲が終わると、次の曲を紹介するトークを音声で再生
- **先読み生成**: 曲の再生中にバックグラウンドで次曲のトークを生成し、曲間に即再生（間に合わなければスキップ）
- **完全オンデバイスの LLM/TTS**: トーク文は端末上の LLM（Gemma / LiteRT-LM）で生成、Android TextToSpeech で読み上げ
- **楽曲メタ補完**: MusicBrainz / Wikipedia からリリース年・出身国・解説などを取得してトークに反映
- **フリートーク / アニバーサリー / 時報・あいさつ / ニュース読み上げ** などのラジオ演出
- **フォアグラウンドサービス対応**: 画面消灯・バックグラウンドでも DJ トークを生成・再生

DJ がどんな喋りをするのかは [DJ トーク例文集](docs/dj-talk-examples.md) にまとめています（実機を動かさなくても雰囲気がつかめます）。

詳細な設計は [docs/architecture.md](docs/architecture.md) を参照してください。

---

## スクリーンショット

> 架空のアーティスト・楽曲によるデモ表示です（実在の楽曲・アルバムアートは含みません）。詳しくは [デモ画面のスクリーンショット](#デモ画面のスクリーンショット) を参照。

| 再生中・曲紹介 | DJトーク生成中 | 曲紹介の読み上げ |
|:---:|:---:|:---:|
| <img src="assets/demo-images/02-now-playing.png" width="220" alt="再生中・曲紹介"> | <img src="assets/demo-images/03-generating.png" width="220" alt="DJトーク生成中"> | <img src="assets/demo-images/04-intro-reading.png" width="220" alt="曲紹介の読み上げ"> |
| **フリートーク** | **あいさつ・時報** | **Spotify 連携** |
| <img src="assets/demo-images/06-freetalk.png" width="220" alt="フリートーク"> | <img src="assets/demo-images/05-greeting-timecall.png" width="220" alt="あいさつ・時報"> | <img src="assets/demo-images/01-connect.png" width="220" alt="Spotify 連携"> |

### 設定・カスタマイズ

タイムコール・時間帯あいさつ・ステーションID・ニュース・天気予報・フリートークなど、各ラジオ演出はオン/オフや文言を細かく調整できます。

| 設定（簡易） | 設定（詳細） | アプリ情報 |
|:---:|:---:|:---:|
| <img src="assets/demo-images/07-settings.png" width="220" alt="設定（簡易）"> | <img src="assets/demo-images/08-settings-detail.png" width="220" alt="設定（詳細）"> | <img src="assets/demo-images/09-about.png" width="220" alt="アプリ情報"> |

---

## 動作要件

| 項目 | 要件 |
|---|---|
| OS | Android 12（API 31）以上 |
| RAM | 8GB 以上推奨（オンデバイス LLM のため） |
| 検証機 | Google Pixel 7 Pro（Tensor G2 / 12GB RAM） |
| 必須アプリ | Spotify アプリ（App Remote 接続のためインストール・ログイン済みであること） |
| Spotify | 楽曲の再生制御に Spotify Premium が必要です |

---

## セットアップ

ビルドには、ライセンス上リポジトリに含められない外部ファイル（Spotify SDK / LLM モデル）の取得が必要です。

### 1. 開発環境

詳細は [docs/development-environment.md](docs/development-environment.md) を参照。概略は以下のとおりです。

- JDK 21
- Android SDK Platform 35 / Build Tools 36.0.0
- Gradle 8.11.1（Wrapper 経由）/ AGP 8.7.3 / Kotlin 2.3.20

### 2. Spotify Developer 登録と Client ID

1. [Spotify Developer Dashboard](https://developer.spotify.com/dashboard) でアプリを登録
2. **Client ID** を取得
3. アプリ設定の **Redirect URI** に `pocketdj://callback` を追加

### 3. Spotify App Remote SDK（AAR）の配置

1. [Spotify Android SDK](https://developer.spotify.com/documentation/android) から App Remote SDK をダウンロード
2. `app/libs/` ディレクトリを作成し、`spotify-app-remote-release-x.x.x.aar` を配置

> `build.gradle.kts` は `app/libs/*.aar` を読み込むよう設定済みです。AAR を置くだけでビルドが通ります。

### 4. オンデバイス LLM モデルの配置

1. HuggingFace で利用規約に同意: [litert-community/gemma-4-E2B-it-litert-lm](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm)
2. モデル（約 2.59GB）をダウンロード
3. `gemma4e2b.litertlm` という名前で端末側に配置（`adb push`）
   - 巨大ファイルのため APK には同梱されません（`build.gradle.kts` で assets から除外済み）
   - 配置先・手順の詳細は [docs/development-environment.md](docs/development-environment.md) を参照

### 5. `local.properties` の設定

`local.properties.example` を `local.properties` にコピーし、値を設定します。

```properties
sdk.dir=<Android SDK のパス>
spotify.client_id=<取得した Client ID>
```

### 6. ビルド・実行

```bash
# デバッグビルド
./gradlew assembleDebug

# ユニットテスト
./gradlew testDebugUnitTest
```

---

## デモ画面のスクリーンショット

このリポジトリで公開しているスクリーンショットは、**実在の楽曲・アルバムアートを一切含まないデモモード**で撮影しています。

- アーティスト名・曲名はすべて**架空**です。
- DJ トーク文は**実機が実際に出力する内容**に合わせています（曲紹介・あいさつは定型文、フリートークは端末から回収した実ログのうち実在の楽曲・人物に触れない著作権セーフな生成テキストを引用）。
- アルバムアートは実画像を読み込まず、アプリ内蔵の幾何プレースホルダー（procedural cover art）のみを描画します。
- この不変条件（デモデータが実アルバムアートを持たないこと）は `DemoDataTest` で自動検証しています。

デモモードは **debug ビルド専用**で、release APK には含まれません。

### 撮影手順

1. debug ビルドを端末にインストールする（`./gradlew installDebug`）。
2. ランチャーに追加される **「Pocket DJ Demo」** アイコンを起動する。
3. 画面上部のピルを**タップ**すると次のパターンへ切り替わる（曲紹介 / 生成中 / 読み上げ中 / あいさつ / フリートーク / 未接続）。
4. ピルを**長押し**すると操作 UI が消え、クリーンな状態でスクリーンショットを撮れる。

> blur によるグローやアニメーションは実機レンダリングでのみ正しく表示されるため、Android Studio の @Preview ではなく実機での撮影を推奨します。

---

## 技術スタック

| 要素 | 採用技術 |
|---|---|
| 言語 | Kotlin |
| UI | Jetpack Compose（Material 3） |
| DI | Hilt |
| 非同期処理 | Kotlin Coroutines |
| LLM 推論 | LiteRT-LM (`com.google.ai.edge.litertlm` 0.10.2) |
| LLM モデル | Google Gemma 4 E2B（`.litertlm`） |
| TTS | Android TextToSpeech API |
| Spotify 連携 | Spotify Android SDK（App Remote）+ Spotify Web API |
| 楽曲メタ | MusicBrainz API / Wikipedia |
| HTTP | OkHttp 4.12.0 |
| トークン保存 | EncryptedSharedPreferences |

---

## ライセンス

- 本体ソースコード: [MIT License](LICENSE)（Copyright (c) 2026 notdefine-soft）
- 同梱素材・外部依存・利用サービスのライセンス・帰属表示: [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md)

> 特に `app/src/main/assets/music_year_data.json` は Wikipedia 由来のため CC BY-SA 4.0 が適用されます。
> Spotify SDK / API および "Spotify" 商標の利用は Spotify Developer Terms に従います。
> 本アプリは Spotify が承認・提携した製品ではありません。
