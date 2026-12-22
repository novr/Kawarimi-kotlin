package io.github.novr.kawarimi.openapi

import java.nio.file.Path
import kotlin.io.path.writeText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class OpenApiDocumentTest {
    @TempDir
    lateinit var dir: Path

    @Test
    fun resolvesLocalReferences() {
        val document =
            read(
                """
                openapi: 3.1.0
                paths: {}
                components:
                  x:
                    a/b: { value: 1 }
                    alias: { ${'$'}ref: '#/components/x/a~1b' }
                    loop: { ${'$'}ref: '#/components/x/loop' }
                """.trimIndent(),
            )
        fun ref(target: String) = document.resolve(mapOf("\$ref" to target))
        assertEquals(mapOf("value" to 1), ref("#/components/x/alias"))
        assertEquals(mapOf("value" to 1), ref("#/components/x/a%2Fb".replace("%2F", "~1")))
        assertNull(ref("#/components/x/loop"))
        assertNull(ref("#/components/x/none"))
        assertNull(ref("other.yaml#/a"))
    }

    @Test
    fun ambiguousBasePathMustBeExplicit() {
        val document = read("openapi: 3.0.0\nservers: [{ url: /v1 }, { url: /v2 }]\npaths: {}")
        assertThrows(IllegalArgumentException::class.java) { BasePaths.select(document.basePaths, null) }
        assertEquals("/v2/a", BasePaths.join(BasePaths.select(document.basePaths, "/v2"), "/a"))
    }

    @Test
    fun malformedJsonIsReportedAsDocumentError() {
        val file = dir.resolve("openapi.json").apply { writeText("""{"openapi":"3.0.0","paths":{"/a":tru}}""") }
        assertThrows(OpenApiDocumentException::class.java) { OpenApiDocument.read(file) }
    }

    private fun read(text: String) = OpenApiDocument.read(dir.resolve("openapi.yaml").apply { writeText(text) })
}
