package io.github.novr.kawarimi.testkit

import io.github.novr.kawarimi.core.OverrideRule

public class ScenarioDefinition(
    public val id: String,
    public val ruleIds: List<String>,
)

public class ScenarioDocument(
    public val rules: List<OverrideRule>,
    public val scenarios: List<ScenarioDefinition>,
) {
    public fun rulesFor(scenarioId: String): List<OverrideRule> {
        val scenario =
            scenarios.firstOrNull { it.id == scenarioId }
                ?: throw IllegalArgumentException("Unknown scenario id: $scenarioId")
        val byId = rules.associateBy { it.id }
        return scenario.ruleIds.map { ruleId ->
            val rule =
                byId[ruleId]
                    ?: throw IllegalArgumentException("Unknown rule id in scenario $scenarioId: $ruleId")
            rule.copy(enabled = true)
        }
    }
}