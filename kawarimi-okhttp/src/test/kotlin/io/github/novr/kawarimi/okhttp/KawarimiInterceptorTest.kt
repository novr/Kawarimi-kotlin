package io.github.novr.kawarimi.okhttp

import io.github.novr.kawarimi.core.AtomicRuleStore
import io.github.novr.kawarimi.core.HttpMethod
import io.github.novr.kawarimi.core.MockFailureMode
import io.github.novr.kawarimi.core.OverrideRule
import io.github.novr.kawarimi.core.PathMatcher
import io.github.novr.kawarimi.core.RequestMatcher
import io.github.novr.kawarimi.core.StubResponse
import java.io.IOException
import java.io.InterruptedIOException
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
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class KawarimiInterceptorTest {
    private val server = MockWebServer()
    private val store = AtomicRuleStore()
    private val events = CopyOnWriteArrayList<MatchEvent>()
    private val client =
        OkHttpClient.Builder().addInterceptor(KawarimiInterceptor(store, onMatched = { events += it })).build()

    @BeforeEach
    fun start() = server.start()

    @AfterEach
    fun stop() = server.close()

    @Test
    fun matchedRequestIsAnsweredWithoutServer() {
        val stub =
            StubResponse(
                statusCode = 200,
                body = """{"message":"stub"}""".toByteArray(),
                contentType = "application/json",
                headers = mapOf("content-type" to "application/json", "X-Extra" to "1"),
            )
        val snapshot = store.replace(listOf(rule(stub)))
        client.newCall(request()).execute().use {
            assertEquals(200, it.code)
            assertEquals(listOf("application/json"), it.headers("Content-Type"))
            assertEquals("1", it.header("X-Extra"))
            assertEquals("true", it.header("X-Kawarimi-Override"))
            assertEquals("""{"message":"stub"}""", it.body.string())
        }
        assertEquals(0, server.requestCount)
        assertEquals(listOf(MatchEvent("greet", snapshot.version, HttpMethod.GET, "/api/greet", 200)), events)
    }

    @Test
    fun unmatchedRequestReachesServerUnchangedAndReleasesConnection() {
        store.replace(listOf(rule(StubResponse.json("{}"))))
        server.enqueue(MockResponse(body = "real"))
        val post = request("/api/items").newBuilder().header("X-A", "1").post("payload".toRequestBody()).build()
        client.newCall(post).execute().use {
            assertNull(it.header(KawarimiHeaders.OVERRIDE_NAME))
            assertEquals("real", it.body.string())
        }
        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("payload", recorded.body?.utf8())
        assertEquals("1", recorded.headers["X-A"])
        assertTrue(events.isEmpty())
        assertEquals(client.connectionPool.connectionCount(), client.connectionPool.idleConnectionCount())
    }

    @Test
    fun unknownMethodAndWebSocketUpgradeReachServer() {
        store.replace(listOf(rule(StubResponse.json("{}"))))
        repeat(2) { server.enqueue(MockResponse(body = "real")) }
        val requests =
            listOf(
                request().newBuilder().method("PROPFIND", null).build(),
                request().newBuilder().header("Upgrade", "WebSocket").build(),
            )
        requests.forEach { request ->
            client.newCall(request).execute().use { assertEquals("real", it.body.string()) }
        }
        assertEquals(2, server.requestCount)
    }

    @Test
    fun switchesOnNextRequest() {
        repeat(2) { server.enqueue(MockResponse(body = "real")) }
        assertEquals(200 to "real", get())
        store.replace(listOf(rule(StubResponse.json("one"))))
        assertEquals(200 to "one", get())
        store.replace(listOf(rule(StubResponse.json("error", statusCode = 500))))
        assertEquals(500 to "error", get())
        store.clear()
        assertEquals(200 to "real", get())
        assertEquals(2, server.requestCount)
    }

    @Test
    fun supportsEmptyAndErrorResponses() {
        listOf(StubResponse.empty(204), StubResponse.empty(304), StubResponse.json("e", 404), StubResponse.json("e", 503))
            .forEach { stub ->
                store.replace(listOf(rule(stub)))
                assertEquals(stub.statusCode to stub.bodyBytes().decodeToString(), get())
            }
    }

    @Test
    fun hookFailuresAreIsolated() {
        store.replace(listOf(rule(StubResponse.json("ok"))))
        val errors = mutableListOf<String?>()
        val interceptor =
            KawarimiInterceptor(
                store,
                onMatched = { error("hook") },
                onHookError = {
                    errors += it.message
                    error("handler")
                },
            )
        OkHttpClient.Builder().addInterceptor(interceptor).build().newCall(request()).execute().use {
            assertEquals("ok", it.body.string())
        }
        assertEquals(listOf<String?>("hook"), errors)
    }

    @Test
    fun cancelInterruptsDelayForExecute() {
        store.replace(listOf(rule(StubResponse.json("{}", delayMillis = 10_000))))
        val call = client.newCall(request())
        val result = CompletableFuture.supplyAsync { call.execute().close() }
        assertCanceledQuickly(call, result)
    }

    @Test
    fun cancelInterruptsDelayForEnqueue() {
        store.replace(listOf(rule(StubResponse.json("{}", delayMillis = 10_000))))
        val call = client.newCall(request())
        val result = CompletableFuture<Unit>()
        call.enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    result.completeExceptionally(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.close()
                    result.complete(Unit)
                }
            },
        )
        assertCanceledQuickly(call, result)
    }

    @Test
    fun callTimeoutInterruptsDelay() {
        store.replace(listOf(rule(StubResponse.json("{}", delayMillis = 10_000))))
        val limited = client.newBuilder().callTimeout(200, TimeUnit.MILLISECONDS).build()
        val started = System.nanoTime()
        assertThrows(IOException::class.java) { limited.newCall(request()).execute().close() }
        assertTrue(elapsedMillis(started) < 1_200)
    }

    @Test
    fun threadInterruptIsPreserved() {
        store.replace(listOf(rule(StubResponse.json("{}", delayMillis = 10_000))))
        Thread.currentThread().interrupt()
        assertThrows(InterruptedIOException::class.java) { client.newCall(request()).execute().close() }
        assertTrue(Thread.interrupted())
    }

    @Test
    fun delayIsApplied() {
        store.replace(listOf(rule(StubResponse.json("{}", delayMillis = 200))))
        val started = System.nanoTime()
        get()
        assertTrue(elapsedMillis(started) >= 200)
    }

    @Test
    fun connectionCloseFailsImmediatelyWithoutServer() {
        val stub = StubResponse.json("{}", delayMillis = 10_000, failureMode = MockFailureMode.CONNECTION_CLOSE)
        val snapshot = store.replace(listOf(itemsRule(stub)))
        val started = System.nanoTime()
        val error = assertThrows(IOException::class.java) { client.newCall(request("/v1/items")).execute().close() }
        assertTrue(elapsedMillis(started) < 5_000)
        assertTrue(error.message!!.contains("items"), error.message)
        assertEquals(0, server.requestCount)
        val expected =
            MatchEvent("items", snapshot.version, HttpMethod.GET, "/v1/items", 200, MockFailureMode.CONNECTION_CLOSE)
        assertEquals(listOf(expected), events)
    }

    @Test
    fun hangIgnoresDelayAndReadTimeoutUntilCanceled() {
        store.replace(listOf(itemsRule(StubResponse.json("{}", delayMillis = 1, failureMode = MockFailureMode.HANG))))
        val limited = client.newBuilder().readTimeout(50, TimeUnit.MILLISECONDS).build()
        val call = limited.newCall(request("/v1/items"))
        val result = CompletableFuture.supplyAsync { call.execute().close() }
        assertCanceledQuickly(call, result)
        assertEquals(listOf(MockFailureMode.HANG), events.map { it.failureMode })
        assertEquals(0, server.requestCount)
    }

    @Test
    fun callTimeoutEndsHang() {
        store.replace(listOf(itemsRule(StubResponse.json("{}", failureMode = MockFailureMode.HANG))))
        val limited = client.newBuilder().callTimeout(200, TimeUnit.MILLISECONDS).build()
        assertThrows(InterruptedIOException::class.java) { limited.newCall(request("/v1/items")).execute().close() }
    }

    @Test
    fun threadInterruptEndsHang() {
        store.replace(listOf(itemsRule(StubResponse.json("{}", failureMode = MockFailureMode.HANG))))
        Thread.currentThread().interrupt()
        assertThrows(InterruptedIOException::class.java) { client.newCall(request("/v1/items")).execute().close() }
        assertTrue(Thread.interrupted())
    }

    @Test
    fun hostFilterSeparatesServers() {
        server.enqueue(MockResponse(body = "real"))
        val otherHostRule =
            OverrideRule(
                id = "other",
                matcher = RequestMatcher(HttpMethod.GET, PathMatcher.Exact("/api/greet"), host = "other.example"),
                response = StubResponse.json("other"),
            )
        store.replace(listOf(otherHostRule))
        assertEquals(200 to "real", get())
        assertEquals(1, server.requestCount)

        val matchingHostRule =
            OverrideRule(
                id = "local",
                matcher = RequestMatcher(HttpMethod.GET, PathMatcher.Exact("/api/greet"), host = server.hostName),
                response = StubResponse.json("matched"),
            )
        store.replace(listOf(matchingHostRule))
        assertEquals(200 to "matched", get())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun exampleIdHeaderSelectsRule() {
        val populated = itemsRule(StubResponse.json("[1]"))
        store.replace(listOf(populated, populated.copy(id = "empty", response = StubResponse.json("[]"), exampleId = "empty")))
        fun body(exampleId: String?) =
            client.newCall(itemsRequest(exampleId)).execute().use { it.body.string() }

        assertEquals("[]", body("empty"))
        assertEquals("[1]", body("unknown"))
        assertEquals("[1]", body(null))
        assertEquals(listOf("empty", "items", "items"), events.map { it.ruleId })
        assertEquals(0, server.requestCount)
    }

    @Test
    fun passthroughRemovesOnlyExampleIdHeader() {
        val base =
            itemsRequest("empty")
                .newBuilder()
                .header(KawarimiScenarioHeaders.SCENARIO_ID, "flow")
                .header("X-A", "1")
                .build()
        val requests =
            listOf(
                base,
                base.newBuilder().method("PROPFIND", null).build(),
                base.newBuilder().header("Upgrade", "websocket").build(),
            )
        requests.forEach { request ->
            server.enqueue(MockResponse(body = "real"))
            client.newCall(request).execute().close()
            val recorded = server.takeRequest()
            assertNull(recorded.headers[KawarimiHeaders.EXAMPLE_ID])
            assertEquals("flow", recorded.headers[KawarimiScenarioHeaders.SCENARIO_ID])
            assertEquals("1", recorded.headers["X-A"])
        }
    }

    private fun itemsRequest(exampleId: String?): Request =
        request("/v1/items").newBuilder().apply { exampleId?.let { header(KawarimiHeaders.EXAMPLE_ID, it) } }.build()

    private fun assertCanceledQuickly(call: Call, result: CompletableFuture<*>) {
        Thread.sleep(200)
        assertTrue(!result.isDone)
        call.cancel()
        val error = assertThrows(ExecutionException::class.java) { result.get(1, TimeUnit.SECONDS) }
        assertTrue(error.cause is IOException, error.cause.toString())
    }

    private fun elapsedMillis(started: Long) = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)

    private fun get(): Pair<Int, String> = client.newCall(request()).execute().use { it.code to it.body.string() }

    private fun request(path: String = "/api/greet") = Request.Builder().url(server.url(path)).build()

    private fun itemsRule(response: StubResponse) =
        OverrideRule("items", RequestMatcher(HttpMethod.GET, PathMatcher.Exact("/v1/items")), response)

    private fun rule(response: StubResponse) =
        OverrideRule("greet", RequestMatcher(HttpMethod.GET, PathMatcher.Exact("/api/greet")), response)
}
