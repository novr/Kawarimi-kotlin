package io.github.novr.kawarimi.fixture

import okhttp3.OkHttp
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CompatTest {
    @Test
    fun overridesOneOperationOnTheOldestOkHttp() {
        assertEquals("4.12.0", OkHttp.VERSION)
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("real"))
            val client = buildClient(bindKawarimi(emptyList()))
            fun get(path: String) =
                client.newCall(Request.Builder().url(server.url(path)).build()).execute().use { it.body!!.string() }

            assertEquals("""{"message":"Hello from API"}""", get("/api/greet"))
            debugRuleStore().replace(listOf(KawarimiSpec.getGreeting(body = "x")))
            assertEquals("x", get("/api/greet"))
            assertEquals("real", get("/api/items"))
            assertEquals(1, server.requestCount)
        }
    }
}
