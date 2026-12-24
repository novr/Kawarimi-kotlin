# Android integration

## Installation

Add `mavenCentral()` to `pluginManagement.repositories` and `dependencyResolutionManagement.repositories`, then apply the plugin and declare dependencies:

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

OkHttp is not a transitive dependency: the app supplies 4.12 or later. OkHttp 5.5.1 requires `compileSdk` 37 or later.

### Composite build (local development)

`pluginManagement` runs in an isolated script block and cannot reference top-level `val` variables in `settings.gradle.kts`. Declare the plugin `includeBuild` path directly inside `pluginManagement`, and declare the library `includeBuild` separately at the root level:

```kotlin
// settings.gradle.kts
pluginManagement {
    // Specify the path directly; top-level `val` variables are not in scope here.
    includeBuild("../KawarimiKotlin") // Gradle plugin
}

val kawarimiDir = file("../KawarimiKotlin")
if (kawarimiDir.exists()) {
    includeBuild(kawarimiDir) // libraries
}
```

When using a composite build, omit the `<version>` from the plugin and dependency declarations. A composite build also builds this repository, so the host needs Gradle 9.4.1 or later and the same AGP version. Older hosts need the published artifacts.

> **Configuration Cache note:** On a host with Gradle Configuration Cache enabled, an initial composite build may fail in `:kawarimi-gradle-plugin:compileKotlin` (for example with `Unresolved reference 'copy'`). Compile `:kawarimi-gradle-plugin:compileKotlin` once in this repository, or run the host build once with `--no-configuration-cache`.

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
val store = AtomicRuleStore(KawarimiSpec.defaultRules())                          // mock every operation
store.replace(listOf(KawarimiSpec.getGreeting(statusCode = 404)))                 // declared 404 body (or empty if undeclared)
store.upsertRule(KawarimiSpec.getGreeting(example = "empty"))                     // named OpenAPI example
store.upsertRule(KawarimiSpec.getGreeting(body = """{"message":"custom"}"""))     // explicit body override
store.upsertRule(KawarimiSpec.getGreeting(host = "api.example.com"))              // restrict to a single host
KawarimiSpec.operations                                                           // id, method, path, response keys
```

- Default response: lowest 2xx, then `2XX`, `default`, then the lowest other status. JSON is preferred over other media types.
- Response selection: `statusCode` picks the declared response by exact status, then range (`4XX`), then `default`; if none is declared, the body is empty. `example` is looked up only in that response, and an unknown name throws `IllegalArgumentException`. 204, 205 and 304 never get a body from the document.
- Host matching: `host` defaults to `null` (any host). Set it when an `OkHttpClient` is shared across multiple APIs. Use the bare host name, without scheme, port or path; anything else is rejected as `INVALID_HOST`.
- Rule ids: `operationId`, or `operationId@host` when `host` is set. `upsertRule` replaces by id, so after `defaultRules(host = "api.example.com")` pass the same `host` to override a default. Without it the rule is added separately and the host-specific default still wins. Pass `id` to keep several rules for one operation.
- Matching order: higher `priority` first, then rules with a `host`, then more specific path (`Exact` > `Template` > `Prefix`), then registration order. A request can narrow the candidates first; see [Selecting an example per request](#selecting-an-example-per-request).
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

### Hilt / Dagger `Set<Interceptor>` multibinding

Dagger / Hilt `@IntoSet` bindings inject an unordered `Set<Interceptor>`. Convert the set into a deterministically ordered `List<Interceptor>` in the host before calling `withKawarimi`:

```kotlin
val ordered = interceptors
    .sortedBy { interceptorOrder(it) }
    .withKawarimi(kawarimiInterceptor, InterceptorPlacement.Last)
```

### When a host interceptor cannot be referenced as a `Before` / `After` target

If a host-specific interceptor (such as a stub router) lives in a separate flavor or Gradle module and cannot be referenced as `InterceptorPlacement.Before(…::class)` / `After(…::class)`:

- Establish the relative order of host interceptors first when building the `List<Interceptor>`, then place Kawarimi with `InterceptorPlacement.Last` / `First` or relative to a shared interceptor class visible to the binding module (for example, a logging or auth interceptor).
- Remember that interceptors placed after `KawarimiInterceptor` do not run on a match: place interceptors that should still observe mocked calls before Kawarimi, and interceptors that should be bypassed on a match after it.

## KawarimiServer redirect

Point selected API hosts at a [KawarimiServer](https://github.com/novr/Kawarimi) sidecar (managed from macOS Henge). Install **after** `KawarimiInterceptor` when both are used:

```kotlin
OkHttpClient.Builder()
    .installKawarimi(KawarimiInterceptor(store), InterceptorPlacement.Last)
    .installKawarimiServer(
        KawarimiServerInterceptor(
            serverOrigin = "http://10.0.2.2:8080", // emulator → host machine
            hosts = setOf("api.example.com"),
        ),
    )
```

On a physical device, run `adb reverse tcp:8080 tcp:8080` (or your server port) and use `http://127.0.0.1:8080`. Allow cleartext HTTP in the **debug** manifest only (`android:usesCleartextTraffic` or a `networkSecurityConfig`).

`serverOrigin` is scheme + host + port only (no path or query). Redirect matching uses the request **hostname** only (not the URL port); any port on a listed host is rewritten to `serverOrigin`. Requests whose host is not listed pass through unchanged. The interceptor strips a caller-supplied `Host` header and sets `Accept-Encoding: identity` when absent so upstream forwarding does not confuse OkHttp decompression.

Limitations aligned with KawarimiServer:

- Only OpenAPI-registered operations are mocked or forwarded; other paths on the same host typically return 404 from the sidecar.
- `Authorization` and other headers are sent to the sidecar; cookies for the original host are not added by `CookieJar`.
- Optional `scenarioIdProvider` adds `X-Kawarimi-Scenario-Id` / `X-Kawarimi-Id` on redirected requests; call `resetScenario` / `resetAllScenarios` from tests.

### Controlling KawarimiServer

`KawarimiApiClient` calls the server's admin API (`{baseUrl}/__kawarimi/*`), for example to set up a response in a test and check what the server received:

```kotlin
val admin = KawarimiApiClient("http://10.0.2.2:8080/v1")

admin.configure(MockOverride(path = "/v1/items", method = "GET", statusCode = 503))
// ... run the code under test ...
val received = admin.fetchRequests(path = "/v1/items", method = "GET")

admin.reset()
admin.clearRequests()
```

| Method | Admin route |
|---|---|
| `fetchSpec` | `GET spec` |
| `fetchOverrides` | `GET status` |
| `fetchScenarios` | `GET scenarios` |
| `configure` / `removeOverride` | `POST configure` / `POST remove` |
| `reset` | `POST reset` |
| `reload` | `POST reload` |
| `fetchRequests` / `clearRequests` | `GET requests` / `DELETE requests` |

- `baseUrl` includes the path prefix that the server uses for the API, unlike `serverOrigin` above.
- Calls block. On Android, make them off the main thread.
- Pass an `OkHttpClient` only if you need custom settings, and not one with Kawarimi interceptors: they could answer, redirect or reject admin requests.
- `configure`, `removeOverride` and `reset` return the server's overrides after the change. To change a fetched override, use `copy(...)` so that its `rowId` is kept.
- If several enabled overrides match a request, the server prefers the lowest status code, so disable or remove a `200` override before relying on a `503` one.
- Changes affect every client of the server, and a file-backed server normally saves them to `kawarimi.json`. `reset` then **deletes all saved overrides**.
- `reset` does not affect scenario progress or recorded requests. Use `resetAllScenarios` and `clearRequests` for those.
- `KawarimiApiException` has the `statusCode` and `body` of a rejected or unreadable response. `fetchRequests` and `clearRequests` normally fail with 404 if the server has no request history.
- The client works with the server only. It does not read or change a local `RuleStore`.
- `kawarimi-okhttp` brings `kotlinx-serialization-json` into the build types that use it.

### Manual smoke with KawarimiServer

1. Run [KawarimiServer](https://github.com/novr/Kawarimi) on a Mac (Henge) with the same OpenAPI document as the app.
2. Point the debug app at the sidecar (`installKawarimiServer`, emulator `10.0.2.2` or `adb reverse` on device).
3. Call an API whose host is listed in `hosts`; confirm traffic hits the server (logs or Henge on macOS).
4. Exercise a scenario that returns `X-Next-Kawarimi-Id` and send a follow-up request; confirm the client sends `X-Kawarimi-Id` without extra app code.

## Selecting an example per request

When several enabled rules match a request, send `X-Kawarimi-Example-Id` to choose one by its `exampleId`. Generated builders set `exampleId` from `example`. Pass `id` as well, otherwise the rule replaces the default one:

```kotlin
val store = AtomicRuleStore(KawarimiSpec.defaultRules())
store.upsertRule(KawarimiSpec.listItems(example = "empty", id = "listItems-empty"))

Request.Builder()
    .url("https://api.example.com/v1/items")
    .header(KawarimiHeaders.EXAMPLE_ID, "empty") // without it, the default rule answers
    .build()
```

- As in upstream Kawarimi, the header is applied before the matching order, so a matching `exampleId` wins even over a rule with a higher `priority` or a more specific path.
- Values are case-sensitive and surrounding whitespace is ignored. A blank header does nothing, and if no candidate has the requested `exampleId`, the header is ignored.
- `__default` selects rules without an `exampleId`, including those from `defaultRules()`. Do not use it as an example name in the document.
- For a hand-written rule, set `OverrideRule.exampleId`, or `"exampleId"` in scenario JSON.
- OkHttp rejects non-ASCII header values, so examples with such names need a rule with an ASCII `exampleId`.
- `KawarimiInterceptor` removes this header from requests it does not answer, so with the order above KawarimiServer does not receive it. With `KawarimiServerInterceptor` alone, it does.

## Multi-step scenarios

A scenario answers successive requests with different rules, without KawarimiServer. Each case names the rule that answers a step and the `next` step:

```kotlin
val store = AtomicRuleStore(KawarimiSpec.defaultRules())
store.upsertRule(KawarimiSpec.listItems(example = "empty", id = "items-empty").copy(enabled = false))
store.upsertRule(KawarimiSpec.listItems(statusCode = 500, id = "items-error").copy(enabled = false))

val interceptor = KawarimiInterceptor(
    store,
    scenarios = listOf(
        KawarimiScenario(
            scenarioId = "items",
            initial = "empty",
            cases = listOf(
                KawarimiScenarioCase(kawarimiId = "empty", ruleId = "items-empty", next = "error"),
                KawarimiScenarioCase(kawarimiId = "error", ruleId = "items-error"), // no next: starts over
            ),
        ),
    ),
    scenarioIdProvider = { request -> "items".takeIf { request.url.encodedPath == "/v1/items" } },
)
interceptor.resetScenario("items") // or resetAllScenarios(), for example between tests
```

Headers and transitions follow upstream Kawarimi:

| Header | Direction | Role |
|---|---|---|
| `X-Kawarimi-Scenario-Id` | Request | Selects the scenario; wins over `scenarioIdProvider` |
| `X-Kawarimi-Id` | Request | Selects the step; wins over the recorded one |
| `X-Next-Kawarimi-Id` | Response | The next step; absent at the end of the flow |

- The interceptor records the next step itself, so the app does not have to send these headers.
- A step comes before `X-Kawarimi-Example-Id` and the matching order, and uses its rule even if that rule is disabled. Keep step rules disabled so that they do not answer requests outside the flow.
- Return null from `scenarioIdProvider` for requests outside the flow. If the scenario has no case for a request, the ordinary rules answer it, or it goes to the network, and **the scenario starts over**.
- Cases may share a `kawarimiId` when their rules match different requests. All conditions of the rule apply, including `host`, `query` and path templates.
- Concurrent requests of one scenario share its state; the last response wins. A step that fails through `failureMode` or is canceled does not advance.
- With `scenarios` set, scenario headers are removed from requests the interceptor does not answer, so a later `KawarimiServerInterceptor` does not receive them. Its own `scenarioIdProvider` still works.
- Mistakes such as an unknown rule id cause a fallback, not an error. Check with `KawarimiScenarioValidator.validate(scenarios, rules)`. Removing a step rule from the store, for example with **Reset** in the admin UI, has the same effect.

In scenario JSON (JVM only), use the upstream scenario format with the existing `rules`:

```json
{
  "schemaVersion": 1,
  "rules": [
    { "rowId": "items-empty", "method": "GET", "path": "/v1/items", "statusCode": 200, "contentType": "application/json", "body": "[]", "isEnabled": false },
    { "rowId": "items-error", "method": "GET", "path": "/v1/items", "statusCode": 500, "isEnabled": false }
  ],
  "scenarios": [
    {
      "scenarioId": "items",
      "initial": "empty",
      "cases": [
        { "kawarimiId": "empty", "next": "error", "rowId": "items-empty", "endpoint": { "method": "GET", "path": "/v1/items" } },
        { "kawarimiId": "error", "rowId": "items-error" }
      ]
    }
  ]
}
```

`endpoint` is optional here; if present, it must match the rule. A scenario has either `cases` or `ruleIds`, not both. `KawarimiAssertions.assertScenarios` checks the steps, and `ScenarioDocument.stepScenarios` returns them for `KawarimiInterceptor`; put `ScenarioDocument.rules` in the store.

## Blocking the network

By default, a request that nothing answers goes to the network. Set `unmatched` to fail it instead:

```kotlin
val interceptor = KawarimiInterceptor(store, unmatched = KawarimiUnmatchedBehavior.FAIL)
```

- As with upstream `KawarimiStubMiddleware`, this interceptor then never passes a request on. An unanswered request throws `KawarimiNoStubException`, an `IOException`, so `enqueue` reports it to `onFailure`.
- WebSocket upgrades and methods Kawarimi does not support, such as `PROPFIND`, always fail. Use a separate client for WebSockets.
- The behavior is fixed when the interceptor is created. To reach the network, build the client without it or with the default `PASSTHROUGH`.
- Only requests that reach this interceptor are blocked. Interceptors before it can still make their own calls, for example to refresh a token.
- A later `KawarimiServerInterceptor` receives nothing, so do not combine it with `FAIL`.

## Answering dynamically

Register a handler with `on` to build the response from the request:

```kotlin
val store = AtomicRuleStore(KawarimiSpec.defaultRules())
store.setRuleEnabled("listItems", false) // otherwise the default rule answers first

val interceptor = KawarimiInterceptor(store, unmatched = KawarimiUnmatchedBehavior.FAIL)
    .on(KawarimiSpec.listItems().matcher) { request -> // okhttp3.Request
        StubResponse.json("""{"page":"${request.url.queryParameter("page")}"}""")
    }
```

- As upstream, the order is: scenario, enabled rule, handler, then `unmatched`. **An enabled rule, including one from `defaultRules()`, hides the handler**, so disable or remove it.
- `on` returns a new interceptor and leaves the original unchanged, so install the returned one. Registering an equal matcher again replaces its handler.
- Any `RequestMatcher` works, for example one with `query`, `headers` or `host`. When several handlers match, they follow the [matching order](#generated-code) of rules.
- `delayMillis` and `failureMode` of the returned `StubResponse` apply. An invalid response, such as a body without a `contentType`, throws `IllegalArgumentException`.
- Exceptions from a handler are not caught. Throw an `IOException` to simulate a network error; with `enqueue`, any other exception crashes an Android app.
- Handlers run on the calling thread, or on a `Dispatcher` thread with `enqueue`, possibly at the same time.
- In a scenario, a handler can add an `X-Next-Kawarimi-Id` response header to set the next step. Without it, the scenario starts over.
- `onMatched` is not called for handlers, and the admin UI does not list them. Switching a mock on in the UI hides the handler. Disable the same rule in `resetRules`, otherwise **Reset** enables it again.

## Simulating network failures

Set `failureMode` on a stub, or on a generated builder, to fail the call instead of answering it:

```kotlin
store.upsertRule(KawarimiSpec.listItems(failureMode = MockFailureMode.CONNECTION_CLOSE))
```

| `MockFailureMode` | Scenario JSON | Behavior |
|---|---|---|
| `HANG` | `"failureMode": "hang"` | Never responds. Ends when the call is canceled, `callTimeout` expires or the thread is interrupted |
| `CONNECTION_CLOSE` | `"failureMode": "connectionClose"` | Throws `IOException` immediately |

- Names and precedence follow upstream Kawarimi: `failureMode` wins over `delayMillis`, and `statusCode` is still required.
- `readTimeout` does not end a hang, and OkHttp's `callTimeout` is off by default. Set `callTimeout` or cancel the call; otherwise a hang never ends.
- `onMatched` runs just before the failure starts, with `MatchEvent.failureMode` set. `MatchEvent.statusCode` is then the configured status, not one the client received.

## Recording requests

Pass a `KawarimiRequestHistoryStore` to record the requests that reach the interceptor, for example to check in a test what the app sent:

```kotlin
val history = KawarimiRequestHistoryStore() // keeps the latest 500 requests
val interceptor = KawarimiInterceptor(store, historyStore = history)

// ... run the code under test ...

val created = history.requests(path = "/v1/items", method = "POST").single()
assertEquals("""{"name":"apple"}""", created.body)
history.clear() // for example between tests
```

| Answered by | `action` | `matchedRuleId` | `responseStatusCode` |
|---|---|---|---|
| Scenario or rule | `MOCK` | The rule | The stub's; null with `failureMode` |
| Handler | `MOCK` | null | The stub's; null with `failureMode` or if the handler fails |
| Nothing, with `PASSTHROUGH` | `PASSTHROUGH` | null | The received one; null if the call fails |
| Nothing, with `FAIL` | `UNMATCHED` | null | null |

- `requests` combines its filters `ruleId`, `path` and `method`. `path` is the exact encoded path, not a template.
- Mocks are recorded before their delay or failure, other requests when they end. Sort by `timestampMillis` for the order in which they were received.
- `authorization`, `proxy-authorization`, `cookie` and `set-cookie` headers are stored as `[redacted]`. **Other headers, query items and bodies are stored as they are**, so do not log or upload the history if they can contain secrets.
- Headers added after this interceptor are not recorded. These include cookies from OkHttp's `CookieJar` and the `Content-Type` of a `RequestBody`.
- `body` is UTF-8 text of up to 1 MiB, and null for binary and duplex bodies. When a request is passed on, only the bytes actually sent are recorded.
- If a handler reads a one-shot body, that body can no longer be recorded, so `body` is null.
- To observe a request that is passed on, its body is wrapped. A later interceptor that checks the type, such as `body is FormBody`, no longer recognizes it, and `response.request.body` is the wrapper too. Place that interceptor before Kawarimi, or do not set `historyStore`.
- The history is in memory only. If the app sends many large bodies, lower `maxEntries`.
- `__kawarimi` admin requests are not recorded. Resetting rules or scenarios does not clear the history.

## In-app admin UI (`kawarimi-henge`)

```kotlin
dependencies {
    debugImplementation("io.github.novr.kawarimi:kawarimi-henge:<version>")
}

// From a debug menu:
KawarimiHenge.show(
    activity = this,
    store = debugRuleStore,
    catalog = KawarimiSpec.catalog,
    resetRules = KawarimiSpec.defaultRules(),
    host = null, // must match host passed to defaultRules() when filtering by host
    scenarios = scenarios, // optional: the list passed to KawarimiInterceptor
)
```

To refresh app screens after a change, pass either optional callback to `show`:

```kotlin
onRulesChanged = { viewModel.refresh() }, // after every change made in the dialog
onDismiss = { viewModel.refresh() }, // once, when the dialog closes
```

Both run on the main thread, so start network calls asynchronously. `onRulesChanged` is not throttled and does not report changes made to the store outside the dialog. `onDismiss` runs even if nothing changed, but is not guaranteed when the `Activity` is destroyed (for example, on rotation) while the dialog is open.

The UI lists OpenAPI operations from `KawarimiSpec.catalog`, toggles mocks, selects response examples, edits responses, and enables or disables the rules of a scenario. It does not talk to KawarimiServer.

To find an operation, type part of its method, path or `operationId`. Matching ignores case and, as in upstream Kawarimi, compares the whole text with each field separately, so search for `/v1/items` or `get` rather than `GET /v1/items`. Rows do not show the `operationId`. "Other rules" are searched by method, path and rule id, and scenarios by id and description. **Reset** keeps the search text.

### Editing a response

**Edit** changes the status, delay, `failureMode` and body of a rule, including those under "Other rules". The rule keeps its id, matcher, priority, `exampleId`, headers, content type and on/off state. An operation without a rule gets an enabled one.

- Invalid JSON is only a warning, as in upstream Kawarimi. Errors reported by `RuleValidator`, such as a body on 204 or a delay over 30,000 ms, prevent saving.
- An empty body is sent as it is; it does not bring back the example from the document. To go back, select a documented response instead of "Custom".
- A body without a content type is sent as `application/json`.
- Switching a mock off and on keeps the edit. Selecting a documented response replaces the status and body and clears `failureMode`, but keeps the delay.
- Edits live in the rule store only. **Reset** discards them.

### Enabling a scenario

**Enable** and **Disable** switch the rules that a scenario references. As in upstream Kawarimi, they do not start the scenario: `scenarioIdProvider` or the request header does, and steps play even if their rules are disabled. They change what answers requests **outside** the flow.

- **Enable** switches on one rule per matcher, preferably the one of the `initial` step, and switches off the other rules with an equal matcher. Rules with a different `host`, `query` or `headers` are left alone.
- **Disable** switches off every rule the scenario references. For each matcher left without an enabled rule, it switches the other rules that `resetRules` has enabled back on, even if you had switched them off by hand. A rule that is still on, such as one from another scenario, keeps answering instead. If neither exists, requests go to the network, or fail with `FAIL`.
- Steps whose rule is not in the store are shown as "no rule" and skipped. Include the step rules in `resetRules`, otherwise **Reset** removes them.
- The step that the interceptor has reached does not change. Use `resetScenario` to start over.

### Rule store and reset

Pass `show` the same `MutableRuleStore` instance that `KawarimiInterceptor` uses. Changes made to a separate instance never reach requests.

**Reset** replaces every rule in the store with `resetRules`, so pass the rules the store starts with:

| Store starts as | `resetRules` |
|---|---|
| `AtomicRuleStore()` (passthrough) | `emptyList()` |
| `AtomicRuleStore(KawarimiSpec.defaultRules(host = apiHost))` | `KawarimiSpec.defaultRules(host = apiHost)` |

With a passthrough start, `resetRules = KawarimiSpec.defaultRules()` makes Reset mock every operation instead of restoring passthrough.

### Choosing `host`

Rules created by the UI match only when `host` is `null` or equals the URL host that `KawarimiInterceptor` receives:

- An interceptor **before** Kawarimi that rewrites the URL to a local stub or sidecar: rules see the rewritten host.
- An interceptor **after** Kawarimi that rewrites it, such as `KawarimiServerInterceptor` in the order above: rules see the original host.

Use `null` when the client calls a single API or the host varies by environment. Name the host when the client is shared by APIs whose methods and paths can overlap.

Pass the same `host` to `defaultRules()` and `show`. It is part of the rule id, so with a different value the existing rules appear under "Other rules" and the operation switches do not control them.

### Activity and refreshing the screen

`show` opens an `AlertDialog`, so call it on the main thread from an `Activity` that is currently displayed. A debug-only `Activity` in `src/debug`, separate from the main screen, works as long as it runs in the same process and uses the same store.

Rule changes apply to the next request. Henge does not refetch or redraw app screens: the host must call the affected API again, for example when the screen resumes or from a manual refresh.

### Large catalogs

`KawarimiSpec.catalog` is a `lazy` property, and its first access can be slow for a large OpenAPI document. Avoid making that access on the main thread, for example when a debug tab first opens. Load it in the background instead:

```kotlin
// In the debug Activity:
thread { // kotlin.concurrent.thread
    val catalog = KawarimiSpec.catalog
    val resetRules = KawarimiSpec.defaultRules()
    runOnUiThread {
        if (!isFinishing && !isDestroyed) {
            KawarimiHenge.show(this, debugRuleStore, catalog, resetRules)
        }
    }
}
```

This does not remove all of the delay: `show` still builds the rules and a row for every operation on the main thread.

## Release isolation task

The Gradle plugin automatically registers `verifyReleaseHasNoKawarimi` on Android projects. Run it in CI:

```bash
./gradlew :app:verifyReleaseHasNoKawarimi
```

It checks the compile and runtime classpaths of every variant whose build type is not in `kawarimi.buildTypes`, including product flavors and custom build types, and fails if any contains an `io.github.novr.kawarimi` artifact (including via composite builds). It also fails if there is no variant to check.

## Contract check

Generated rules follow the document. Check hand-written rules in `src/testDebug`:

```kotlin
KawarimiAssertions.assertRulesAligned(customRules, Path.of("openapi.yaml"))
```

Pass `basePath` when the OpenAPI `servers` have different base paths.

## Known limitations

- Synthetic responses bypass OkHttp internals: no `Authenticator`, redirects, cookies, cache or gzip.
- Interceptors placed after Kawarimi do not run on a match.
- A delayed or hanging rule blocks its thread and, with `enqueue`, a `Dispatcher` slot. `callTimeout` applies, `readTimeout` does not.
- Scenario JSON is JVM only; on a device, define rules in Kotlin.
- OpenAPI path items with `$ref`, their own `servers` or TRACE are not verified and are reported as warnings.
