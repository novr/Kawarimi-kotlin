package io.github.novr.kawarimi.henge

import io.github.novr.kawarimi.core.AtomicRuleStore
import io.github.novr.kawarimi.core.HttpMethod
import io.github.novr.kawarimi.core.KawarimiScenario
import io.github.novr.kawarimi.core.KawarimiScenarioCase
import io.github.novr.kawarimi.core.OverrideRule
import io.github.novr.kawarimi.core.PathMatcher
import io.github.novr.kawarimi.core.RequestMatcher
import io.github.novr.kawarimi.core.StubResponse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HengeScenariosTest {
    private val listItems = rule("listItems", "/v1/items")
    private val itemsEmpty = rule("items-empty", "/v1/items", enabled = false)
    private val itemsError = rule("items-error", "/v1/items", enabled = false)
    private val listPets = rule("listPets", "/v1/pets")
    private val petsEmpty = rule("pets-empty", "/v1/pets", enabled = false)
    private val baseline = listOf(listItems, itemsEmpty, itemsError, listPets, petsEmpty)
    private val scenario =
        scenario(
            initial = "start",
            KawarimiScenarioCase("failed", "items-error"),
            KawarimiScenarioCase("start", "items-empty", next = "failed"),
            KawarimiScenarioCase("start", "pets-empty"),
        )

    @Test
    fun enablesTheInitialRulePerMatcherAndDisablesItsPeers() {
        val store = AtomicRuleStore(baseline)
        val scenarios = HengeScenarios(store, listOf(scenario), baseline)

        scenarios.enable(scenario)

        assertEquals(setOf("items-empty", "pets-empty"), store.enabledIds())
        val state = scenarios.states().single()
        assertEquals(2, state.targetCount)
        assertEquals(2, state.enabledTargetCount)
    }

    @Test
    fun enablesTheFirstRuleWithoutAnInitialOne() {
        val store = AtomicRuleStore(baseline)
        val scenario =
            scenario("pets", KawarimiScenarioCase("failed", "items-error"), KawarimiScenarioCase("start", "items-empty"))

        HengeScenarios(store, listOf(scenario), baseline).enable(scenario)

        assertEquals(setOf("items-error", "listPets"), store.enabledIds())
    }

    @Test
    fun prefersARuleWhoseLaterCaseIsInitial() {
        val store = AtomicRuleStore(baseline)
        val scenario =
            scenario(
                "start",
                KawarimiScenarioCase("failed", "items-error"),
                KawarimiScenarioCase("retry", "items-empty"),
                KawarimiScenarioCase("start", "items-empty"),
            )

        HengeScenarios(store, listOf(scenario), baseline).enable(scenario)

        assertEquals(setOf("items-empty", "listPets"), store.enabledIds())
    }

    @Test
    fun leavesRulesForOtherRequestsAlone() {
        val secondPage = rule("items-page-2", "/v1/items", query = mapOf("page" to "2"))
        val otherHost = rule("items-other-host", "/v1/items", host = "api.example.com")
        val rules = baseline + secondPage + otherHost
        val store = AtomicRuleStore(rules)
        val scenarios = HengeScenarios(store, listOf(scenario), rules)

        scenarios.enable(scenario)
        assertTrue(store.enabledIds().containsAll(setOf("items-page-2", "items-other-host")))
        scenarios.disable(scenario)
        assertEquals(rules, store.currentSnapshot().rules)
    }

    @Test
    fun disablingRestoresOnlyRulesEnabledInTheBaseline() {
        val added = rule("items-added", "/v1/items")
        val offInBaseline = rule("items-off", "/v1/items", enabled = false)
        val store = AtomicRuleStore(baseline + added + offInBaseline)
        val scenarios = HengeScenarios(store, listOf(scenario), baseline + offInBaseline)

        scenarios.enable(scenario)
        scenarios.disable(scenario)

        assertEquals(setOf("listItems", "listPets"), store.enabledIds())
    }

    @Test
    fun disablingKeepsTheRuleOfAnotherScenarioInsteadOfTheBaseline() {
        val rules = baseline + rule("b-items", "/v1/items", enabled = false)
        val other = scenario("start", KawarimiScenarioCase("start", "b-items"))
        val store = AtomicRuleStore(rules)
        val scenarios = HengeScenarios(store, listOf(scenario, other), rules)

        scenarios.enable(scenario)
        scenarios.enable(other)
        scenarios.disable(scenario)
        assertEquals(setOf("b-items", "listPets"), store.enabledIds())

        scenarios.disable(other)
        assertEquals(rules, store.currentSnapshot().rules)
    }

    @Test
    fun disablingTurnsOffStepsThatTheBaselineEnables() {
        val scenario = scenario("start", KawarimiScenarioCase("start", "listItems"))
        val store = AtomicRuleStore(baseline)

        HengeScenarios(store, listOf(scenario), baseline).disable(scenario)

        assertEquals(setOf("listPets"), store.enabledIds())
    }

    @Test
    fun disablingTurnsOffStepsThatAreNotTargets() {
        val store = AtomicRuleStore(listOf(itemsEmpty, itemsError.copy(enabled = true)))
        val scenarios = HengeScenarios(store, listOf(scenario), emptyList())
        assertEquals(0, scenarios.states().single().enabledTargetCount)
        assertTrue(scenarios.states().single().canDisable)

        scenarios.disable(scenario)

        assertEquals(emptySet<String>(), store.enabledIds())
        assertFalse(scenarios.states().single().canDisable)
    }

    @Test
    fun ignoresStepsWithoutARule() {
        val scenario = scenario("start", KawarimiScenarioCase("start", "unknown"))
        val store = AtomicRuleStore(baseline)
        val scenarios = HengeScenarios(store, listOf(scenario), baseline)

        scenarios.enable(scenario)
        scenarios.disable(scenario)

        val state = scenarios.states().single()
        assertNull(state.steps.single().rule)
        assertFalse(state.canEnable)
        assertFalse(state.canDisable)
        assertEquals(1, store.currentSnapshot().version)
    }

    @Test
    fun writesAndNotifiesOncePerChange() {
        val store = AtomicRuleStore(baseline)
        var notifications = 0
        val scenarios = HengeScenarios(NotifyingRuleStore(store) { notifications++ }, listOf(scenario), baseline)

        repeat(2) { scenarios.enable(scenario) }
        assertEquals(1, notifications)
        repeat(2) { scenarios.disable(scenario) }
        assertEquals(2, notifications)
        assertEquals(baseline, store.currentSnapshot().rules)
    }

    private fun AtomicRuleStore.enabledIds(): Set<String> =
        currentSnapshot().rules.filter { it.enabled }.map { it.id }.toSet()

    private fun scenario(initial: String, vararg cases: KawarimiScenarioCase) =
        KawarimiScenario("items", initial, cases.toList())

    private fun rule(
        id: String,
        path: String,
        enabled: Boolean = true,
        query: Map<String, String?> = emptyMap(),
        host: String? = null,
    ) = OverrideRule(
        id,
        RequestMatcher(HttpMethod.GET, PathMatcher.Exact(path), query = query, host = host),
        StubResponse.json("""{"id":"$id"}"""),
        enabled = enabled,
    )
}
