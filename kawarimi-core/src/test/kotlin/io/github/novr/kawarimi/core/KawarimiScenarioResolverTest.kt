package io.github.novr.kawarimi.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class KawarimiScenarioResolverTest {
    private val rules =
        listOf(
            rule("empty", PathMatcher.Exact("/v1/items")).copy(enabled = false),
            rule("filled", PathMatcher.Exact("/v1/items")),
            rule("detail", PathMatcher.Template("/v1/items/{id}")),
        )
    private val scenario =
        KawarimiScenario(
            scenarioId = "items",
            initial = "first",
            cases =
                listOf(
                    KawarimiScenarioCase("first", ruleId = "empty", next = "second"),
                    KawarimiScenarioCase("second", ruleId = "filled"),
                    KawarimiScenarioCase("second", ruleId = "detail", next = "first"),
                    KawarimiScenarioCase("orphan", ruleId = "missing"),
                    KawarimiScenarioCase("twice", ruleId = "empty"),
                    KawarimiScenarioCase("twice", ruleId = "filled"),
                ),
        )

    @Test
    fun startsAtInitialAndIgnoresEnabled() {
        listOf(null, "", "bad id").forEach { assertMatched("empty", "second", resolve(kawarimiId = it)) }
    }

    @Test
    fun casesSharingAStepAreSelectedByTheirRules() {
        assertMatched("filled", null, resolve(kawarimiId = " second "))
        assertMatched("detail", "first", resolve(kawarimiId = "second", path = "/v1/items/42"))
    }

    @Test
    fun usesEveryConditionOfTheRule() {
        val hostRule = rule("empty", PathMatcher.Exact("/v1/items"), host = "api.example.com")
        assertMatched("empty", "second", resolve(rules = listOf(hostRule), host = "api.example.com"))
        assertFallback(
            KawarimiScenarioFallbackReason.CASE_NOT_FOUND,
            resolve(rules = listOf(hostRule), host = "other.example.com"),
        )
    }

    @Test
    fun reportsWhyTheScenarioDoesNotApply() {
        assertFallback(KawarimiScenarioFallbackReason.SCENARIO_ID_MISSING, resolve(scenarioId = null))
        assertFallback(KawarimiScenarioFallbackReason.INVALID_TOKEN, resolve(scenarioId = "bad id"))
        assertFallback(KawarimiScenarioFallbackReason.SCENARIO_NOT_FOUND, resolve(scenarioId = "ITEMS"))
        assertFallback(KawarimiScenarioFallbackReason.INVALID_TOKEN, resolve(scenario = scenario.copy(initial = " ")))
        assertFallback(KawarimiScenarioFallbackReason.CASE_NOT_FOUND, resolve(kawarimiId = "unknown"))
        assertFallback(KawarimiScenarioFallbackReason.CASE_NOT_FOUND, resolve(path = "/v1/pets"))
        assertFallback(KawarimiScenarioFallbackReason.RULE_NOT_FOUND, resolve(kawarimiId = "orphan"))
        assertFallback(KawarimiScenarioFallbackReason.DUPLICATE_CASES, resolve(kawarimiId = "twice"))
    }

    private fun resolve(
        scenarioId: String? = "items",
        kawarimiId: String? = null,
        path: String = "/v1/items",
        host: String? = null,
        rules: List<OverrideRule> = this.rules,
        scenario: KawarimiScenario = this.scenario,
    ) = KawarimiScenarioResolver.resolve(
        scenarios = listOf(scenario),
        snapshot = AtomicRuleStore(rules).currentSnapshot(),
        request = KawarimiRequest(HttpMethod.GET, path, host = host),
        scenarioId = scenarioId,
        kawarimiId = kawarimiId,
    )

    private fun assertMatched(ruleId: String, next: String?, actual: KawarimiScenarioResolution) {
        assertTrue(actual is KawarimiScenarioResolution.Matched, (actual as? KawarimiScenarioResolution.Fallback)?.reason?.name)
        actual as KawarimiScenarioResolution.Matched
        assertEquals(ruleId to next, actual.match.rule.id to actual.nextKawarimiId)
    }

    private fun assertFallback(reason: KawarimiScenarioFallbackReason, actual: KawarimiScenarioResolution) =
        assertEquals(reason, (actual as? KawarimiScenarioResolution.Fallback)?.reason)

    private fun rule(id: String, path: PathMatcher, host: String? = null) =
        OverrideRule(id, RequestMatcher(HttpMethod.GET, path, host = host), StubResponse.json("{}"))
}
