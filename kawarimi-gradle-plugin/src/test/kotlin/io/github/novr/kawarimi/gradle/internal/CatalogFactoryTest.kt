package io.github.novr.kawarimi.gradle.internal

import io.github.novr.kawarimi.core.HttpMethod
import io.github.novr.kawarimi.core.OperationDefinition
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CatalogFactoryTest {
    @Test
    fun defaultResponseUsesTwoHundredWhenOnlyDefaultDeclared() {
        val status = CatalogFactory.representativeStatus("DEFAULT", setOf("DEFAULT"))
        assertEquals(200, status)
        assertEquals("DEFAULT", CatalogFactory.resolveKey(status!!, setOf("DEFAULT")))
    }

    @Test
    fun defaultRepresentativeAvoidsCollidingWithExplicitTwoHundred() {
        val declared = setOf("200", "DEFAULT")
        val status = CatalogFactory.representativeStatus("DEFAULT", declared)
        assertEquals(500, status)
        assertEquals("DEFAULT", CatalogFactory.resolveKey(status!!, declared))
    }

    @Test
    fun buildsCatalogWithNamedExampleOnly() {
        val stub =
            OperationStub(
                OperationDefinition("list", HttpMethod.GET, "/api/items", setOf("200")),
                "listItems",
                StubContent(200, """[{"id":1}]""", "application/json"),
                listOf(
                    ResponseVariant("200", null, StubContent(200, """[{"id":1}]""", "application/json")),
                    ResponseVariant("200", "empty", StubContent(200, "[]", "application/json")),
                ),
            )
        val warnings = mutableListOf<String>()
        val entry = CatalogFactory.entries(stub, warnings)
        assertNotNull(entry)
        assertEquals(1, entry!!.options.size)
        assertEquals("empty", entry.options.single().example)
        assertTrue(warnings.isEmpty())
    }
}