package io.github.novr.kawarimi.testkit

import io.github.novr.kawarimi.core.HttpMethod
import java.nio.file.Path
import kotlin.io.path.writeText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class DefaultOpenApiSpecParserTest {
    @TempDir
    lateinit var dir: Path

    @Test
    fun yamlAndJsonProduceEqualSpecs() {
        val yaml =
            parse(
                """
                openapi: 3.0.4
                servers:
                  - url: http://127.0.0.1:8080/api
                paths:
                  /items/{id}:
                    get:
                      responses:
                        200:
                          content: { application/json: { schema: { ${'$'}ref: '#/components/schemas/Item' } } }
                        4XX: { description: error }
                        default: { description: other }
                """.trimIndent(),
            )
        val json =
            parse(
                """
                {"openapi":"3.0.4","servers":[{"url":"/api"}],
                 "paths":{"/items/{id}":{"get":{"responses":{"200":{},"4XX":{},"default":{}}}}}}
                """.trimIndent(),
                "json",
            )
        assertEquals(json, yaml)
        assertEquals(setOf(Endpoint(HttpMethod.GET, "/api/items/{id}")), yaml.endpoints())
    }

    @Test
    fun resolvesServerUrls() {
        mapOf(
            "https://example.com" to "",
            "https://example.com/" to "",
            "https://example.com/v1/" to "/v1",
            "//example.com/v1" to "/v1",
            "/v1" to "/v1",
            "v1" to "/v1",
            "https://example.com/a%20b" to "/a%20b",
        ).forEach { (url, expected) ->
            assertEquals(listOf(expected), parse(withServers("- url: '$url'")).basePaths, url)
        }
    }

    @Test
    fun expandsNonStringServerVariables() {
        val servers = "- url: 'https://{host}:{port}/{version}'\n    variables:\n" +
            "      host: { default: example.com }\n      port: { default: 8443 }\n      version: { default: 2 }"
        assertEquals(listOf("/2"), parse(withServers(servers)).basePaths)
    }

    @Test
    fun keepsMultipleBasePathsForExplicitSelection() {
        val spec = parse(withServers("- url: /v1\n  - url: /v2\n  - url: https://example.com/v1"))
        assertEquals(listOf("/v1", "/v2"), spec.basePaths)
        assertEquals(setOf(Endpoint(HttpMethod.GET, "/v2/a")), spec.endpoints("/v2"))
    }

    @Test
    fun recordsUnsupportedPathsAndReadsTheRest() {
        val spec =
            parse(
                """
                openapi: 3.1.0
                paths:
                  /ref: { ${'$'}ref: './other.yaml' }
                  /servers: { servers: [{ url: /x }], get: {} }
                  /op: { get: { servers: [{ url: /x }] }, post: {} }
                  /ok: { get: {} }
                  x-extension: { get: {} }
                """.trimIndent(),
            )
        assertEquals(setOf("/ref", "/servers", "/op"), spec.unsupportedPaths)
        assertEquals(
            setOf(Endpoint(HttpMethod.POST, "/op"), Endpoint(HttpMethod.GET, "/ok")),
            spec.endpoints(),
        )
    }

    @Test
    fun invalidDocumentsFailWithParseException() {
        listOf(
            "a: [" to "yaml",
            "- a" to "yaml",
            "{" to "json",
            "[]" to "json",
            "openapi: 2.0.0\npaths: {}" to "yaml",
            "openapi: 3.10.0\npaths: {}" to "yaml",
            "openapi: 3.0.0" to "yaml",
        ).forEach { (text, extension) ->
            assertThrows(OpenApiParseException::class.java, { parse(text, extension) }, text)
        }
    }

    private fun withServers(servers: String) =
        "openapi: 3.0.0\nservers:\n  $servers\npaths:\n  /a: { get: {} }\n"

    private fun parse(text: String, extension: String = "yaml"): OpenApiSpec =
        DefaultOpenApiSpecParser().parse(dir.resolve("openapi.$extension").apply { writeText(text) })
}
