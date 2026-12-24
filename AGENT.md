# エージェント向けルール（kawarimi-kotlin）

## 概要

- OpenAPI 文書からデフォルトのモック応答を展開し、実行時の差し替えと契約検証までを行う Kotlin / Android 向け基盤（着想元: https://github.com/novr/Kawarimi/）。
- 依頼範囲だけ変更する。無関係なリファクタ・新規ドキュメント追加はしない。
- 大きな変更（目安: 3ファイル以上または50行以上）に入る前に、最小変更案（Impact Analysis: 変更対象・非対象・リスク）を提示し、承認後に実施する。
- 「依頼範囲だけ変更する」の判断が曖昧な場合は実装前に確認する（推測で広げない）。
- 利用者に見える挙動（Gradle Plugin / 統合手順 / 生成物互換 / 対応バージョン下限）を変えたら `README.md` / `docs/integration-android.md` を同一変更で更新する。

## コード規約

- コメントは非自明な `why`（不変条件・安全制約・外部仕様依存）のみ。コードの言い換えは書かない。
- ロジックはテスト可能な単位に置き、公開 API は最小限に保つ（公開 API 変更時は `apiCheck` / `apiDump` を整合させる）。
- 生成物やテキスト出力の検証は文字列部分一致に寄せず、意味的同等性で扱う。
- 同入力で不要な再書き込みを発生させない（冪等性を維持）。

## テスト

- コード変更時は Gradle チェックを実行する:
  `./gradlew :kawarimi-core:test :kawarimi-okhttp:testDebugUnitTest :kawarimi-henge:testDebugUnitTest :kawarimi-test-kit:test :kawarimi-openapi:test :kawarimi-gradle-plugin:test :kawarimi-gradle-plugin:validatePlugins verifyCorePurity verifyOkHttpNotPublished :kawarimi-core:apiCheck :kawarimi-okhttp:apiCheck :kawarimi-henge:apiCheck`
- 必要に応じて `verification/host-app` および `verification/compat-app` の検証（release 非混入チェック含む）も実行する。
- エージェントは実行可能な環境で可能な限りテストを実行し、未実行項目と理由（Android SDK 未設定など）を明示して報告する。

## 境界

### モジュール責務

- `kawarimi-gradle-plugin`: `openapi.yml` からビルド時に `KawarimiSpec`・デフォルト JSON スタブ・`OverrideRule` 群を展開する Gradle プラグイン。
- `kawarimi-openapi`: OpenAPI 文書の読み取り（`kawarimi-gradle-plugin` と `kawarimi-test-kit` の内部用。公開 API として互換性を保証せず、端末には載せない）。
- `kawarimi-core`: ルールモデル・ストア・マッチング・基本妥当性（純 Kotlin / Android 非依存）。
- `kawarimi-okhttp`: OkHttp 向け差し替え Interceptor、本家 `KawarimiServer` への接続先切り替えと管理 API クライアント、組み込み口（`debug` / `androidTest` 前提）。
- `kawarimi-henge`: 実行中アプリ内で `RuleStore` を閲覧・切り替えする管理 UI（`debug` 前提）。
- `kawarimi-test-kit`: シナリオ/スタブ JSON の網羅および OpenAPI とのパス・メソッド整合検証（JVM テスト/CI 向け）。

### 対象外

- API クライアント、DTO の生成（生成物は通信クライアントに依存させない）。
- Kotlin Multiplatform。
- witness 型 Handler（クライアント固有の生成 API インターフェース実装）。
- マルチプロセス同期、管理サーバーの自前実装（必要な場合は本家 `KawarimiServer` に接続する）。
- 起動時 1 回系 API の透過的再実行や永続化ストアの組み込み。
- gRPC / WebSocket / 暗号化・署名ペイロードの透過的書き換え。

## 制約・制限

- 対応下限は `gradle/libs.versions.toml` の `*-min` と `minSdk` 21 とし、上げるときは `verification/compat-app` と `README.md` を合わせて更新する。
- `kawarimi-core` に Android SDK および HTTP クライアント依存を持ち込まない。
- ルール更新はスナップショット置換で行い、テストで共有グローバル状態を使わない。
- `kawarimi-okhttp`、`kawarimi-henge` と生成コードを `release` へ混入させない（生成先は既定で Android は `debug`、JVM は `test` のみ）。
- 展開できない定義は黙って捨てず、生成時に警告する。
- `Set<Interceptor>` の順序不定を前提とし、組み込み順を明示できる境界を崩さない。
- 合成レスポンスは `Content-Type` とステータス整合を保ち、`ResponseBody` をリークさせない。

## GIT

- 機能・修正は Issue 起点で追う。
- コミットは Conventional Commits 準拠（`type(scope)!: description`、英語）で、論理単位に分割する。
- `type` は `feat|fix|docs|test|refactor|perf|chore|ci` のみを使う。
- `scope` は `core|okhttp|henge|openapi|test-kit|plugin|verification|release|deps` を優先する。
- 破壊的変更はコミットで `!` または `BREAKING CHANGE:` を使う。
