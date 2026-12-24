package io.github.novr.kawarimi.testkit

import io.github.novr.kawarimi.core.HttpMethod
import io.github.novr.kawarimi.core.KawarimiScenario
import io.github.novr.kawarimi.core.KawarimiScenarioCase
import io.github.novr.kawarimi.core.OverrideRule
import io.github.novr.kawarimi.core.PathMatcher
import io.github.novr.kawarimi.core.RequestMatcher
import io.github.novr.kawarimi.core.StubResponse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ScenarioCoverageVerifierTest {
    private val greet = Endpoint(HttpMethod.GET, "/api/greet")
    private val item = Endpoint(HttpMethod.GET, "/api/items/{id}")
    private val special = Endpoint(HttpMethod.GET, "/api/items/special")

    @Test
    fun reportsOnlyMissingEndpoints() {
        val rules = listOf(rule("g", PathMatcher.Exact("/api/greet")))
        assertEquals(emptyList<String>(), codes(rules, setOf(greet)))
        assertEquals(listOf("MISSING_ENDPOINT_COVERAGE"), codes(rules, setOf(greet, item)))
        assertEquals(emptyList<String>(), codes(rules, setOf(greet, item), ignored = setOf(item)))
    }

    @Test
    fun exactCoversTemplateUnlessStaticPathExists() {
        val rules = listOf(rule("s", PathMatcher.Exact("/api/items/special")))
        assertEquals(emptyList<String>(), codes(rules, setOf(item)))
        assertEquals(listOf("MISSING_ENDPOINT_COVERAGE"), codes(rules, setOf(item, special)))
        assertEquals(listOf("MISSING_ENDPOINT_COVERAGE"), codes(rules, setOf(item, special), ignored = setOf(special)))
    }

    @Test
    fun prefixDoesNotCover() {
        assertEquals(listOf("MISSING_ENDPOINT_COVERAGE"), codes(listOf(rule("p", PathMatcher.Prefix("/api"))), setOf(greet)))
    }

    @Test
    fun disabledRuleCoversOnlyWhenReferencedByScenario() {
        val rules = listOf(rule("g", PathMatcher.Exact("/api/greet")).copy(enabled = false))
        assertEquals(listOf("MISSING_ENDPOINT_COVERAGE"), codes(rules, setOf(greet)))
        assertEquals(emptyList<String>(), codes(rules, setOf(greet), listOf(ScenarioDefinition("s", listOf("g")))))
    }

    @Test
    fun reportsDuplicateScenarioAndOrphanRule() {
        val scenarios = listOf(ScenarioDefinition("s", emptyList()), ScenarioDefinition("s", listOf("x")))
        assertEquals(listOf("DUPLICATE_SCENARIO_ID", "ORPHAN_RULE_ID"), codes(emptyList(), emptySet(), scenarios))
    }

    @Test
    fun conflictRequiresSameMatcherPriorityAndExampleId() {
        val path = PathMatcher.Exact("/api/greet")
        val scenario = listOf(ScenarioDefinition("s", listOf("a", "b")))
        assertEquals(
            listOf("SCENARIO_RULE_CONFLICT"),
            codes(listOf(rule("a", path), rule("b", path)), emptySet(), scenario),
        )
        assertEquals(
            emptyList<String>(),
            codes(listOf(rule("a", path), rule("b", path, mapOf("locale" to "ja"))), emptySet(), scenario),
        )
        assertEquals(
            emptyList<String>(),
            codes(listOf(rule("a", path), rule("b", path).copy(priority = 1)), emptySet(), scenario),
        )
        assertEquals(
            emptyList<String>(),
            codes(listOf(rule("a", path), rule("b", path).copy(exampleId = "empty")), emptySet(), scenario),
        )
        assertEquals(
            listOf("SCENARIO_RULE_CONFLICT"),
            codes(listOf(rule("a", path), rule("b", path).copy(exampleId = "__default")), emptySet(), scenario),
        )
    }

    @Test
    fun stepScenarioReportsItsOwnIssuesOnce() {
        val path = PathMatcher.Exact("/v1/items")
        val rules = listOf(rule("a", path), rule("b", path))
        fun steps(vararg ruleIds: String) =
            ScenarioDefinition(
                id = "s",
                ruleIds = ruleIds.toList(),
                steps = KawarimiScenario("s", "0", ruleIds.mapIndexed { i, id -> KawarimiScenarioCase("$i", ruleId = id) }),
            )
        assertEquals(emptyList<String>(), codes(rules, emptySet(), listOf(steps("a", "b"))))
        assertEquals(listOf("ORPHAN_RULE_ID"), codes(rules, emptySet(), listOf(steps("a", "x"))))
        assertEquals(listOf("DUPLICATE_SCENARIO_ID"), codes(rules, emptySet(), listOf(steps("a"), steps("b"))))
        val mixed = listOf(steps("a"), ScenarioDefinition("s", listOf("b")))
        assertEquals(listOf("DUPLICATE_SCENARIO_ID"), codes(rules, emptySet(), mixed))
    }

    private fun rule(id: String, path: PathMatcher, query: Map<String, String?> = emptyMap()) =
        OverrideRule(id, RequestMatcher(HttpMethod.GET, path, query), StubResponse.json("{}"))

    private fun codes(
        rules: List<OverrideRule>,
        expected: Set<Endpoint>,
        scenarios: List<ScenarioDefinition> = emptyList(),
        ignored: Set<Endpoint> = emptySet(),
    ) = ScenarioCoverageVerifier.verify(ScenarioDocument(rules, scenarios), expected, ignored).issues.map { it.code }
}
