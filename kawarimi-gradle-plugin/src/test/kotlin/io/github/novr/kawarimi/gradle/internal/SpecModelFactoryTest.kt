package io.github.novr.kawarimi.gradle.internal

import java.nio.file.Path
import java.time.Duration
import kotlin.io.path.writeText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.ThrowingSupplier
import org.junit.jupiter.api.io.TempDir

class SpecModelFactoryTest {
    @TempDir
    lateinit var dir: Path

    @Test
    fun denselyConnectedSchemasStaySmall() {
        val names = (0 until 12).map { "S$it" }
        val properties = names.joinToString { "$it: { \$ref: '#/components/schemas/$it' }" }
        val schemas = names.joinToString("\n") { "    $it: { type: object, properties: { id: { type: integer }, $properties } }" }
        val model =
            assertTimeoutPreemptively(
                Duration.ofSeconds(10),
                ThrowingSupplier {
                    create(
                        "  /a: { get: { responses: { 200: { content: { application/json: { schema: { \$ref: '#/components/schemas/S0' } } } } } } }",
                        "components:\n  schemas:\n$schemas",
                    )
                },
            )
        assertTrue(model.stubs.single().response.body.length < 1_000_000)
        assertEquals(1, model.warnings.size, model.warnings.toString())
    }

    @Test
    fun pathsArePercentEncodedLikeRequests() {
        val model = create("  /商品 一覧/{商品}: { get: { operationId: a, responses: { 204: {} } } }")
        assertEquals("/%E5%95%86%E5%93%81%20%E4%B8%80%E8%A6%A7/{商品}", model.stubs.single().definition.path)
    }

    @Test
    fun undocumentedDefaultsAndMethodsAreReported() {
        val model =
            create(
                """
                |  /errors: { get: { operationId: onlyErrors, responses: { 4XX: {} } } }
                |  /trace: { trace: { responses: { 200: {} } } }
                """.trimMargin(),
            )
        assertTrue(model.warnings.any { it.startsWith("onlyErrors:") }, model.warnings.toString())
        assertTrue(model.warnings.any { it.startsWith("/trace:") }, model.warnings.toString())
    }

    @Test
    fun bracketedTextIsNotMistakenForSerializedJson() {
        val model = create("  /a: { get: { responses: { 200: { content: { application/json: { example: '[draft]' } } } } } }")
        assertEquals("\"[draft]\"", model.stubs.single().response.body)
    }

    @Test
    fun unusableExamplesAreReportedByName() {
        val examples = "{ good: { value: 1 }, remote: { externalValue: 'http://x/y.json' } }"
        val model =
            create("  /a: { get: { responses: { 204: {}, 404: { content: { application/json: { examples: $examples } } } } } }")
        assertTrue(model.warnings.any { "404" in it && "remote" in it }, model.warnings.toString())
    }

    private fun create(paths: String, rest: String = ""): SpecModel {
        val file = dir.resolve("openapi.yaml")
        file.writeText("openapi: 3.0.0\npaths:\n$paths\n$rest\n")
        return SpecModelFactory.create(file, null)
    }
}
