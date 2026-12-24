package io.github.novr.kawarimi.okhttp

import io.github.novr.kawarimi.core.AtomicRuleStore
import io.github.novr.kawarimi.core.HttpMethod
import io.github.novr.kawarimi.core.KawarimiRequestHistoryStore
import io.github.novr.kawarimi.core.KawarimiScenario
import io.github.novr.kawarimi.core.KawarimiScenarioCase
import io.github.novr.kawarimi.core.MockFailureMode
import io.github.novr.kawarimi.core.OverrideRule
import io.github.novr.kawarimi.core.PathMatcher
import io.github.novr.kawarimi.core.RecordedProxyAction
import io.github.novr.kawarimi.core.RecordedQueryItem
import io.github.novr.kawarimi.core.RecordedRequest
import io.github.novr.kawarimi.core.RequestMatcher
import io.github.novr.kawarimi.core.StubResponse
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import okio.BufferedSink
import okio.ByteString.Companion.toByteString
import okio.GzipSink
import okio.GzipSource
import okio.buffer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class KawarimiInterceptorHistoryTest {
    private val server = MockWebServer()
    private val store = AtomicRuleStore()
    private val history = KawarimiRequestHistoryStore()
    private val passthrough = KawarimiInterceptor(store, historyStore = history)
    private val strict = KawarimiInterceptor(store, unmatched = KawarimiUnmatchedBehavior.FAIL, historyStore = history)

    @BeforeEach
    fun start() = server.start()

    @AfterEach
    fun stop() = server.close()

    @Test
    fun recordsARequestAnsweredByARule() {
        store.replace(listOf(rule("createItem", StubResponse.json("{}", statusCode = 201))))
        val before = System.currentTimeMillis()
        strict.send(
            post("payload".toRequestBody(), "/v1/items?tag=a&tag=b+c&empty=&flag&bad=%zz").newBuilder()
                .header("Authorization", "Bearer secret")
                .addHeader("Accept", "text/plain")
                .addHeader("accept", "application/json")
                .build(),
        )
        val entry = single()
        assertOutcome(entry, RecordedProxyAction.MOCK, "createItem", 201)
        assertTrue(entry.timestampMillis in before..System.currentTimeMillis())
        assertEquals(listOf("POST", server.hostName, "/v1/items"), listOf(entry.method, entry.host, entry.path))
        assertEquals(
            listOf("tag" to "a", "tag" to "b c", "empty" to "", "flag" to null, "bad" to "%zz")
                .map { (name, value) -> RecordedQueryItem(name, value) },
            entry.queryItems,
        )
        assertEquals(mapOf("authorization" to "[redacted]", "accept" to "application/json"), entry.headers)
        assertEquals("payload", entry.body)
    }

    @Test
    fun failureModeIsRecordedBeforeTheFailureStarts() {
        store.replace(listOf(rule("closed", StubResponse.empty(failureMode = MockFailureMode.CONNECTION_CLOSE))))
        assertThrows(IOException::class.java) { strict.send(post()) }
        assertOutcome(single(), RecordedProxyAction.MOCK, "closed", null)

        history.clear()
        store.replace(listOf(rule("hang", StubResponse.empty(failureMode = MockFailureMode.HANG))))
        val hanging = CompletableFuture<Unit>()
        val client =
            OkHttpClient.Builder()
                .addInterceptor(KawarimiInterceptor(store, onMatched = { hanging.complete(Unit) }, historyStore = history))
                .build()
        val call = client.newCall(post())
        val result = CompletableFuture.supplyAsync { runCatching { call.execute().close() } }
        hanging.get(5, TimeUnit.SECONDS)
        assertOutcome(single(), RecordedProxyAction.MOCK, "hang", null)
        call.cancel()
        assertTrue(result.get(5, TimeUnit.SECONDS).isFailure)
    }

    @Test
    fun recordsScenarioStepsAndTheReceivedKawarimiHeaders() {
        store.replace(listOf(rule("one").copy(enabled = false), rule("two").copy(enabled = false)))
        val cases = listOf(KawarimiScenarioCase("1", ruleId = "one", next = "2"), KawarimiScenarioCase("2", ruleId = "two"))
        val interceptor =
            KawarimiInterceptor(
                store,
                scenarios = listOf(KawarimiScenario(scenarioId = "items", initial = "1", cases = cases)),
                historyStore = history,
            )
        val request =
            post().newBuilder()
                .header(KawarimiScenarioHeaders.SCENARIO_ID, "items")
                .header(KawarimiHeaders.EXAMPLE_ID, "empty")
                .build()
        interceptor.send(request)
        interceptor.send(request)
        server.enqueue(MockResponse())
        interceptor.send(request.newBuilder().url(server.url("/v1/pets")).build())

        assertEquals(listOf("one", "two", null), history.requests().map { it.matchedRuleId })
        history.requests().forEach {
            assertEquals("items", it.headers["x-kawarimi-scenario-id"])
            assertEquals("empty", it.headers["x-kawarimi-example-id"])
        }
        assertNull(server.takeRequest().headers[KawarimiScenarioHeaders.SCENARIO_ID])
    }

    @Test
    fun recordsHandlersIncludingTheirFailures() {
        val failure = IllegalStateException("boom")
        strict.on(ITEMS) { StubResponse.empty(202) }.send(post())
        assertThrows(IllegalStateException::class.java) { strict.on(ITEMS) { throw failure }.send(post()) }
        val invalid = strict.on(ITEMS) { StubResponse(200, "x".toByteArray()) }
        assertThrows(IllegalArgumentException::class.java) { invalid.send(post()) }

        assertEquals(listOf(202, null, null), history.requests().map { it.responseStatusCode })
        history.requests().forEach { assertOutcome(it, RecordedProxyAction.MOCK, null, it.responseStatusCode) }
    }

    @Test
    fun handlerReadsAOneShotBodyBeforeTheHistory() {
        val body = TestBody("payload", oneShot = true)
        var read: String? = null
        val interceptor =
            strict.on(ITEMS) { request ->
                read = Buffer().also { request.body!!.writeTo(it) }.readUtf8()
                StubResponse.empty()
            }
        interceptor.send(post(body))
        assertEquals("payload", read)
        assertNull(single().body)
    }

    @Test
    fun recordsPassthroughWithoutChangingTheRequest() {
        server.enqueue(MockResponse(code = 404))
        passthrough.send(post("payload".toRequestBody("text/plain".toMediaType())))
        assertOutcome(single(), RecordedProxyAction.PASSTHROUGH, null, 404)
        assertEquals("payload", single().body)
        val sent = server.takeRequest()
        assertEquals("payload", sent.body?.utf8())
        assertEquals("7", sent.headers["Content-Length"])
        assertEquals("text/plain; charset=utf-8", sent.headers["Content-Type"])
    }

    @Test
    fun observedBodyKeepsItsPropertiesAndIsWrittenOnce() {
        val body = TestBody("payload", oneShot = true)
        var sent: RequestBody? = null
        val downstream =
            Interceptor { chain ->
                sent = chain.request().body
                chain.proceed(chain.request())
            }
        server.enqueue(MockResponse())
        passthrough.send(post(body), downstream)
        assertEquals(1, body.writes)
        assertEquals("payload", single().body)
        assertEquals(listOf(true, false, 7L), listOf(sent!!.isOneShot(), sent!!.isDuplex(), sent!!.contentLength()))
        assertEquals(body.contentType(), sent!!.contentType())
    }

    @Test
    fun rewrittenBodyIsRecordedOnce() {
        server.enqueue(MockResponse())
        val reader =
            Interceptor { chain ->
                chain.request().body!!.writeTo(Buffer())
                chain.proceed(chain.request())
            }
        passthrough.send(post("payload".toRequestBody()), reader)
        assertEquals("payload", single().body)
    }

    @Test
    fun bodyThatClosesTheSinkIsSentAndRecorded() {
        store.replace(listOf(rule("rule")))
        val body =
            object : RequestBody() {
                override fun contentType(): MediaType? = null

                override fun writeTo(sink: BufferedSink) {
                    sink.writeUtf8("payload")
                    sink.close()
                }
            }
        assertEquals("rule", strict.send(post(body)))
        server.enqueue(MockResponse(body = "real"))
        assertEquals("real", passthrough.send(post(body, "/v1/pets")))
        assertEquals("payload", server.takeRequest().body?.utf8())
        assertEquals(listOf("payload", "payload"), history.requests().map { it.body })
    }

    @Test
    fun gzipInterceptorBeforeKawarimiStillWorks() {
        val gzip =
            Interceptor { chain ->
                val original = chain.request().body!!
                val compressed =
                    object : RequestBody() {
                        override fun contentType(): MediaType? = original.contentType()

                        override fun writeTo(sink: BufferedSink) = GzipSink(sink).buffer().use { original.writeTo(it) }
                    }
                chain.proceed(chain.request().newBuilder().header("Content-Encoding", "gzip").post(compressed).build())
            }
        server.enqueue(MockResponse(body = "real"))
        val client = OkHttpClient.Builder().addInterceptor(gzip).addInterceptor(passthrough).build()
        client.newCall(post("payload".toRequestBody())).execute().use { assertEquals(200, it.code) }

        val sent = Buffer().write(server.takeRequest().body!!)
        assertEquals("payload", GzipSource(sent).buffer().readUtf8())
        assertOutcome(single(), RecordedProxyAction.PASSTHROUGH, null, 200)
        assertNull(single().body)
    }

    @Test
    fun duplexBodyIsNotRead() {
        val body = TestBody("payload", duplex = true)
        var sent: RequestBody? = null
        val downstream =
            Interceptor { chain ->
                sent = chain.request().body
                throw IOException("offline")
            }
        assertThrows(IOException::class.java) { passthrough.send(post(body), downstream) }
        assertSame(body, sent)
        assertThrows(IOException::class.java) { strict.send(post(body)) }
        assertEquals(0, body.writes)
        assertEquals(listOf(null, null), history.requests().map { it.body })
    }

    @Test
    fun recordsAFailedPassthroughAndRethrows() {
        val failure = IOException("offline")
        val error =
            assertThrows(IOException::class.java) { passthrough.send(post("payload".toRequestBody()), { throw failure }) }
        assertEquals("offline", error.message)
        assertOutcome(single(), RecordedProxyAction.PASSTHROUGH, null, null)
        assertNull(single().body)
    }

    @Test
    fun recordsUnmatchedRequestsAndUnsupportedMethods() {
        assertThrows(KawarimiNoStubException::class.java) { strict.send(post("payload".toRequestBody())) }
        assertOutcome(single(), RecordedProxyAction.UNMATCHED, null, null)
        assertEquals("payload", single().body)

        val propfind = post().newBuilder().method("PROPFIND", null).build()
        assertThrows(KawarimiNoStubException::class.java) { strict.send(propfind) }
        assertEquals(1, history.requests(method = "PROPFIND").size)
    }

    @Test
    fun doesNotRecordTheKawarimiServerAdminApi() {
        server.enqueue(MockResponse())
        passthrough.send(post(path = "/api/__kawarimi/reset"))
        assertTrue(history.requests().isEmpty())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun longBodyIsCutAtACharacterBoundary() {
        // 3-byte characters: the 1 MiB limit falls inside one.
        val text = "あ".repeat(400_000)
        store.replace(listOf(rule("rule")))
        strict.send(post(text.toRequestBody()))
        server.enqueue(MockResponse())
        passthrough.send(post(text.toRequestBody(), "/v1/pets"))

        val expected = text.take(1_048_576 / 3)
        history.requests().forEach { assertTrue(it.body == expected, "${it.action}: ${it.body?.length}") }
        assertEquals(1_200_000L, server.takeRequest().bodySize)
    }

    @Test
    fun unreadableBodiesAreNullAndDoNotAffectTheAnswer() {
        store.replace(listOf(rule("rule")))
        val binary = byteArrayOf(0xFF.toByte(), 0xFE.toByte()).toByteString().toRequestBody()
        val cutOff = "あ".toByteArray().copyOf(2).toRequestBody()
        val failing =
            object : RequestBody() {
                override fun contentType(): MediaType? = null

                override fun writeTo(sink: BufferedSink) {
                    sink.writeUtf8("partial").flush()
                    throw IllegalStateException("unreadable")
                }
            }
        listOf(binary, cutOff, failing, "".toRequestBody()).forEach { assertEquals("rule", strict.send(post(it))) }
        assertEquals(List(4) { null }, history.requests().map { it.body })
    }

    @Test
    fun withoutHistoryTheBodyIsUntouched() {
        store.replace(listOf(rule("rule")))
        val body = TestBody("payload")
        KawarimiInterceptor(store).send(post(body))
        assertEquals(0, body.writes)

        var sent: RequestBody? = null
        server.enqueue(MockResponse())
        KawarimiInterceptor(store).send(post(body, "/v1/pets")) { chain ->
            sent = chain.request().body
            chain.proceed(chain.request())
        }
        assertSame(body, sent)
    }

    private fun single(): RecordedRequest = history.requests().single()

    private fun assertOutcome(entry: RecordedRequest, action: RecordedProxyAction, ruleId: String?, status: Int?) =
        assertEquals(listOf(action, ruleId, status), listOf(entry.action, entry.matchedRuleId, entry.responseStatusCode))

    private fun post(body: RequestBody = "".toRequestBody(), path: String = "/v1/items") =
        Request.Builder().url(server.url(path)).post(body).build()

    private fun KawarimiInterceptor.send(request: Request, downstream: Interceptor? = null): String {
        val builder = OkHttpClient.Builder().addInterceptor(this)
        downstream?.let { builder.addInterceptor(it) }
        return builder.build().newCall(request).execute().use { it.body.string() }
    }

    private fun rule(id: String, response: StubResponse = StubResponse.json(id)) = OverrideRule(id, ITEMS, response)

    private class TestBody(
        private val text: String,
        private val oneShot: Boolean = false,
        private val duplex: Boolean = false,
    ) : RequestBody() {
        var writes = 0

        override fun contentType(): MediaType = "application/json".toMediaType()

        override fun contentLength(): Long = text.length.toLong()

        override fun isOneShot(): Boolean = oneShot

        override fun isDuplex(): Boolean = duplex

        override fun writeTo(sink: BufferedSink) {
            check(!oneShot || writes == 0) { "Written twice" }
            writes++
            sink.writeUtf8(text)
        }
    }

    private companion object {
        val ITEMS = RequestMatcher(HttpMethod.POST, PathMatcher.Exact("/v1/items"))
    }
}
