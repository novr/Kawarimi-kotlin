package io.github.novr.kawarimi.testkit

import io.github.novr.kawarimi.core.KawarimiScenario
import io.github.novr.kawarimi.core.OverrideRule

/** @property steps set for a multi-step scenario; [ruleIds] are then the rules its cases reference */
public class ScenarioDefinition(
    public val id: String,
    public val ruleIds: List<String>,
    public val steps: KawarimiScenario? = null,
)

public class ScenarioDocument(
    public val rules: List<OverrideRule>,
    public val scenarios: List<ScenarioDefinition>,
) {
    /** Multi-step scenarios, to be used together with [rules]. */
    public val stepScenarios: List<KawarimiScenario>
        get() = scenarios.mapNotNull { it.steps }

    /**
     * Enables every rule of the scenario, except for a multi-step scenario: its steps also use disabled rules,
     * and enabling them would let several steps answer requests outside the flow.
     */
    public fun rulesFor(scenarioId: String): List<OverrideRule> {
        val scenario =
            scenarios.firstOrNull { it.id == scenarioId }
                ?: throw IllegalArgumentException("Unknown scenario id: $scenarioId")
        val byId = rules.associateBy { it.id }
        return scenario.ruleIds.map { ruleId ->
            val rule =
                byId[ruleId]
                    ?: throw IllegalArgumentException("Unknown rule id in scenario $scenarioId: $ruleId")
            if (scenario.steps == null) rule.copy(enabled = true) else rule
        }
    }
}