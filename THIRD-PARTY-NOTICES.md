# サードパーティ・ライセンス表記（THIRD-PARTY NOTICES）

Pocket DJ 本体のソースコードは [MIT License](LICENSE)（Copyright (c) 2026 notdefine-soft）で提供されます。
ただし、リポジトリに同梱される一部の素材データ、および実行時に利用する外部 SDK・サービスは
別のライセンス・利用規約に従います。以下に整理します。

---

## 1. リポジトリに同梱している素材（コードとは別ライセンス）

### 1-1. `app/src/main/assets/music_year_data.json`

- **出典**: 日本語版 Wikipedia「(各年)年の音楽」の記事群（例: [2000年の音楽](https://ja.wikipedia.org/wiki/2000%E5%B9%B4%E3%81%AE%E9%9F%B3%E6%A5%BD)）を
  スクレイピングして生成した派生データ（約56年分）。
- **ライセンス**: [Creative Commons 表示-継承 4.0 国際 (CC BY-SA 4.0)](https://creativecommons.org/licenses/by-sa/4.0/)
- **重要**: このデータは Wikipedia 由来のため **MIT ではなく CC BY-SA 4.0** が適用されます。
  - 帰属表示（Attribution）: 出典は上記 Wikipedia 記事です。
  - 継承（ShareAlike）: このデータファイルおよびその派生物を再配布する場合は、同じ CC BY-SA 4.0 で提供する必要があります。
  - この継承条件は **当該データファイルに対してのみ** 及びます。Pocket DJ のソースコード本体（MIT）には波及しません。

### 1-2. `app/src/main/assets/bgm_morning.ogg` / `bgm_noon.ogg` / `bgm_evening.ogg` / `bgm_night.ogg`

- **出典**: 作者が [Google MusicFX（AI Test Kitchen）](https://aitestkitchen.withgoogle.com/tools/music-fx) を用いて生成した BGM。
- **取り扱い**: 生成物の利用にあたっては Google MusicFX / AI Test Kitchen の利用規約に従ってください。
  本リポジトリでは作者の生成物として同梱しています。

---

## 2. 同梱していない実行時依存（利用者が各自で取得する必要あり）

以下はライセンス上の理由から **リポジトリには含めていません**。ビルド・実行には利用者自身での取得が必要です。
取得手順は [README](README.md) を参照してください。

### 2-1. Spotify App Remote SDK（`app/libs/*.aar`）

- **提供元**: Spotify AB
- **ライセンス**: [Spotify Developer Terms](https://developer.spotify.com/terms) / SDK 同梱のライセンスに従う（再配布不可）。
- 利用者は [Spotify Developer Dashboard](https://developer.spotify.com/dashboard) からアプリ登録し、AAR を各自ダウンロードしてください。

### 2-2. オンデバイス LLM モデル（`gemma4e2b.litertlm`, 約2.59GB）

- **モデル**: Google Gemma（[litert-community/gemma-4-E2B-it-litert-lm](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm)）
- **ライセンス**: [Gemma Terms of Use](https://ai.google.dev/gemma/terms)
- HuggingFace で利用規約に同意のうえ各自ダウンロードしてください。

---

## 3. 実行時に利用する外部サービス・API

### 3-1. Spotify Web API / Spotify ブランド

- 本アプリは Spotify Web API（`/me/player/queue` 等）および App Remote を利用します。
- "Spotify" の名称・ロゴは Spotify AB の商標です。利用にあたっては
  [Spotify Developer Terms](https://developer.spotify.com/terms) および
  [Spotify Design / Branding Guidelines](https://developer.spotify.com/documentation/design) に従ってください。
- 本アプリは Spotify が承認・提携した製品ではありません。

### 3-2. MusicBrainz API

- 楽曲メタ情報（リリース年・出身国・タグ）の補完に [MusicBrainz API](https://musicbrainz.org/doc/MusicBrainz_API) を利用します。
- MusicBrainz のデータは主に [CC0](https://musicbrainz.org/doc/About/Data_License) で提供されています（一部 CC BY-NC-SA）。

### 3-3. Wikipedia API

- 楽曲・アーティスト解説の生成素材として Wikipedia 記事を参照します。
- Wikipedia のテキストコンテンツは [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/) で提供されています。

---

## 4. 主要なオープンソースライブラリ

本アプリは以下を含む多数の OSS ライブラリに依存しています（ビルド時に取得）。各ライブラリのライセンスに従います。

| ライブラリ | ライセンス |
|---|---|
| LiteRT-LM (`com.google.ai.edge.litertlm`) | Apache License 2.0 |
| Kotlin / Coroutines | Apache License 2.0 |
| AndroidX (Core, AppCompat, Compose, Media3, Security-Crypto, Browser 等) | Apache License 2.0 |
| Hilt / Dagger | Apache License 2.0 |
| OkHttp | Apache License 2.0 |
| Coil | Apache License 2.0 |
| Material Components | Apache License 2.0 |

> 各ライブラリの完全なライセンス全文は、それぞれの配布元を参照してください。
