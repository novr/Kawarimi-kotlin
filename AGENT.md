# AGENT.md — kawarimi-kotlin

## 目的
Kotlin / Android 向けの通信差し替え・動的切替および契約検証基盤。
着想元: https://github.com/novr/Kawarimi/

## 境界

### モジュール責務
- `kawarimi-core`: ルールモデル・ストア・マッチング・基本妥当性（純 Kotlin / Android 非依存）
- `kawarimi-okhttp`: OkHttp 向け差し替え Interceptor と組み込み口（`debug` / `androidTest` 前提）
- `kawarimi-test-kit`: シナリオ/スタブ JSON の網羅および OpenAPI とのパス・メソッド整合検証（JVM テスト/CI 向け）

### 対象外
- witness 型 Handler やコード自動生成（KSP / Gradle プラグイン）
- マルチプロセス同期、外部管理サーバー、管理 UI
- 起動時 1 回系 API の透過的再実行や永続化ストアの組み込み
- gRPC / WebSocket / 暗号化・署名ペイロードの透過的書き換え

## 制約・制限
- `kawarimi-core` に Android SDK および HTTP クライアント依存を持ち込まない
- ルール更新はスナップショット置換で行い、テストで共有グローバル状態を使わない
- `kawarimi-okhttp` を `release` 依存グラフへ混入させない
- `Set<Interceptor>` の順序不定を前提とし、組み込み順を明示できる境界を崩さない
- 合成レスポンスは `Content-Type` とステータス整合を保ち、`ResponseBody` をリークさせない
