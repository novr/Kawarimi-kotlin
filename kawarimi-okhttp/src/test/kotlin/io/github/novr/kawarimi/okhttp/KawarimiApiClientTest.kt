package io.github.novr.kawarimi.okhttp

import io.github.novr.kawarimi.core.MockFailureMode
import io.github.novr.kawarimi.core.RecordedQueryItem
import java.io.IOException
import java.util.UUID
import kotlinx.serialization.json.Json
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val ROW_ID = "0a000000-0000-0000-0000-00000000000b"
private const val ITEMS = """[{"path":"/v1/items","method":"GET","statusCode":200,"isEnabled":true,"rowId":"$ROW_ID"}]"""

class KawarimiApiClientTest {
    private val server = MockWebServer()
    private val items = MockOverride("/v1/items", "GET", 200, rowId = UUID.fromString(ROW_ID))
    private lateinit var client: KawarimiApiClient

    @BeforeEach
    fun start() {
        server.start()
        client = KawarimiApiClient(server.url("/v1").toString())
    }

    @AfterEach
    fun stop() = server.close()

    @Test
    fun fetchesTheWholeSpec() {
        enqueue(
            """
            {
              "meta": {"title": "Items", "version": "1.0", "description": "Sample",
                "serverURL": "https://api.example.com/v1", "apiPathPrefix": "/v1", "future": {}},
              "endpoints": [
                {"path": "/v1/items", "method": "post", "operationId": "createItem", "tags": ["items"],
                  "security": [{"schemes": [{"name": "oauth", "scopes": ["write"]}, {"name": "key"}]}],
                  "parameters": [{"location": "query", "name": "dryRun", "required": false,
                    "description": "Only validate", "schemaType": "boolean"}],
                  "requestBodies": [{"required": true, "description": "New item", "contentType": "application/json",
                    "body": "{}", "exampleId": "minimal"}],
                  "responses": [{"statusCode": 201, "contentType": "application/json", "body": "{\"id\":1}",
                    "exampleId": "created", "summary": "Created", "description": "The new item"}]},
                {"path": "/v1/pets", "method": "GET", "operationId": "listPets", "tags": null, "responses": []}
              ],
              "securitySchemes": [{"name": "key", "type": "apiKey", "description": "Key", "apiKeyName": "X-Key",
                "apiKeyIn": "header", "httpScheme": "bearer", "bearerFormat": "JWT",
                "openIdConnectURL": "https://example.com/openid"}]
            }
            """,
        )
        val expected =
            KawarimiServerSpec(
                meta = KawarimiServerSpec.Meta("Items", "1.0", "https://api.example.com/v1", "/v1", "Sample"),
                endpoints =
                    listOf(
                        KawarimiServerSpec.Endpoint(
                            path = "/v1/items",
                            method = "POST",
                            operationId = "createItem",
                            responses =
                                listOf(
                                    KawarimiServerSpec.MockResponse(
                                        201,
                                        "application/json",
                                        """{"id":1}""",
                                        "created",
                                        "Created",
                                        "The new item",
                                    ),
                                ),
                            tags = listOf("items"),
                            security =
                                listOf(
                                    KawarimiServerSpec.SecurityRequirement(
                                        listOf(
                                            KawarimiServerSpec.ScopedSecurityScheme("oauth", listOf("write")),
                                            KawarimiServerSpec.ScopedSecurityScheme("key"),
                                        ),
                                    ),
                                ),
                            parameters =
                                listOf(
                                    KawarimiServerSpec.Parameter(
                                        KawarimiServerSpec.ParameterLocation.QUERY,
                                        "dryRun",
                                        false,
                                        "Only validate",
                                        "boolean",
                                    ),
                                ),
                            requestBodies =
                                listOf(
                                    KawarimiServerSpec.RequestBody(true, "application/json", "{}", "minimal", "New item"),
                                ),
                        ),
                        KawarimiServerSpec.Endpoint("/v1/pets", "GET", "listPets", emptyList()),
                    ),
                securitySchemes =
                    listOf(
                        KawarimiServerSpec.SecurityScheme(
                            "key",
                            "apiKey",
                            "Key",
                            "X-Key",
                            "header",
                            "bearer",
                            "JWT",
                            "https://example.com/openid",
                        ),
                    ),
            )
        assertEquals(expected, client.fetchSpec())
        assertRequest("GET", "/v1/__kawarimi/spec")
    }

    @Test
    fun fetchesOverrides() {
        enqueue(
            """
            [{"name":"Slow","rowId":"${ROW_ID.uppercase()}","path":"/v1/items","method":"get","statusCode":503,
              "exampleId":"busy","isEnabled":false,"body":"{}","contentType":"application/problem+json","delayMs":50,
              "failureMode":"connectionClose","future":1},
             {"rowId":"1-1-1-1-1","path":"/v1/pets/{id}","method":"PURGE","statusCode":200,"failureMode":"hang"}]
            """,
        )
        val expected =
            listOf(
                MockOverride(
                    path = "/v1/items",
                    method = "GET",
                    statusCode = 503,
                    exampleId = "busy",
                    isEnabled = false,
                    body = "{}",
                    contentType = "application/problem+json",
                    delayMs = 50,
                    failureMode = MockFailureMode.CONNECTION_CLOSE,
                    name = "Slow",
                    rowId = UUID.fromString(ROW_ID),
                ),
                MockOverride("/v1/pets/{id}", "PURGE", 200, failureMode = MockFailureMode.HANG),
            )
        assertEquals(expected, client.fetchOverrides())
        assertRequest("GET", "/v1/__kawarimi/status")
    }

    @Test
    fun fetchesScenarios() {
        enqueue(
            """
            [{"scenarioId":"items","initial":"empty","description":"Fills the list","cases":[
              {"kawarimiId":"empty","next":"error","rowId":"$ROW_ID","endpoint":{"method":"GET","path":"/v1/items"}},
              {"kawarimiId":"error","rowId":"$ROW_ID","endpoint":{"method":"GET","path":"/v1/items"}}]}]
            """,
        )
        val endpoint = KawarimiServerScenario.Endpoint("GET", "/v1/items")
        val rowId = UUID.fromString(ROW_ID)
        val expected =
            KawarimiServerScenario(
                scenarioId = "items",
                initial = "empty",
                cases =
                    listOf(
                        KawarimiServerScenario.Case("empty", rowId, endpoint, "error"),
                        KawarimiServerScenario.Case("error", rowId, endpoint),
                    ),
                description = "Fills the list",
            )
        assertEquals(listOf(expected), client.fetchScenarios())
        assertRequest("GET", "/v1/__kawarimi/scenarios")
    }

    @Test
    fun configureSendsEveryProperty() {
        enqueue(ITEMS)
        val override =
            MockOverride(
                path = "/v1/items",
                method = "get",
                statusCode = 503,
                exampleId = "busy",
                isEnabled = false,
                body = "",
                contentType = "text/plain",
                delayMs = 50,
                failureMode = MockFailureMode.CONNECTION_CLOSE,
                name = "Slow",
                rowId = UUID.fromString(ROW_ID),
            )
        assertEquals(listOf(items), client.configure(override))
        val request = assertRequest("POST", "/v1/__kawarimi/configure")
        assertEquals("application/json", request.headers["Content-Type"])
        assertJson(
            """
            {"path":"/v1/items","method":"GET","statusCode":503,"exampleId":"busy","isEnabled":false,"body":"",
             "contentType":"text/plain","delayMs":50,"failureMode":"connectionClose","name":"Slow","rowId":"$ROW_ID"}
            """,
            request,
        )
    }

    @Test
    fun removeOmitsUnsetProperties() {
        enqueue("[]")
        assertEquals(emptyList<MockOverride>(), client.removeOverride(MockOverride("/v1/items", "GET", 200)))
        assertJson(
            """{"path":"/v1/items","method":"GET","statusCode":200,"isEnabled":true}""",
            assertRequest("POST", "/v1/__kawarimi/remove"),
        )
    }

    @Test
    fun resetReturnsTheRemainingOverrides() {
        enqueue(ITEMS)
        assertEquals(listOf(items), client.reset())
        assertEquals(0, assertRequest("POST", "/v1/__kawarimi/reset").bodySize)
    }

    @Test
    fun reloadReportsTheOutcome() {
        enqueue(ITEMS, reload = "applied")
        assertEquals(KawarimiReloadResponse(KawarimiReloadResult.APPLIED, listOf(items)), client.reload())
        assertRequest("POST", "/v1/__kawarimi/reload")

        enqueue("[]", reload = " Unchanged ")
        assertEquals(KawarimiReloadResponse(KawarimiReloadResult.UNCHANGED, emptyList()), client.reload())
    }

    @Test
    fun reloadRequiresAKnownOutcome() {
        enqueue(ITEMS)
        enqueue(ITEMS, reload = "later")
        repeat(2) {
            val error = assertThrows(KawarimiApiException::class.java) { client.reload() }
            assertEquals(200, error.statusCode)
            assertNotNull(error.cause)
        }
    }

    @Test
    fun fetchesRecordedRequests() {
        enqueue(
            """
            [{"id":"$ROW_ID","timestamp":"2023-11-14T22:13:20.500Z","method":"POST","path":"/v1/items",
              "queryItems":[{"name":"dryRun","value":null},{"name":"q","value":"a b"}],"headers":{"accept":"*/*"},
              "body":"{}","matchedOperationId":"createItem","action":"mock","responseStatusCode":201},
             {"id":"$ROW_ID","timestamp":"2023-11-15T07:13:20+09:00","method":"GET","path":"/v1/pets","queryItems":[],
              "headers":{},"body":null,"matchedOperationId":null,"action":"forward","responseStatusCode":null}]
            """,
        )
        val id = UUID.fromString(ROW_ID)
        val expected =
            listOf(
                KawarimiServerRecordedRequest(
                    id = id,
                    timestampMillis = 1_700_000_000_500,
                    method = "POST",
                    path = "/v1/items",
                    queryItems = listOf(RecordedQueryItem("dryRun", null), RecordedQueryItem("q", "a b")),
                    headers = mapOf("accept" to "*/*"),
                    body = "{}",
                    matchedOperationId = "createItem",
                    action = KawarimiServerRecordedRequest.Action.MOCK,
                    responseStatusCode = 201,
                ),
                KawarimiServerRecordedRequest(
                    id = id,
                    timestampMillis = 1_700_000_000_000,
                    method = "GET",
                    path = "/v1/pets",
                    queryItems = emptyList(),
                    headers = emptyMap(),
                    body = null,
                    matchedOperationId = null,
                    action = KawarimiServerRecordedRequest.Action.FORWARD,
                    responseStatusCode = null,
                ),
            )
        assertEquals(expected, client.fetchRequests())
        assertRequest("GET", "/v1/__kawarimi/requests")
    }

    @Test
    fun encodesTheRequestFilters() {
        enqueue("[]")
        val path = "/v1/items/a&b=c+d e/%41"
        client.fetchRequests(operationId = "getItem", path = path, method = "GET")
        val request = server.takeRequest()
        assertEquals("getItem", request.url.queryParameter("operationId"))
        assertEquals(path, request.url.queryParameter("path"))
        assertEquals("GET", request.url.queryParameter("method"))
        // Upstream does not decode "+" as a space.
        assertFalse("+" in request.url.encodedQuery.orEmpty())
    }

    @Test
    fun clearsRecordedRequests() {
        enqueue("{}")
        client.clearRequests()
        assertRequest("DELETE", "/v1/__kawarimi/requests")
    }

    @Test
    fun acceptsServersMountedAtTheRootAndTrailingSlashes() {
        mapOf("/" to "/__kawarimi/status", "/api/v1/" to "/api/v1/__kawarimi/status").forEach { (base, expected) ->
            enqueue("[]")
            KawarimiApiClient(server.url(base).toString()).fetchOverrides()
            assertRequest("GET", expected)
        }
    }

    @Test
    fun rejectsInvalidBaseUrls() {
        listOf("example.com", "http://example.com/?a=b", "http://example.com/#a").forEach {
            assertThrows(IllegalArgumentException::class.java) { KawarimiApiClient(it) }
        }
    }

    @Test
    fun reportsRejectedRequests() {
        val body = "x".repeat(300)
        val calls = listOf<() -> Any>({ client.fetchSpec() }, { client.fetchRequests() }, { client.reset() }, { client.clearRequests() })
        calls.forEach { call ->
            server.enqueue(MockResponse(code = 404, body = body))
            val error = assertThrows(KawarimiApiException::class.java) { call() }
            assertEquals(404, error.statusCode)
            assertEquals(body, error.body)
            assertEquals("HTTP 404 — " + "x".repeat(200), error.message)
            assertNull(error.cause)
        }
    }

    @Test
    fun changesRequireStatus200() {
        server.enqueue(MockResponse(code = 202, body = "[]"))
        assertEquals(202, assertThrows(KawarimiApiException::class.java) { client.reset() }.statusCode)
    }

    @Test
    fun reportsUnreadableBodies() {
        val bodies =
            listOf(
                "",
                "not json",
                "{}",
                "[1]",
                """[{"path":"/v1/items","method":"GET"}]""",
                """[{"path":"/v1/items","method":"GET","statusCode":200,"failureMode":"explode"}]""",
                """[{"path":"/v1/items","method":"GET","statusCode":200,"isEnabled":1}]""",
                """[{"path":"/v1/items","method":"GET","statusCode":200,"isEnabled":"true"}]""",
            )
        bodies.forEach { body ->
            enqueue(body)
            val error = assertThrows(KawarimiApiException::class.java) { client.fetchOverrides() }
            assertEquals(200, error.statusCode)
            assertEquals(body, error.body)
            assertNotNull(error.cause)
        }
    }

    @Test
    fun reportsInvalidBooleansInTheSpec() {
        listOf("1", "\"true\"").forEach { required ->
            enqueue(
                """
                {"meta":{"title":"Items","version":"1.0","serverURL":"https://api.example.com/v1","apiPathPrefix":"/v1"},
                 "endpoints":[{"path":"/v1/items","method":"GET","operationId":"listItems","responses":[],
                   "parameters":[{"location":"query","name":"limit","required":$required}]}]}
                """,
            )
            val error = assertThrows(KawarimiApiException::class.java) { client.fetchSpec() }
            assertEquals(200, error.statusCode)
            assertNotNull(error.cause)
        }
    }

    @Test
    fun reportsConnectionFailuresAsIoExceptions() {
        server.close()
        val error = assertThrows(IOException::class.java) { client.reset() }
        assertTrue(error !is KawarimiApiException)
    }

    private fun enqueue(body: String, reload: String? = null) {
        val response = MockResponse.Builder().body(body)
        reload?.let { response.addHeader("X-Kawarimi-Reload", it) }
        server.enqueue(response.build())
    }

    private fun assertRequest(method: String, target: String): RecordedRequest =
        server.takeRequest().also { assertEquals("$method $target", "${it.method} ${it.target}") }

    private fun assertJson(expected: String, request: RecordedRequest) =
        assertEquals(Json.parseToJsonElement(expected), Json.parseToJsonElement(request.body!!.utf8()))
}
