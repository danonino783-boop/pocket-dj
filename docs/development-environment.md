# 開発環境

## 必要条件

| 要素 | バージョン / 詳細 |
|---|---|
| OS | Windows 11 |
| Java | OpenJDK 21 |
| Android SDK | `$ANDROID_HOME`: `C:\Users\toshio\AppData\Local\Android\Sdk` |
| Android Platform | android-35 |
| Build Tools | 36.0.0 |
| Gradle | 8.11.1（Wrapper 経由） |
| AGP | 8.7.3 |
| Kotlin | 2.3.20 |
| KSP | 2.3.8 |

## プロジェクト設定

| 項目 | 値 |
|---|---|
| Application ID | `io.pocketdj.app` |
| minSdk | 31 (Android 12) |
| targetSdk | 35 |
| Hilt | 2.58 |
| Coroutines | 1.11.0 |
| OkHttp | 4.12.0 |
| security-crypto | 1.0.0 |
| androidx.browser (Custom Tabs) | 1.8.0 |
| LiteRT-LM (litertlm-android) | latest.release |

## ビルド手順

```bash
# デバッグビルド
./gradlew assembleDebug

# ユニットテスト
./gradlew testDebugUnitTest

# クリーンビルド
./gradlew clean assembleDebug
```

## ローカル設定ファイル

`local.properties`（git 管理外）に以下を記載する。

```properties
sdk.dir=C\:\\Users\\toshio\\AppData\\Local\\Android\\Sdk
# Spotify Developer Dashboard: https://developer.spotify.com/dashboard
# spotify.client_id=YOUR_CLIENT_ID_HERE
```

## Spotify OAuth 設定

Issue #26 で追加した OAuth 2.0 PKCE 認証には、`local.properties` に `spotify.client_id` が必要。

```properties
spotify.client_id=YOUR_CLIENT_ID_HERE
```

加えて Spotify Developer Dashboard で Redirect URI に `pocketdj://callback` を登録すること。

## 未導入 SDK の準備

### Spotify App Remote SDK（Issue #15）

1. [Spotify Developer Dashboard](https://developer.spotify.com/dashboard) で App を登録し Client ID を取得
2. AAR ファイルをダウンロードして `app/libs/` に配置
3. `local.properties` に以下を追記

```properties
spotify.client_id=YOUR_CLIENT_ID_HERE
```

4. `./gradlew assembleDebug` でビルドが通ることを確認

> `build.gradle.kts` の AAR 依存（`fileTree`）はすでに有効化済み。
> AAR を `app/libs/` に配置するだけでビルドが通る。

### Gemma 4 E2B モデルファイル

1. HuggingFace で利用規約に同意: https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm
2. `huggingface-cli download litert-community/gemma-4-E2B-it-litert-lm gemma-4-E2B-it-litert-lm --local-dir ./tmp-model`
3. `app/src/main/assets/gemma4e2b.litertlm` としてリネーム・配置（2.59 GB）
4. `TalkGeneratorService.kt` の `initialize()` 内のコメントを外して LLM を有効化
5. 詳細手順は Issue #16 を参照
