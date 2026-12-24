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
import io.github.novr.kawarimi.core.setRuleEnabled
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.Buffer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class KawarimiInterceptorStubTest {
    private val server = MockWebServer()
    private val store = AtomicRuleStore()
    private val events = CopyOnWriteArrayList<MatchEvent>()
    private val strict =
        KawarimiInterceptor(store, onMatched = { events += it }, unmatched = KawarimiUnmatchedBehavior.FAIL)

    @BeforeEach
    fun start() = server.start()

    @AfterEach
    fun stop() = server.close()

    @Test
    fun unmatchedRequestFailsWithoutServer() {
        store.replace(listOf(rule("rule")))
        assertEquals("rule", strict.get())
        val error = assertThrows(KawarimiNoStubException::class.java) { strict.get("/v1/pets?token=secret") }
        assertEquals(listOf("GET", server.hostName, "/v1/pets"), listOf(error.method, error.host, error.encodedPath))
        assertFalse(error.message!!.contains("secret"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun unmatchedRequestIsReportedToOnFailure() {
        val failure = CompletableFuture<IOException>()
        client(strict).newCall(request()).enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    failure.complete(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.close()
                    failure.completeExceptionally(AssertionError("Unexpected response"))
                }
            },
        )
        assertInstanceOf(KawarimiNoStubException::class.java, failure.get(5, TimeUnit.SECONDS))
    }

    @Test
    fun unknownMethodAndWebSocketFailEvenIfARuleAndHandlerMatchThePath() {
        store.replace(listOf(rule("rule")))
        val interceptor = strict.on(ITEMS) { StubResponse.json("handler") }
        val propfind = request().newBuilder().method("PROPFIND", null).build()
        assertThrows(KawarimiNoStubException::class.java) { interceptor.send(propfind) }

        val failure = CompletableFuture<Throwable>()
        client(interceptor).newWebSocket(
            request(),
            object : WebSocketListener() {
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    failure.complete(t)
                }
            },
        )
        assertInstanceOf(KawarimiNoStubException::class.java, failure.get(5, TimeUnit.SECONDS))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun enabledRuleWinsOverHandler() {
        store.replace(listOf(rule("rule")))
        val interceptor = strict.on(ITEMS) { StubResponse.json("handler") }
        assertEquals("rule", interceptor.get())
        store.setRuleEnabled("rule", false)
        assertEquals("handler", interceptor.get())
        assertEquals(listOf("rule"), events.map { it.ruleId })
    }

    @Test
    fun handlerAlsoWorksWithPassthrough() {
        server.enqueue(MockResponse(body = "real"))
        val interceptor = KawarimiInterceptor(store).on(ITEMS) { StubResponse.json("handler") }
        assertEquals("handler", interceptor.get())
        assertEquals("real", interceptor.get("/v1/pets"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun onReturnsACopyAndTheLastRegistrationWins() {
        val first = strict.on(ITEMS) { StubResponse.json("1") }
        val second = first.on(RequestMatcher(HttpMethod.GET, PathMatcher.Exact("/v1/items"))) { StubResponse.json("2") }
        assertThrows(KawarimiNoStubException::class.java) { strict.get() }
        assertEquals("1", first.get())
        assertEquals("2", second.get())
    }

    @Test
    fun overlappingHandlersFollowTheRuleOrder() {
        fun matcher(path: PathMatcher, host: String? = null) = RequestMatcher(HttpMethod.GET, path, host = host)
        val interceptor =
            strict
                .on(matcher(PathMatcher.Prefix("/v1"))) { StubResponse.json("prefix") }
                .on(matcher(PathMatcher.Template("/v1/items/{id}"))) { StubResponse.json("template") }
                .on(matcher(PathMatcher.Exact("/v1/items/search"))) { StubResponse.json("exact") }
                .on(matcher(PathMatcher.Prefix("/v1/pets"), server.hostName)) { StubResponse.json("host") }
                .on(matcher(PathMatcher.Exact("/v1/pets"))) { StubResponse.json("no host") }
        assertEquals("exact", interceptor.get("/v1/items/search"))
        assertEquals("template", interceptor.get("/v1/items/42"))
        assertEquals("prefix", interceptor.get("/v1/orders"))
        assertEquals("host", interceptor.get("/v1/pets"))
    }

    @Test
    fun handlerReadsQueryAndBody() {
        val interceptor =
            strict.on(RequestMatcher(HttpMethod.POST, PathMatcher.Exact("/v1/items"))) { request ->
                val body = Buffer().also { request.body!!.writeTo(it) }.readUtf8()
                StubResponse.json("${request.url.queryParameter("page")}:$body", statusCode = 201)
            }
        val post = request("/v1/items?page=2").newBuilder().post("payload".toRequestBody()).build()
        client(interceptor).newCall(post).execute().use {
            assertEquals(201, it.code)
            assertEquals("2:payload", it.body.string())
            assertEquals(KawarimiHeaders.OVERRIDE_VALUE, it.header(KawarimiHeaders.OVERRIDE_NAME))
        }
    }

    @Test
    fun handlerExceptionPropagates() {
        val failure = IllegalStateException("boom")
        val interceptor = strict.on(ITEMS) { throw failure }
        assertEquals("boom", assertThrows(IllegalStateException::class.java) { interceptor.get() }.message)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun handlerDelayAndFailureModeApply() {
        val delayed = strict.on(ITEMS) { StubResponse.json("late", delayMillis = 200) }
        val started = System.nanoTime()
        assertEquals("late", delayed.get())
        assertTrue(System.nanoTime() - started >= TimeUnit.MILLISECONDS.toNanos(200))

        val closed = strict.on(ITEMS) { StubResponse.json("{}", failureMode = MockFailureMode.CONNECTION_CLOSE) }
        val error = assertThrows(IOException::class.java) { closed.get() }
        assertTrue(error.message!!.contains("handler for GET /v1/items"), error.message)
    }

    @Test
    fun cancelEndsAHangingHandlerResponse() {
        val entered = CompletableFuture<Unit>()
        val interceptor =
            strict.on(ITEMS) {
                entered.complete(Unit)
                StubResponse.json("{}", failureMode = MockFailureMode.HANG)
            }
        val call = client(interceptor).newCall(request())
        val result = CompletableFuture.supplyAsync { call.execute().close() }
        entered.get(5, TimeUnit.SECONDS)
        call.cancel()
        val error = assertThrows(ExecutionException::class.java) { result.get(5, TimeUnit.SECONDS) }
        assertInstanceOf(IOException::class.java, error.cause)
    }

    @Test
    fun invalidHandlerInputIsRejected() {
        val noContentType = strict.on(ITEMS) { StubResponse(200, "x".toByteArray()) }
        val error = assertThrows(IllegalArgumentException::class.java) { noContentType.get() }
        assertTrue(error.message!!.contains("MISSING_CONTENT_TYPE"), error.message)
        assertThrows(IllegalArgumentException::class.java) {
            strict.on(RequestMatcher(HttpMethod.GET, PathMatcher.Exact("v1/items"))) { StubResponse.empty() }
        }
    }

    @Test
    fun scenarioWinsOverHandlerAndHandlerSetsTheNextStep() {
        store.replace(listOf(rule("one").copy(enabled = false), rule("two").copy(enabled = false)))
        val base = scenarioInterceptor()
        var next: String? = "2"
        val interceptor =
            base.on(ANY_ITEM) {
                val headers = next?.let { mapOf(KawarimiScenarioHeaders.NEXT_KAWARIMI_ID.lowercase() to it) }.orEmpty()
                StubResponse(200, "handler".toByteArray(), "text/plain", headers)
            }
        assertEquals("handler", interceptor.get("/v1/items/42"))
        assertEquals("two", interceptor.get())
        assertEquals("one", interceptor.get())
        next = null
        assertEquals("handler", interceptor.get("/v1/items/42"))
        assertEquals("one", interceptor.get())
        base.resetScenario("items")
        assertEquals("one", interceptor.get())
    }

    @Test
    fun missingStubKeepsTheCurrentStep() {
        store.replace(listOf(rule("one").copy(enabled = false), rule("two").copy(enabled = false)))
        val interceptor = scenarioInterceptor()
        assertEquals("one", interceptor.get())
        assertThrows(KawarimiNoStubException::class.java) { interceptor.get("/v1/items/42") }
        assertEquals("two", interceptor.get())
    }

    private fun scenarioInterceptor() =
        KawarimiInterceptor(
            store,
            scenarios =
                listOf(
                    KawarimiScenario(
                        scenarioId = "items",
                        initial = "1",
                        cases =
                            listOf(
                                KawarimiScenarioCase("1", ruleId = "one", next = "2"),
                                KawarimiScenarioCase("2", ruleId = "two"),
                            ),
                    ),
                ),
            scenarioIdProvider = { "items" },
            unmatched = KawarimiUnmatchedBehavior.FAIL,
        )

    private fun client(interceptor: KawarimiInterceptor) = OkHttpClient.Builder().addInterceptor(interceptor).build()

    private fun request(path: String = "/v1/items") = Request.Builder().url(server.url(path)).build()

    private fun KawarimiInterceptor.get(path: String = "/v1/items"): String = send(request(path))

    private fun KawarimiInterceptor.send(request: Request): String =
        client(this).newCall(request).execute().use { it.body.string() }

    private fun rule(id: String) = OverrideRule(id, ITEMS, StubResponse.json(id))

    private companion object {
        val ITEMS = RequestMatcher(HttpMethod.GET, PathMatcher.Exact("/v1/items"))
        val ANY_ITEM = RequestMatcher(HttpMethod.GET, PathMatcher.Template("/v1/items/{id}"))
    }
}
