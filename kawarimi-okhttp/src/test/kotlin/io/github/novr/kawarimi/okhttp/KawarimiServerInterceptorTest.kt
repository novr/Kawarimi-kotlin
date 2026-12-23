package io.github.novr.kawarimi.okhttp

import io.github.novr.kawarimi.core.AtomicRuleStore
import java.net.InetAddress
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class KawarimiServerInterceptorTest {
    private val upstream = MockWebServer()
    private val server = MockWebServer()
    private val apiHost = "api.example.com"
    private lateinit var client: OkHttpClient

    private fun upstreamUrl(path: String = "/"): okhttp3.HttpUrl =
        upstream.url(path).newBuilder().host(apiHost).build()

    @BeforeEach
    fun setUp() {
        upstream.start()
        server.start()
        val loopback = Dns { hostname ->
            if (hostname == apiHost || hostname == "other.example.com") {
                listOf(InetAddress.getByName("127.0.0.1"))
            } else {
                Dns.SYSTEM.lookup(hostname)
            }
        }
        client =
            OkHttpClient.Builder()
                .dns(loopback)
                .installKawarimiServer(
                    KawarimiServerInterceptor(server.url("/").toString().trimEnd('/'), setOf(apiHost)),
                )
                .build()
    }

    @AfterEach
    fun tearDown() {
        upstream.close()
        server.close()
    }

    @Test
    fun rewritesTargetHostAndStripsHostHeader() {
        server.enqueue(MockResponse(body = "ok"))
        val url = upstreamUrl("/api/greet?q=1")
        client.newCall(Request.Builder().url(url).header("Host", apiHost).build()).execute().use {
            assertEquals(200, it.code)
            assertEquals("ok", it.body.string())
        }
        val recorded = server.takeRequest()
        assertEquals("/api/greet", recorded.url.encodedPath)
        assertEquals("q=1", recorded.url.query)
        assertEquals(server.hostName, recorded.url.host)
        assertEquals("identity", recorded.headers["Accept-Encoding"])
    }

    @Test
    fun leavesOtherHostsUntouched() {
        upstream.enqueue(MockResponse(body = "real"))
        val passthrough = upstream.url("/x").newBuilder().host("other.example.com").build()
        client.newCall(Request.Builder().url(passthrough).build()).execute().use {
            assertEquals(200, it.code)
            assertEquals("real", it.body.string())
        }
        assertEquals(0, server.requestCount)
        assertEquals(1, upstream.requestCount)
    }

    @Test
    fun preservesAcceptEncodingWhenSet() {
        server.enqueue(MockResponse(body = "ok"))
        client
            .newCall(
                Request.Builder()
                    .url(upstreamUrl("/a"))
                    .header("Accept-Encoding", "gzip")
                    .build(),
            )
            .execute()
            .use { assertEquals(200, it.code) }
        assertEquals("gzip", server.takeRequest().headers["Accept-Encoding"])
    }

    @Test
    fun localKawarimiRunsBeforeServerRedirect() {
        server.enqueue(MockResponse(body = "server"))
        upstream.enqueue(MockResponse(body = "never"))
        val store = AtomicRuleStore()
        val loopback = Dns { hostname ->
            if (hostname == apiHost) listOf(InetAddress.getByName("127.0.0.1")) else Dns.SYSTEM.lookup(hostname)
        }
        client =
            OkHttpClient.Builder()
                .dns(loopback)
                .installKawarimi(
                    KawarimiInterceptor(store),
                    InterceptorPlacement.Last,
                )
                .installKawarimiServer(
                    KawarimiServerInterceptor(server.url("/").toString().trimEnd('/'), setOf(apiHost)),
                )
                .build()
        // No rule: reaches server.
        client.newCall(Request.Builder().url(upstreamUrl("/missing")).build()).execute().use {
            assertEquals(200, it.code)
            assertEquals("server", it.body.string())
        }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun rejectsInvalidServerOrigin() {
        assertThrows(IllegalArgumentException::class.java) {
            KawarimiServerInterceptor("http://localhost/api", setOf("x"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            KawarimiServerInterceptor("not-a-url", setOf("x"))
        }
    }

    @Test
    fun scenarioHeadersRoundTrip() {
        server.enqueue(
            MockResponse.Builder().code(200).body("a").addHeader(KawarimiScenarioHeaders.NEXT_KAWARIMI_ID, "step2").build(),
        )
        server.enqueue(MockResponse(body = "b"))
        val interceptor =
            KawarimiServerInterceptor(
                server.url("/").toString().trimEnd('/'),
                setOf(apiHost),
                scenarioIdProvider = { "flow" },
            )
        val loopback = Dns { hostname ->
            if (hostname == apiHost) listOf(InetAddress.getByName("127.0.0.1")) else Dns.SYSTEM.lookup(hostname)
        }
        client = OkHttpClient.Builder().dns(loopback).addInterceptor(interceptor).build()
        client.newCall(Request.Builder().url(upstreamUrl("/api/a")).build()).execute().use {
            assertEquals(200, it.code)
            assertEquals("a", it.body.string())
        }
        val first = server.takeRequest()
        assertEquals("flow", first.headers[KawarimiScenarioHeaders.SCENARIO_ID])
        assertNull(first.headers[KawarimiScenarioHeaders.KAWARIMI_ID])
        client.newCall(Request.Builder().url(upstreamUrl("/api/b")).build()).execute().use {
            assertEquals("b", it.body.string())
        }
        assertEquals("step2", server.takeRequest().headers[KawarimiScenarioHeaders.KAWARIMI_ID])
    }

    @Test
    fun scenarioStateSurvivesFailedDownstreamRequest() {
        var calls = 0
        val interceptor =
            KawarimiServerInterceptor(
                server.url("/").toString().trimEnd('/'),
                setOf(apiHost),
                scenarioIdProvider = {
                    calls++
                    "flow"
                },
            )
        val loopback = Dns { hostname ->
            if (hostname == apiHost) listOf(InetAddress.getByName("127.0.0.1")) else Dns.SYSTEM.lookup(hostname)
        }
        server.enqueue(
            MockResponse.Builder().code(200).body("a").addHeader(KawarimiScenarioHeaders.NEXT_KAWARIMI_ID, "step2").build(),
        )
        client =
            OkHttpClient.Builder()
                .dns(loopback)
                .addInterceptor(interceptor)
                .addInterceptor { chain ->
                    if (chain.request().url.encodedPath.endsWith("/fail")) {
                        throw java.io.IOException("downstream failed")
                    }
                    chain.proceed(chain.request())
                }
                .build()
        client.newCall(Request.Builder().url(upstreamUrl("/api/ok")).build()).execute().use { assertEquals(200, it.code) }
        server.takeRequest()
        val providerCallsAfterSuccess = calls
        assertThrows(java.io.IOException::class.java) {
            client.newCall(Request.Builder().url(upstreamUrl("/api/fail")).build()).execute()
        }
        assertEquals(providerCallsAfterSuccess + 1, calls)
        server.enqueue(MockResponse(body = "b"))
        client.newCall(Request.Builder().url(upstreamUrl("/api/after")).build()).execute().use {
            assertEquals("b", it.body.string())
        }
        assertEquals("step2", server.takeRequest().headers[KawarimiScenarioHeaders.KAWARIMI_ID])
    }
}