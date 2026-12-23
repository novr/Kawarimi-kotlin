# Android integration

## Composite build

```kotlin
// settings.gradle.kts
pluginManagement {
    includeBuild("../KawarimiKotlin") // Gradle plugin
}
includeBuild("../KawarimiKotlin") // libraries
```

```kotlin
// app/build.gradle.kts
plugins {
    id("io.github.novr.kawarimi")
}
kawarimi {
    openApiFile.set(layout.projectDirectory.file("openapi.yaml"))
    packageName.set("com.example.mock")
}
dependencies {
    debugImplementation("io.github.novr.kawarimi:kawarimi-okhttp")
    testImplementation("io.github.novr.kawarimi:kawarimi-test-kit")
}
```

A composite build also builds this repository, so the host needs Gradle 9.4.1 or later and the same AGP version. Older hosts need the published artifacts.

OkHttp is not a transitive dependency: the app supplies 4.12 or later. OkHttp 5.5.1 requires `compileSdk` 37 or later.

For a custom build type that uses kawarimi, add the dependency to its configuration and a fallback:

```kotlin
buildTypes {
    create("staging") { matchingFallbacks += "debug" }
}
kawarimi { buildTypes.add("staging") }
dependencies {
    "stagingImplementation"("io.github.novr.kawarimi:kawarimi-okhttp")
}
```

## Generated code

The plugin adds `KawarimiSpec` to the `debug` build type only. Use it from `src/debug` and `src/testDebug`, never from `src/main`. Set `buildTypes` for other build types, and `basePath` if the document's `servers` have different base paths.

```kotlin
val store = AtomicRuleStore(KawarimiSpec.defaultRules())           // mock every operation
store.replace(listOf(KawarimiSpec.getGreeting(statusCode = 500)))  // mock one, the rest is real
store.upsertRule(KawarimiSpec.getGreeting(body = """{"message":"custom"}"""))
KawarimiSpec.operations                                            // id, method, path, response keys
```

- Response: lowest 2xx, then `2XX`, `default`, then the lowest other status. JSON is preferred over other media types.
- Body: `examples`, then `example`, then a value synthesized from `schema`.
- The build logs a `kawarimi:` warning for whatever cannot be expanded: external `$ref`, own `servers`, TRACE, path segments such as `{name}.json`, a non-JSON body without an example, or a schema that expands to more than 5,000 values.

## Kotlin/JVM projects

With `org.jetbrains.kotlin.jvm`, the code goes to the `test` source set. The plugin adds no dependencies, so declare them for that source set:

```kotlin
kawarimi {
    openApiFile.set(layout.projectDirectory.file("openapi.yaml"))
    // sourceSet.set("main") for a module that only holds mocks
}
dependencies {
    testImplementation("io.github.novr.kawarimi:kawarimi-core")
}
```

## Debug / release bindings

- `src/release/.../KawarimiBinding.kt`: no-op list passthrough (no kawarimi imports).
- `src/debug/.../KawarimiBinding.kt`: shared `AtomicRuleStore`, `KawarimiInterceptor`, and `interceptors.withKawarimi(..., InterceptorPlacement.Last)`.

## Interceptor order

`withKawarimi` / `installKawarimi` only fix Kawarimi position relative to a target. Reorder the host `List<Interceptor>` when other interceptors need a global order.

## Release isolation task

Copy `verifyReleaseHasNoKawarimi` from [verification/host-app/app/build.gradle.kts](../verification/host-app/app/build.gradle.kts) into the host app and run it in CI.

It must inspect `moduleVersion`, not only `ModuleComponentIdentifier`: a composite build resolves kawarimi as a project, which the latter misses.

## Contract check

Generated rules follow the document. Check hand-written rules in `src/testDebug`:

```kotlin
KawarimiAssertions.assertRulesAligned(customRules, Path.of("openapi.yaml"))
```

Pass `basePath` when the OpenAPI `servers` have different base paths.

## Known limitations

- Synthetic responses bypass OkHttp internals: no `Authenticator`, redirects, cookies, cache or gzip.
- Interceptors placed after Kawarimi do not run on a match.
- A delayed rule blocks its thread and, with `enqueue`, a `Dispatcher` slot. `callTimeout` applies, `readTimeout` does not.
- Scenario JSON is JVM only; on a device, define rules in Kotlin.
- OpenAPI path items with `$ref`, their own `servers` or TRACE are not verified and are reported as warnings.
