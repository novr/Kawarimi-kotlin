package io.github.novr.kawarimi.henge

import io.github.novr.kawarimi.core.HttpMethod
import io.github.novr.kawarimi.core.KawarimiScenario
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class HengeFilterTest {
    private val operations =
        listOf(
            operation("listItems", HttpMethod.GET, "/v1/items"),
            operation("createItem", HttpMethod.POST, "/v1/items"),
            operation("fetchProfile", HttpMethod.GET, "/v1/users/{id}"),
            operation("removeUser", HttpMethod.DELETE, "/v1/users/{id}"),
        )
    private val extraRules =
        listOf(
            HengeExtraRuleState("maintenance", enabled = true, HttpMethod.GET, "/v1/*"),
            HengeExtraRuleState("legacy-items", enabled = false, HttpMethod.POST, "/v0/items"),
        )

    @Test
    fun blankQueryKeepsEverything() {
        val all = operations.map { it.operationId } + extraRules.map { it.ruleId }

        assertEquals(all, search(""))
        assertEquals(all, search("  \t"))
    }

    @Test
    fun searchesEachFieldIgnoringCase() {
        assertEquals(listOf("fetchProfile"), search("PROFILE"))
        assertEquals(listOf("fetchProfile", "removeUser"), search("/Users"))
        assertEquals(listOf("removeUser"), search("delete"))
        assertEquals(listOf("createItem", "legacy-items"), search("post"))
        assertEquals(listOf("legacy-items"), search("LEGACY"))
        assertEquals(listOf("legacy-items"), search("/v0"))
    }

    @Test
    fun matchesTheTrimmedQueryWithinASingleField() {
        assertEquals(listOf("listItems", "createItem"), search("  /v1/items\n"))
        assertEquals(emptyList<String>(), search("GET /v1/items"))
    }

    @Test
    fun searchesScenariosByIdAndDescription() {
        val scenario = KawarimiScenario("items-flow", "start", emptyList(), description = "Empty, then an error")
        val state = HengeScenarioState(scenario, emptyList(), targetCount = 0, enabledTargetCount = 0)

        assertEquals(listOf(true, true, false), listOf("ITEMS", " an error ", "pets").map { HengeFilter(it).matches(state) })
    }

    private fun search(query: String): List<String> {
        val filter = HengeFilter(query)
        return operations.filter(filter::matches).map { it.operationId } +
            extraRules.filter(filter::matches).map { it.ruleId }
    }

    private fun operation(operationId: String, method: HttpMethod, path: String) =
        HengeOperationState(
            operationId = operationId,
            method = method,
            path = path,
            enabled = false,
            selectedOption = null,
            custom = false,
            effectiveRuleId = null,
            options = emptyList(),
        )
}
