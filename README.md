# kawarimi-kotlin

Generates default mock responses from an OpenAPI document at build time, with runtime overrides and contract verification for Kotlin / Android. Inspired by [novr/Kawarimi](https://github.com/novr/Kawarimi/).

## Quick start

```kotlin
// app/build.gradle.kts
plugins {
    id("io.github.novr.kawarimi") version "<version>"
}
kawarimi {
    openApiFile.set(layout.projectDirectory.file("openapi.yaml"))
    packageName.set("com.example.mock")
}
dependencies {
    debugImplementation("io.github.novr.kawarimi:kawarimi-okhttp:<version>")
    testImplementation("io.github.novr.kawarimi:kawarimi-test-kit:<version>")
}
```

```kotlin
val store = AtomicRuleStore(KawarimiSpec.defaultRules())
store.upsertRule(KawarimiSpec.getGreeting(statusCode = 404))
store.upsertRule(KawarimiSpec.getGreeting(example = "empty", host = "api.example.com"))
```

## Modules

- `kawarimi-gradle-plugin` — generates `KawarimiSpec` (operations, default rules, per-operation builders) from OpenAPI
- `kawarimi-openapi` — internal OpenAPI reader shared by the plugin and the test kit, not a stable API
- `kawarimi-core` — pure Kotlin rules, snapshot store, matching
- `kawarimi-okhttp` — OkHttp local mock interceptor, optional KawarimiServer redirect and admin API client (`debug` / `androidTest`)
- `kawarimi-henge` — in-app admin UI for `RuleStore` (`debug`)
- `kawarimi-test-kit` — JVM scenario JSON and OpenAPI checks

See [AGENT.md](AGENT.md) and [docs/integration-android.md](docs/integration-android.md).

## Supported versions

| | Oldest | Newest verified |
|---|---|---|
| Android Gradle Plugin | 8.7.3 | 9.2.1 |
| Gradle | 8.9 | 9.4.1 |
| Kotlin | 2.1.0 | 2.3.21 |
| OkHttp | 4.12.0 | 5.5.1 |
| Android `minSdk` | 21 | |

Libraries target Java 11; the Gradle plugin needs Java 17.

## Build

```bash
./gradlew :kawarimi-core:test :kawarimi-okhttp:testDebugUnitTest :kawarimi-henge:testDebugUnitTest :kawarimi-test-kit:test :kawarimi-openapi:test :kawarimi-gradle-plugin:test :kawarimi-gradle-plugin:validatePlugins verifyCorePurity verifyOkHttpNotPublished :kawarimi-core:apiCheck :kawarimi-okhttp:apiCheck :kawarimi-henge:apiCheck
```

Requires Android SDK for `kawarimi-okhttp` (set `local.properties` `sdk.dir=...`).

## Release

Nothing has been published yet. Pushing a `v<version>` tag runs CI, then uploads a signed bundle to [Maven Central](https://central.sonatype.com/), where it waits for manual approval.

It needs the verified namespace `io.github.novr` and these repository secrets: `SIGNING_KEY` (ASCII-armored private key), `SIGNING_PASSWORD`, `CENTRAL_USERNAME` and `CENTRAL_PASSWORD` (Central Portal user token).

## License

[Apache License 2.0](LICENSE)
