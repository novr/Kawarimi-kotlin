# kawarimi-kotlin

Generates default mock responses from an OpenAPI document at build time, with runtime overrides and contract verification for Kotlin / Android. Inspired by [novr/Kawarimi](https://github.com/novr/Kawarimi/).

## Modules

- `kawarimi-gradle-plugin` — generates `KawarimiSpec` (operations, default rules, per-operation builders) from OpenAPI
- `kawarimi-openapi` — OpenAPI reader shared by the plugin and the test kit
- `kawarimi-core` — pure Kotlin rules, snapshot store, matching
- `kawarimi-okhttp` — OkHttp interceptor (`debug` / `androidTest`)
- `kawarimi-test-kit` — JVM scenario JSON and OpenAPI checks

See [AGENT.md](AGENT.md) and [docs/integration-android.md](docs/integration-android.md).

## Build

```bash
./gradlew :kawarimi-core:test :kawarimi-okhttp:testDebugUnitTest :kawarimi-test-kit:test :kawarimi-openapi:test :kawarimi-gradle-plugin:test verifyCorePurity verifyOkHttpNotPublished apiCheck
```

Requires Android SDK for `kawarimi-okhttp` (set `local.properties` `sdk.dir=...`).