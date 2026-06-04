# Pocket DJ - Claude Code Instructions

## 標準実装ワークフロー

すべての実装タスクは以下の順序で進める。

### 1. プランモード（設計・計画）

実装前に必ずプランモードで設計を行う。

- `/plan` またはプランモードで要件を整理する
- 実装方針・ファイル構成・インターフェースを確定してからコーディングを開始する
- ユーザーの承認を得てからプランモードを終了し実装に移る

### 2. TDD（テスト駆動開発）

実装はテストファースト原則で進める。

1. **Red**: 失敗するテストを先に書く
2. **Green**: テストが通る最小限のコードを実装する
3. **Refactor**: コードを整理する（テストが通ったまま）

テストファイルは `tests/` または `__tests__/` ディレクトリに配置する。

### 3. 動作確認

- 全テストが通ることを確認する
- UIを伴う変更はブラウザで実際に動作確認する
- lint / typecheck を必ず実行する
- **実機テストの前に必ずコミットする**（フリートークログの `GIT_HASH` をコードと対応させるため）

#### コンパイル警告の扱い

- **警告は Error と同等**として扱い、原則すべて修正対象とする
- 保留してよいのは以下の場合のみ:
  - 修正コストが著しく高い（大規模な設計変更を要する）
  - 設計の根幹に関わる判断が必要で、即時修正が適切でない
- 保留した警告は Issue またはコメントで記録する

### 4. PRの作成

```bash
gh pr create --title "<タイトル>" --body "..."
```

- PRタイトルは70文字以内
- 変更内容・テスト方法をbodyに記載する

### 5. マージ

- レビュー・CI通過後にマージする
- マージ後は作業ブランチを削除する
- **マージ後は必ず local main を同期する**

```powershell
git checkout main
git pull origin main
```

これを怠ると次の feature ブランチが古い状態をベースに作られ、マージ済みの変更が含まれないままになる。

## ブランチ戦略

- `main` ブランチへの直接コミットは禁止
- 作業は必ず feature ブランチで行う（例: `feature/add-playlist`）
- セッション開始時に `git status && git branch` で状態を確認する

## worktree 禁止

**worktree は使用しない。** メインリポジトリ `C:\work\pocket-dj` で直接作業すること。

**理由:**
- セッションが文脈切れ・クラッシュで終了すると、worktree 内の未コミット変更が失われる
- 次のセッションで新しい worktree が `origin/main` から作成されると、失われた変更が先祖帰りする（実際に発生）
- `local.properties` と `app/libs/` AAR を毎回手動コピーする手間が発生する

**作業手順:**
```bash
# メインリポジトリで feature ブランチを作成して作業する
cd C:\work\pocket-dj
git checkout -b feature/xxx
# 作業・コミットを繰り返す
git push origin feature/xxx
gh pr create ...
```

---

## API リファレンス

Spotify Web API を使用する実装・調査を行う際は、必ず公式リファレンスを確認すること。

| API | URL |
|---|---|
| Spotify Web API リファレンス | https://developer.spotify.com/documentation/web-api |

- エンドポイントのパラメータ・レスポンスフィールドは公式に照らして確認する
- 「取得できない」と判断する前に公式 Try It で実際の挙動を検証する

---

## プロジェクトドキュメント

詳細は以下のファイルを参照すること。

| ドキュメント | パス | 内容 |
|---|---|---|
| 開発環境 | [docs/development-environment.md](docs/development-environment.md) | SDK バージョン・ビルド手順・未導入 SDK の準備手順 |
| アーキテクチャ | [docs/architecture.md](docs/architecture.md) | 技術スタック・コンポーネント設計・データフロー・テスト方針 |

### ドキュメント更新ルール

以下の変更を行った場合は、**必ず対応するドキュメントを同じ PR で更新**すること。

| 変更内容 | 更新が必要なファイル |
|---|---|
| 依存ライブラリのバージョン変更・追加・削除 | `docs/development-environment.md` |
| Android SDK / Build Tools / Gradle のバージョン変更 | `docs/development-environment.md` |
| Spotify SDK・モデルファイルの導入 | `docs/development-environment.md` |
| コンポーネントの追加・削除・責務変更 | `docs/architecture.md` |
| データフロー・状態遷移の変更 | `docs/architecture.md` |
| DI 構成・テスト方針の変更 | `docs/architecture.md` |
