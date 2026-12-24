package io.github.novr.kawarimi.okhttp

import io.github.novr.kawarimi.core.KawarimiScenarioTokens
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Rewrites matching requests to [serverOrigin] so they are handled by an external KawarimiServer host.
 * Unmatched hosts and WebSocket upgrades pass through unchanged.
 */
public class KawarimiServerInterceptor(
    serverOrigin: String,
    hosts: Set<String>,
    scenarioIdProvider: ((okhttp3.Request) -> String?)? = null,
) : Interceptor {
    private val scenarioIdProviderFn: ((okhttp3.Request) -> String?)? = scenarioIdProvider
    private val serverUrl =
        serverOrigin.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Invalid serverOrigin: $serverOrigin")
    private val hostsLower: Set<String>
    private val scenarioState = KawarimiScenarioClientState()
    private val normalizeScenarioToken = KawarimiScenarioTokens::normalize

    init {
        require(hosts.isNotEmpty()) { "hosts must not be empty" }
        val path = serverUrl.encodedPath
        require(path.isEmpty() || path == "/") { "serverOrigin must not include a path" }
        require(serverUrl.query == null) { "serverOrigin must not include a query" }
        require(serverUrl.fragment == null) { "serverOrigin must not include a fragment" }
        hostsLower = hosts.map { it.lowercase() }.toSet()
    }

    public fun resetScenario(scenarioId: String) {
        scenarioState.reset(scenarioId)
    }

    public fun resetAllScenarios() {
        scenarioState.resetAll()
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.header("Upgrade")?.equals("websocket", ignoreCase = true) == true) {
            return chain.proceed(request)
        }
        if (request.url.host.lowercase() !in hostsLower) {
            return chain.proceed(request)
        }

        val rewritten =
            request
                .newBuilder()
                .url(
                    request.url
                        .newBuilder()
                        .scheme(serverUrl.scheme)
                        .host(serverUrl.host)
                        .port(serverUrl.port)
                        .build(),
                )
                .removeHeader("Host")
                .let { builder ->
                    if (request.header("Accept-Encoding") == null) {
                        builder.header("Accept-Encoding", "identity")
                    } else {
                        builder
                    }
                }
                .let { builder -> applyScenarioHeaders(builder, request) }
                .build()

        val response = chain.proceed(rewritten)
        recordScenarioFromResponse(rewritten, response)
        return response
    }

    private fun applyScenarioHeaders(
        builder: okhttp3.Request.Builder,
        request: okhttp3.Request,
    ): okhttp3.Request.Builder {
        val explicitScenarioId = normalizeScenarioToken(request.header(KawarimiScenarioHeaders.SCENARIO_ID))
        val scenarioId = explicitScenarioId ?: scenarioIdProviderFn?.invoke(request)?.let(normalizeScenarioToken)
        if (scenarioId == null) return builder
        if (explicitScenarioId == null) {
            builder.header(KawarimiScenarioHeaders.SCENARIO_ID, scenarioId)
        }
        val explicitKawarimiId = normalizeScenarioToken(request.header(KawarimiScenarioHeaders.KAWARIMI_ID))
        if (explicitKawarimiId == null) {
            scenarioState.kawarimiId(scenarioId)?.let { builder.header(KawarimiScenarioHeaders.KAWARIMI_ID, it) }
        }
        return builder
    }

    private fun recordScenarioFromResponse(request: okhttp3.Request, response: Response) {
        val scenarioId =
            normalizeScenarioToken(request.header(KawarimiScenarioHeaders.SCENARIO_ID))
                ?: scenarioIdProviderFn?.invoke(request)?.let(normalizeScenarioToken)
                ?: return
        val nextId = normalizeScenarioToken(response.header(KawarimiScenarioHeaders.NEXT_KAWARIMI_ID))
        if (nextId != null) {
            scenarioState.setKawarimiId(nextId, scenarioId)
        } else {
            scenarioState.reset(scenarioId)
        }
    }
}