# AGENT.md — kawarimi-kotlin

## 目的
OpenAPI 文書からデフォルトのモック応答を展開し、実行時の差し替えと契約検証までを行う Kotlin / Android 向け基盤。
主軸は OpenAPI からの展開で、手書きルールとシナリオは動的な上書きと検証のための層とする。
着想元: https://github.com/novr/Kawarimi/

## 境界

### モジュール責務
- `kawarimi-gradle-plugin`: `openapi.yml` からビルド時に `KawarimiSpec`・デフォルト JSON スタブ・`OverrideRule` 群を展開する Gradle プラグイン
- `kawarimi-openapi`: OpenAPI 文書の読み取り（`kawarimi-gradle-plugin` と `kawarimi-test-kit` の内部用。公開 API として互換性を保証せず、端末には載せない）
- `kawarimi-core`: ルールモデル・ストア・マッチング・基本妥当性（純 Kotlin / Android 非依存）
- `kawarimi-okhttp`: OkHttp 向け差し替え Interceptor と組み込み口（`debug` / `androidTest` 前提）
- `kawarimi-test-kit`: シナリオ/スタブ JSON の網羅および OpenAPI とのパス・メソッド整合検証（JVM テスト/CI 向け）

### 対象外
- API クライアント、DTO の生成（生成物は通信クライアントに依存させない）
- Kotlin Multiplatform
- witness 型 Handler（クライアント固有の生成 API インターフェース実装）
- マルチプロセス同期、外部管理サーバー、管理 UI
- 起動時 1 回系 API の透過的再実行や永続化ストアの組み込み
- gRPC / WebSocket / 暗号化・署名ペイロードの透過的書き換え

## 制約・制限
- 対応下限は `gradle/libs.versions.toml` の `*-min` と `minSdk` 21 とし、上げるときは `verification/compat-app` と README を合わせて更新する
- `kawarimi-core` に Android SDK および HTTP クライアント依存を持ち込まない
- ルール更新はスナップショット置換で行い、テストで共有グローバル状態を使わない
- `kawarimi-okhttp` と生成コードを `release` へ混入させない（生成先は既定で Android は `debug`、JVM は `test` のみ）
- 展開できない定義は黙って捨てず、生成時に警告する
- `Set<Interceptor>` の順序不定を前提とし、組み込み順を明示できる境界を崩さない
- 合成レスポンスは `Content-Type` とステータス整合を保ち、`ResponseBody` をリークさせない
