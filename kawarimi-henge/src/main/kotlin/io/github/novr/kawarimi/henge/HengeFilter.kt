package io.github.novr.kawarimi.henge

internal class HengeFilter(query: String) {
    private val query = query.trim()

    fun matches(operation: HengeOperationState): Boolean =
        matchesAny(operation.method.name, operation.path, operation.operationId)

    fun matches(rule: HengeExtraRuleState): Boolean = matchesAny(rule.method.name, rule.path, rule.ruleId)

    fun matches(scenario: HengeScenarioState): Boolean =
        matchesAny(scenario.scenario.scenarioId, scenario.scenario.description.orEmpty())

    private fun matchesAny(vararg fields: String): Boolean = fields.any { it.contains(query, ignoreCase = true) }
}
