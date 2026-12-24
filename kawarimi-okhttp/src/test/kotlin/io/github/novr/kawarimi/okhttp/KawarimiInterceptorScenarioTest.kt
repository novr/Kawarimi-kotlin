package io.github.novr.kawarimi.okhttp

import io.github.novr.kawarimi.core.AtomicRuleStore
import io.github.novr.kawarimi.core.HttpMethod
import io.github.novr.kawarimi.core.KawarimiScenario
import io.github.novr.kawarimi.core.KawarimiScenarioCase
import io.github.novr.kawarimi.core.MockFailureMode
import io.github.novr.kawarimi.core.OverrideRule
import io.github.novr.kawarimi.core.PathMatcher
import io.github.novr.kawarimi.core.RequestMatcher
import io.github.novr.kawarimi.core.StubResponse
import io.github.novr.kawarimi.core.upsertRule
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class KawarimiInterceptorScenarioTest {
    private val server = MockWebServer()
    private val store =
        AtomicRuleStore(
            listOf(
                rule("one").copy(enabled = false),
                rule("two").copy(enabled = false),
                rule("three").copy(enabled = false),
                rule("ordinary", exampleId = "ordinary"),
            ),
        )
    private val events = CopyOnWriteArrayList<MatchEvent>()
    private val interceptor = interceptor { request -> "items".takeIf { request.url.encodedPath.startsWith("/v1/items") } }
    private val client = client(interceptor)

    @BeforeEach
    fun start() = server.start()

    @AfterEach
    fun stop() = server.close()

    @Test
    fun advancesToTheEndAndStartsOver() {
        assertEquals(listOf("one" to "2", "two" to "3", "three" to null, "one" to "2"), List(4) { get() })
        assertEquals(listOf("one", "two", "three", "one"), events.map { it.ruleId })
        assertEquals(0, server.requestCount)
    }

    @Test
    fun resetRestartsOnlyTheGivenScenario() {
        get()
        interceptor.resetScenario("other")
        assertEquals("two", get().first)
        interceptor.resetScenario("items")
        assertEquals("one", get().first)
        interceptor.resetAllScenarios()
        assertEquals("one", get().first)
    }

    @Test
    fun requestHeadersWinOverProviderAndState() {
        assertEquals("two", get(KawarimiScenarioHeaders.KAWARIMI_ID to "2").first)
        assertEquals("one", get(KawarimiScenarioHeaders.SCENARIO_ID to "other").first)
        assertEquals("three", get().first)
    }

    @Test
    fun scenariosAreTrackedSeparately() {
        val other = KawarimiScenarioHeaders.SCENARIO_ID to "other"
        assertEquals(listOf("one", "one", "two", "two"), listOf(get(), get(other), get(other), get()).map { it.first })
    }

    @Test
    fun headerAloneSelectsAScenario() {
        val headerOnly = client(interceptor(provider = null))
        assertEquals("ordinary" to null, get(client = headerOnly))
        assertEquals("one" to "2", get(KawarimiScenarioHeaders.SCENARIO_ID to "items", client = headerOnly))
    }

    @Test
    fun scenarioWinsOverExampleIdAndPriority() {
        store.upsertRule(rule("ordinary", exampleId = "ordinary").copy(priority = 100))
        assertEquals("one", get(KawarimiHeaders.EXAMPLE_ID to "ordinary").first)
    }

    @Test
    fun unansweredStepFallsBackToRulesAndRestarts() {
        get()
        assertEquals("ordinary" to null, get(KawarimiScenarioHeaders.KAWARIMI_ID to "unknown"))
        assertEquals("one", get().first)
    }

    @Test
    fun passthroughRestartsTheProviderScenarioOnly() {
        repeat(2) { server.enqueue(MockResponse(body = "real")) }
        get()
        assertEquals("real" to null, get(path = "/v1/pets"))
        assertEquals("two", get().first)
        assertEquals("real" to null, get(path = "/v1/items/42"))
        assertEquals("one", get().first)
    }

    @Test
    fun failuresKeepTheCurrentStep() {
        val failing =
            rule("two").copy(response = StubResponse.json("two", failureMode = MockFailureMode.CONNECTION_CLOSE))
        store.upsertRule(failing)
        get()
        repeat(2) { assertThrows(IOException::class.java) { get() } }
        store.upsertRule(rule("two"))
        assertEquals("two", get().first)
    }

    @Test
    fun passthroughRemovesScenarioHeaders() {
        server.enqueue(MockResponse(body = "real"))
        get(
            KawarimiScenarioHeaders.SCENARIO_ID to "items",
            KawarimiScenarioHeaders.KAWARIMI_ID to "2",
            "X-A" to "1",
            path = "/v1/pets",
        )
        val headers = server.takeRequest().headers
        assertNull(headers[KawarimiScenarioHeaders.SCENARIO_ID])
        assertNull(headers[KawarimiScenarioHeaders.KAWARIMI_ID])
        assertEquals("1", headers["X-A"])
    }

    @Test
    fun serverInterceptorStillAppliesItsOwnScenario() {
        server.enqueue(MockResponse(body = "server"))
        val redirect =
            KawarimiServerInterceptor(
                serverOrigin = server.url("/").toString().trimEnd('/'),
                hosts = setOf(server.hostName),
                scenarioIdProvider = { "remote" },
            )
        val both = client(interceptor).newBuilder().installKawarimiServer(redirect).build()
        get(KawarimiScenarioHeaders.SCENARIO_ID to "items", path = "/v1/pets", client = both)
        assertEquals("remote", server.takeRequest().headers[KawarimiScenarioHeaders.SCENARIO_ID])
    }

    private fun get(
        vararg headers: Pair<String, String>,
        path: String = "/v1/items",
        client: OkHttpClient = this.client,
    ): Pair<String, String?> {
        val request = Request.Builder().url(server.url(path)).apply { headers.forEach { (name, value) -> header(name, value) } }
        return client.newCall(request.build()).execute().use {
            it.body.string() to it.header(KawarimiScenarioHeaders.NEXT_KAWARIMI_ID)
        }
    }

    private fun client(interceptor: KawarimiInterceptor) = OkHttpClient.Builder().addInterceptor(interceptor).build()

    private fun interceptor(provider: ((Request) -> String?)?) =
        KawarimiInterceptor(
            store,
            onMatched = { events += it },
            scenarios = listOf(scenario("items"), scenario("other")),
            scenarioIdProvider = provider,
        )

    private fun scenario(id: String) =
        KawarimiScenario(
            scenarioId = id,
            initial = "1",
            cases =
                listOf(
                    KawarimiScenarioCase("1", ruleId = "one", next = "2"),
                    KawarimiScenarioCase("2", ruleId = "two", next = "3"),
                    KawarimiScenarioCase("3", ruleId = "three"),
                ),
        )

    private fun rule(id: String, exampleId: String? = null) =
        OverrideRule(
            id = id,
            matcher = RequestMatcher(HttpMethod.GET, PathMatcher.Exact("/v1/items")),
            response = StubResponse.json(id),
            exampleId = exampleId,
        )
}
