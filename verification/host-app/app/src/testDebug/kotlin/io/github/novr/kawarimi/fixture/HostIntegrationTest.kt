package io.github.novr.kawarimi.fixture

import io.github.novr.kawarimi.okhttp.KawarimiHeaders
import io.github.novr.kawarimi.testkit.KawarimiAssertions
import java.nio.file.Path
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class HostIntegrationTest {
    private val server = MockWebServer()
    private lateinit var client: OkHttpClient

    @BeforeEach
    fun setUp() {
        server.start()
        debugRuleStore().replace(KawarimiSpec.defaultRules())
        client = buildClient(bindKawarimi(emptyList()))
    }

    @AfterEach
    fun tearDown() = server.close()

    @Test
    fun generatedDefaultsAnswerEveryOperation() {
        assertEquals(Triple(200, """{"message":"Hello from API"}""", true), call("/api/greet"))
        assertEquals(Triple(200, """[{"id":"item-1","name":"Example item"}]""", true), call("/api/items"))
        assertEquals(Triple(204, "", true), call("/api/items/42", "DELETE"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun overridesOneOperationAndLeavesOthersReal() {
        server.enqueue(MockResponse(body = "real"))
        debugRuleStore().replace(listOf(KawarimiSpec.getGreeting(body = """{"message":"custom"}""")))
        assertEquals(Triple(200, """{"message":"custom"}""", true), call("/api/greet"))
        assertEquals(Triple(200, "real", false), call("/api/items"))
        assertEquals("/api/items", server.takeRequest().url.encodedPath)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun generatedRulesAlignWithTheDocument() {
        KawarimiAssertions.assertRulesAligned(KawarimiSpec.defaultRules(), Path.of("openapi.yaml"))
        assertEquals(listOf("getGreeting", "listItems", "deleteItem"), KawarimiSpec.operations.map { it.operationId })
    }

    private fun call(path: String, method: String = "GET"): Triple<Int, String, Boolean> =
        client.newCall(Request.Builder().url(server.url(path)).method(method, null).build()).execute().use {
            Triple(it.code, it.body.string(), it.header(KawarimiHeaders.OVERRIDE_NAME) == KawarimiHeaders.OVERRIDE_VALUE)
        }
}
