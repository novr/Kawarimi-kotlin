package io.github.novr.kawarimi.okhttp

import io.github.novr.kawarimi.core.AtomicRuleStore
import io.github.novr.kawarimi.core.HttpMethod
import io.github.novr.kawarimi.core.KawarimiRequest
import io.github.novr.kawarimi.core.KawarimiRequestHistoryStore
import io.github.novr.kawarimi.core.KawarimiScenario
import io.github.novr.kawarimi.core.KawarimiScenarioResolution
import io.github.novr.kawarimi.core.KawarimiScenarioResolver
import io.github.novr.kawarimi.core.KawarimiScenarioTokens
import io.github.novr.kawarimi.core.MockFailureMode
import io.github.novr.kawarimi.core.OverrideRule
import io.github.novr.kawarimi.core.RequestMatcher
import io.github.novr.kawarimi.core.RuleStore
import io.github.novr.kawarimi.core.RuleValidator
import io.github.novr.kawarimi.core.Severity
import io.github.novr.kawarimi.core.StubResponse
import io.github.novr.kawarimi.okhttp.internal.RequestRecorder
import io.github.novr.kawarimi.okhttp.internal.SyntheticResponseFactory
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response

/**
 * Answers requests from scenarios, then the enabled rules in [store], then the handlers added with [on].
 * The remaining requests are passed on or fail, depending on [KawarimiUnmatchedBehavior].
 */
public class KawarimiInterceptor private constructor(
    private val store: RuleStore,
    private val onMatched: ((MatchEvent) -> Unit)?,
    private val onHookError: ((Exception) -> Unit)?,
    private val scenarios: List<KawarimiScenario>,
    private val scenarioIdProvider: ((Request) -> String?)?,
    private val unmatched: KawarimiUnmatchedBehavior,
    private val historyStore: KawarimiRequestHistoryStore?,
    private val scenarioState: KawarimiScenarioClientState,
    private val handlers: Map<RequestMatcher, (Request) -> StubResponse>,
) : Interceptor {
    // Handlers are selected by the same matching order as rules.
    private val handlerStore =
        AtomicRuleStore(
            handlers.keys.mapIndexed { index, matcher -> OverrideRule("handler-$index", matcher, StubResponse.empty()) },
        )

    /**
     * @param scenarios flows resolved before the ordinary rules. When not empty, scenario request headers are removed
     * from requests that are passed on.
     * @param scenarioIdProvider selects the scenario of a request without a valid `X-Kawarimi-Scenario-Id` header.
     * Return null for requests outside the flow: a request that its scenario does not answer restarts that scenario.
     * @param unmatched applies to requests that no scenario, rule or handler answers.
     * @param historyStore records the requests that reach this interceptor, except those of the `__kawarimi` admin API.
     * When null, request bodies are left untouched.
     */
    public constructor(
        store: RuleStore,
        onMatched: ((MatchEvent) -> Unit)? = null,
        onHookError: ((Exception) -> Unit)? = null,
        scenarios: List<KawarimiScenario> = emptyList(),
        scenarioIdProvider: ((Request) -> String?)? = null,
        unmatched: KawarimiUnmatchedBehavior = KawarimiUnmatchedBehavior.PASSTHROUGH,
        historyStore: KawarimiRequestHistoryStore? = null,
    ) : this(
        store = store,
        onMatched = onMatched,
        onHookError = onHookError,
        scenarios = scenarios.toList(),
        scenarioIdProvider = scenarioIdProvider,
        unmatched = unmatched,
        historyStore = historyStore,
        scenarioState = KawarimiScenarioClientState(),
        handlers = emptyMap(),
    )

    /**
     * Returns a new interceptor that answers requests matching [matcher] with [handler] when no scenario or enabled
     * rule does. This interceptor is unchanged; both share the rule store, the history and the scenario progress.
     *
     * A handler registered again for an equal [matcher] replaces the previous one. Exceptions from [handler] are not
     * caught, so throw an [IOException] to simulate a network error. `onMatched` is not called for handlers.
     *
     * @throws IllegalArgumentException if [matcher] has an invalid path or host.
     */
    public fun on(
        matcher: RequestMatcher,
        handler: (Request) -> StubResponse,
    ): KawarimiInterceptor =
        KawarimiInterceptor(
            store = store,
            onMatched = onMatched,
            onHookError = onHookError,
            scenarios = scenarios,
            scenarioIdProvider = scenarioIdProvider,
            unmatched = unmatched,
            historyStore = historyStore,
            scenarioState = scenarioState,
            handlers = handlers + (matcher to handler),
        )

    /** Makes the next request of [scenarioId] start from its initial step. */
    public fun resetScenario(scenarioId: String) {
        scenarioState.reset(scenarioId)
    }

    public fun resetAllScenarios() {
        scenarioState.resetAll()
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val recorder = historyStore?.let { RequestRecorder.create(it, request) }
        if (request.header("Upgrade")?.equals("websocket", ignoreCase = true) == true) {
            return handleUnmatched(chain, request, recorder)
        }
        val method = HttpMethod.parseOrNull(request.method) ?: return handleUnmatched(chain, request, recorder)

        val kawarimiRequest =
            KawarimiRequest(
                method = method,
                encodedPath = request.url.encodedPath,
                query = request.url.queryParameterNames.associateWith { name ->
                    request.url.queryParameterValues(name)
                },
                headers =
                    buildMap {
                        request.headers.names().forEach { name ->
                            put(name.lowercase(), request.headers.values(name))
                        }
                    },
                host = request.url.host,
            )

        val scenarioId = scenarioIdOf(request)
        val step = scenarioId?.let { resolveStep(it, request, kawarimiRequest) }
        val match = step?.match ?: store.match(kawarimiRequest)
        if (match != null) {
            val stub = match.rule.response
            val event =
                MatchEvent(
                    ruleId = match.rule.id,
                    snapshotVersion = match.snapshotVersion,
                    method = method,
                    encodedPath = kawarimiRequest.encodedPath,
                    statusCode = stub.statusCode,
                    failureMode = stub.failureMode,
                )
            recorder?.recordMock(match.rule.id, stub)
            return respond(chain, stub, "rule ${match.rule.id}", scenarioId, step?.nextKawarimiId, event)
        }
        val handled = handlerStore.match(kawarimiRequest)?.rule
        if (handled != null) {
            val source = "handler for $method ${kawarimiRequest.encodedPath}"
            val stub =
                try {
                    handlers.getValue(handled.matcher).invoke(request).also {
                        requireValid(handled.copy(response = it), source)
                    }
                } catch (e: Throwable) {
                    recorder?.recordMock(ruleId = null, stub = null)
                    throw e
                }
            recorder?.recordMock(ruleId = null, stub = stub)
            val next = stub.headers.entries.firstOrNull { it.key.equals(KawarimiScenarioHeaders.NEXT_KAWARIMI_ID, true) }
            return respond(chain, stub, source, scenarioId, KawarimiScenarioTokens.normalize(next?.value), event = null)
        }
        val response = handleUnmatched(chain, request, recorder)
        scenarioId?.let { scenarioState.reset(it) }
        return response
    }

    private fun respond(
        chain: Interceptor.Chain,
        stub: StubResponse,
        source: String,
        scenarioId: String?,
        nextKawarimiId: String?,
        event: MatchEvent?,
    ): Response {
        when (stub.failureMode) {
            MockFailureMode.HANG -> {
                dispatchMatched(event)
                hangUntilCanceled(chain)
            }
            MockFailureMode.CONNECTION_CLOSE -> {
                dispatchMatched(event)
                throw IOException("Connection closed by Kawarimi $source")
            }
            null -> Unit
        }
        if (stub.delayMillis > 0) {
            waitWithCancellation(chain, stub.delayMillis)
        }

        val response = SyntheticResponseFactory.create(chain.request(), stub, nextKawarimiId)
        scenarioId?.let { recordStep(it, nextKawarimiId) }
        dispatchMatched(event)
        return response
    }

    private fun requireValid(rule: OverrideRule, source: String) {
        val errors = RuleValidator.validate(listOf(rule)).filter { it.severity == Severity.ERROR }
        require(errors.isEmpty()) {
            "Invalid response from Kawarimi $source: " + errors.joinToString("; ") { "${it.code}: ${it.message}" }
        }
    }

    private fun scenarioIdOf(request: Request): String? {
        if (scenarios.isEmpty()) return null
        return KawarimiScenarioTokens.normalize(request.header(KawarimiScenarioHeaders.SCENARIO_ID))
            ?: KawarimiScenarioTokens.normalize(scenarioIdProvider?.invoke(request))
    }

    private fun resolveStep(
        scenarioId: String,
        request: Request,
        kawarimiRequest: KawarimiRequest,
    ): KawarimiScenarioResolution.Matched? {
        val kawarimiId =
            KawarimiScenarioTokens.normalize(request.header(KawarimiScenarioHeaders.KAWARIMI_ID))
                ?: scenarioState.kawarimiId(scenarioId)
        return KawarimiScenarioResolver.resolve(scenarios, store.currentSnapshot(), kawarimiRequest, scenarioId, kawarimiId)
            as? KawarimiScenarioResolution.Matched
    }

    private fun recordStep(scenarioId: String, nextKawarimiId: String?) {
        if (nextKawarimiId == null) {
            scenarioState.reset(scenarioId)
        } else {
            scenarioState.setKawarimiId(nextKawarimiId, scenarioId)
        }
    }

    private fun handleUnmatched(chain: Interceptor.Chain, request: Request, recorder: RequestRecorder?): Response =
        when (unmatched) {
            KawarimiUnmatchedBehavior.PASSTHROUGH -> {
                val outgoing = withoutConsumedHeaders(request)
                recorder?.proceed(chain, outgoing) ?: chain.proceed(outgoing)
            }
            KawarimiUnmatchedBehavior.FAIL -> {
                recorder?.recordUnmatched()
                throw KawarimiNoStubException(request.method, request.url.host, request.url.encodedPath)
            }
        }

    // Without local scenarios, scenario headers are kept because KawarimiServerInterceptor reads them further down.
    private fun withoutConsumedHeaders(request: Request): Request {
        val consumed = if (scenarios.isEmpty()) listOf(KawarimiHeaders.EXAMPLE_ID) else CONTROL_HEADERS
        if (consumed.all { request.header(it) == null }) return request
        val builder = request.newBuilder()
        consumed.forEach { builder.removeHeader(it) }
        return builder.build()
    }

    private fun hangUntilCanceled(chain: Interceptor.Chain): Nothing {
        while (true) waitWithCancellation(chain, HANG_CHUNK_MILLIS)
    }

    // Call.cancel() does not interrupt the thread, so cancellation is polled.
    private fun waitWithCancellation(chain: Interceptor.Chain, delayMillis: Long) {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(delayMillis)
        while (true) {
            if (chain.call().isCanceled()) throw IOException("Canceled")
            val remaining = deadline - System.nanoTime()
            if (remaining <= 0) return
            try {
                TimeUnit.NANOSECONDS.sleep(minOf(remaining, POLL_INTERVAL_NANOS))
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                throw InterruptedIOException("Interrupted during Kawarimi delay or hang")
            }
        }
    }

    private fun dispatchMatched(event: MatchEvent?) {
        if (onMatched == null || event == null) return
        try {
            onMatched.invoke(event)
        } catch (e: Exception) {
            try {
                onHookError?.invoke(e)
            } catch (_: Exception) {
                // Isolated: hook errors must not affect the response.
            }
        }
    }

    private companion object {
        val CONTROL_HEADERS: List<String> =
            listOf(
                KawarimiHeaders.EXAMPLE_ID,
                KawarimiScenarioHeaders.SCENARIO_ID,
                KawarimiScenarioHeaders.KAWARIMI_ID,
                KawarimiScenarioHeaders.NEXT_KAWARIMI_ID,
            )
        val POLL_INTERVAL_NANOS: Long = TimeUnit.MILLISECONDS.toNanos(50)
        val HANG_CHUNK_MILLIS: Long = TimeUnit.MINUTES.toMillis(1)
    }
}
