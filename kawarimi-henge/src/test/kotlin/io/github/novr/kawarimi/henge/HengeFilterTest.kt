package io.github.novr.kawarimi.henge

import io.github.novr.kawarimi.core.HttpMethod
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class HengeFilterTest {
    private val operations =
        listOf(
            operation("listCoins", HttpMethod.GET, "/v1/coins"),
            operation("createCoin", HttpMethod.POST, "/v1/coins"),
            operation("fetchProfile", HttpMethod.GET, "/v1/users/{id}"),
            operation("removeUser", HttpMethod.DELETE, "/v1/users/{id}"),
        )
    private val extraRules =
        listOf(
            HengeExtraRuleState("maintenance", enabled = true, HttpMethod.GET, "/v1/*"),
            HengeExtraRuleState("legacy-coins", enabled = false, HttpMethod.POST, "/v0/purchase"),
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
        assertEquals(listOf("createCoin", "legacy-coins"), search("post"))
        assertEquals(listOf("legacy-coins"), search("LEGACY"))
        assertEquals(listOf("legacy-coins"), search("/v0"))
    }

    @Test
    fun matchesTheTrimmedQueryWithinASingleField() {
        assertEquals(listOf("listCoins", "createCoin"), search("  /v1/coins\n"))
        assertEquals(emptyList<String>(), search("GET /v1/coins"))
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
