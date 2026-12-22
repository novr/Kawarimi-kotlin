package io.github.novr.kawarimi.testkit

import io.github.novr.kawarimi.core.HttpMethod
import io.github.novr.kawarimi.core.OverrideRule
import io.github.novr.kawarimi.core.PathMatcher
import io.github.novr.kawarimi.core.RequestMatcher
import io.github.novr.kawarimi.core.Severity
import io.github.novr.kawarimi.core.StubResponse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OpenApiAlignmentVerifierTest {
    private val spec =
        OpenApiSpec(
            basePaths = listOf("/api"),
            operations =
                listOf(
                    op(HttpMethod.GET, "/greet"),
                    op(HttpMethod.GET, "/items", "2XX"),
                    op(HttpMethod.GET, "/items/{id}"),
                    op(HttpMethod.DELETE, "/items/{id}", "DEFAULT"),
                    op(HttpMethod.GET, "/items/special"),
                    op(HttpMethod.GET, "/files/{name}.json"),
                ),
            unsupportedPaths = setOf("/external/{id}"),
        )

    @Test
    fun exactMatchesTemplatedOperation() {
        assertEquals(emptyList<String>(), codes(PathMatcher.Exact("/api/items/42")))
        assertEquals(emptyList<String>(), codes(PathMatcher.Exact("/api/items/a%20b")))
        assertEquals(emptyList<String>(), codes(PathMatcher.Exact("/api/files/a.json")))
    }

    @Test
    fun templateIgnoresParameterNames() {
        assertEquals(emptyList<String>(), codes(PathMatcher.Template("/api/items/{itemId}")))
        assertEquals(listOf("PATH_NOT_FOUND"), codes(PathMatcher.Template("/api/{x}/special")))
    }

    @Test
    fun wrongMethodListsDefinedMethods() {
        val issue = verify(PathMatcher.Exact("/api/greet"), HttpMethod.POST).single()
        assertEquals("METHOD_NOT_DEFINED", issue.code)
        assertEquals(Severity.ERROR, issue.severity)
        assertTrue(issue.message.contains("GET"))
    }

    @Test
    fun staticPathWinsOverTemplate() {
        assertEquals(listOf("METHOD_NOT_DEFINED"), codes(PathMatcher.Exact("/api/items/special"), HttpMethod.DELETE))
    }

    @Test
    fun prefixNeedsOperationWithSameMethod() {
        assertEquals(emptyList<String>(), codes(PathMatcher.Prefix("/api/items")))
        assertEquals(emptyList<String>(), codes(PathMatcher.Prefix("/api/items/42")))
        assertEquals(listOf("METHOD_NOT_DEFINED"), codes(PathMatcher.Prefix("/api/items"), HttpMethod.PUT))
        assertEquals(listOf("PATH_NOT_FOUND"), codes(PathMatcher.Prefix("/api/none")))
    }

    @Test
    fun ruleOnUnsupportedPathIsUnverifiable() {
        listOf(PathMatcher.Exact("/api/external/1"), PathMatcher.Template("/api/external/{x}"), PathMatcher.Prefix("/api/external"))
            .forEach { path ->
                val issue = verify(path).single()
                assertEquals("UNVERIFIABLE_RULE", issue.code)
                assertEquals(Severity.WARNING, issue.severity)
            }
    }

    @Test
    fun unsupportedPathsAreAlwaysWarned() {
        val issue = OpenApiAlignmentVerifier.verify(emptyList(), spec).issues.single()
        assertEquals("UNSUPPORTED_PATH", issue.code)
    }

    @Test
    fun hintsAtMissingAndDuplicatedBasePath() {
        assertTrue(verify(PathMatcher.Exact("/greet")).single().message.contains("Candidates: /api/greet"))
        assertTrue(verify(PathMatcher.Exact("/api/api/greet")).single().message.contains("Candidates: /api/greet"))
    }

    @Test
    fun undefinedStatusIsWarning() {
        val notFound = StubResponse.empty(404)
        val issue = verify(PathMatcher.Exact("/api/greet"), response = notFound).single()
        assertEquals("STATUS_NOT_DEFINED", issue.code)
        assertEquals(Severity.WARNING, issue.severity)
        assertEquals(emptyList<String>(), codes(PathMatcher.Exact("/api/items/1"), HttpMethod.DELETE, notFound))
        assertEquals(emptyList<String>(), codes(PathMatcher.Exact("/api/items"), response = StubResponse.empty(204)))
    }

    @Test
    fun disabledRulesAreChecked() {
        val rule = rule(PathMatcher.Exact("/api/none"), HttpMethod.GET, StubResponse.empty()).copy(enabled = false)
        assertTrue(OpenApiAlignmentVerifier.verify(listOf(rule), spec).issues.any { it.code == "PATH_NOT_FOUND" })
    }

    @Test
    fun ambiguousBasePathMustBeExplicit() {
        val multiple = spec.copy(basePaths = listOf("/v1", "/v2"))
        val rules = listOf(rule(PathMatcher.Exact("/v2/greet"), HttpMethod.GET, StubResponse.json("{}")))
        assertThrows(IllegalArgumentException::class.java) { multiple.endpoints() }
        assertThrows(IllegalArgumentException::class.java) { OpenApiAlignmentVerifier.verify(rules, multiple) }
        assertTrue(OpenApiAlignmentVerifier.verify(rules, multiple, "/v2").isValid)
    }

    private fun op(method: HttpMethod, path: String, response: String = "200") =
        OpenApiOperation(Endpoint(method, path), setOf(response))

    private fun rule(path: PathMatcher, method: HttpMethod, response: StubResponse) =
        OverrideRule("r", RequestMatcher(method, path), response)

    private fun verify(
        path: PathMatcher,
        method: HttpMethod = HttpMethod.GET,
        response: StubResponse = StubResponse.json("{}"),
    ) = OpenApiAlignmentVerifier.verify(listOf(rule(path, method, response)), spec).issues
        .filter { it.code != "UNSUPPORTED_PATH" }

    private fun codes(
        path: PathMatcher,
        method: HttpMethod = HttpMethod.GET,
        response: StubResponse = StubResponse.json("{}"),
    ) = verify(path, method, response).map { it.code }
}
