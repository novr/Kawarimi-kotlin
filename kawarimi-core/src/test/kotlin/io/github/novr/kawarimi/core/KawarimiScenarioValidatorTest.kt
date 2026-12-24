package io.github.novr.kawarimi.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class KawarimiScenarioValidatorTest {
    private val rules = listOf(rule("a"), rule("b"), rule("other", "/v1/pets"))
    private val valid =
        KawarimiScenario(
            scenarioId = "items",
            initial = "first",
            cases =
                listOf(
                    KawarimiScenarioCase("first", ruleId = "a", next = "second"),
                    KawarimiScenarioCase("first", ruleId = "other"),
                    KawarimiScenarioCase("second", ruleId = "b"),
                ),
        )

    @Test
    fun acceptsStepsSharingAnIdOnDifferentRequests() {
        assertEquals(emptyList<ValidationIssue>(), KawarimiScenarioValidator.validate(listOf(valid), rules))
    }

    @Test
    fun reportsInvalidIds() {
        assertCodes(listOf("INVALID_SCENARIO_ID"), valid.copy(scenarioId = "bad id"))
        assertCodes(listOf("DUPLICATE_SCENARIO_ID"), valid, valid.copy(scenarioId = " items "))
        assertCodes(listOf("INVALID_INITIAL"), valid.copy(initial = ""))
        assertCodes(listOf("INITIAL_CASE_NOT_FOUND"), valid.copy(initial = "unknown"))
        assertCodes(listOf("INVALID_KAWARIMI_ID"), valid.withCase(KawarimiScenarioCase("bad id", ruleId = "a")))
        assertCodes(listOf("INVALID_NEXT"), valid.withCase(KawarimiScenarioCase("third", ruleId = "a", next = "bad id")))
    }

    @Test
    fun reportsBrokenReferences() {
        assertCodes(listOf("ORPHAN_RULE_ID"), valid.withCase(KawarimiScenarioCase("third", ruleId = "missing")))
        assertCodes(listOf("DUPLICATE_CASE"), valid.withCase(KawarimiScenarioCase("first", ruleId = "b")))
    }

    @Test
    fun missingNextCaseIsAWarning() {
        val scenario = valid.withCase(KawarimiScenarioCase("third", ruleId = "a", next = "unknown"))
        val issue = KawarimiScenarioValidator.validate(listOf(scenario), rules).single()
        assertEquals("NEXT_CASE_NOT_FOUND" to Severity.WARNING, issue.code to issue.severity)
    }

    private fun assertCodes(expected: List<String>, vararg scenarios: KawarimiScenario) =
        assertEquals(expected, KawarimiScenarioValidator.validate(scenarios.toList(), rules).map { it.code })

    private fun KawarimiScenario.withCase(case: KawarimiScenarioCase) = copy(cases = cases + case)

    private fun rule(id: String, path: String = "/v1/items") =
        OverrideRule(id, RequestMatcher(HttpMethod.GET, PathMatcher.Exact(path)), StubResponse.json("{}"))
}
