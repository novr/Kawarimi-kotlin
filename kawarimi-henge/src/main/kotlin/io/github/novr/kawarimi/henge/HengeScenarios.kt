package io.github.novr.kawarimi.henge

import io.github.novr.kawarimi.core.KawarimiScenario
import io.github.novr.kawarimi.core.KawarimiScenarioCase
import io.github.novr.kawarimi.core.KawarimiScenarioTokens
import io.github.novr.kawarimi.core.MutableRuleStore
import io.github.novr.kawarimi.core.OverrideRule

/** Enables and disables the rules that scenarios reference. Which scenario plays is up to the interceptor. */
internal class HengeScenarios(
    private val store: MutableRuleStore,
    private val scenarios: List<KawarimiScenario>,
    private val resetRules: List<OverrideRule>,
) {
    fun states(): List<HengeScenarioState> {
        val rules = store.currentSnapshot().rules
        val rulesById = rules.associateBy { it.id }
        return scenarios.map { scenario ->
            val targets = targets(scenario, rules)
            HengeScenarioState(
                scenario = scenario,
                steps = scenario.cases.map { HengeScenarioStep(it, rulesById[it.ruleId]) },
                targetCount = targets.size,
                enabledTargetCount = targets.count { it.enabled },
            )
        }
    }

    /** Enables one rule per matcher and disables the other rules with that matcher, which could answer instead. */
    fun enable(scenario: KawarimiScenario) =
        updateIfChanged { rules ->
            val targets = targets(scenario, rules)
            val targetIds = targets.map { it.id }.toSet()
            val matchers = targets.map { it.matcher }.toSet()
            rules.map { if (it.matcher in matchers) it.copy(enabled = it.id in targetIds) else it }
        }

    /**
     * Restores the baseline rules of matchers left without an enabled rule, because their requests would otherwise
     * reach the network. A matcher that still has one, such as another scenario's, keeps it.
     */
    fun disable(scenario: KawarimiScenario) =
        updateIfChanged { rules ->
            val steps = referencedRules(scenario, rules)
            val stepIds = steps.map { it.id }.toSet()
            val answeredMatchers = rules.filter { it.enabled && it.id !in stepIds }.map { it.matcher }.toSet()
            val matchers = steps.map { it.matcher }.toSet() - answeredMatchers
            val baselineIds = resetRules.filter { it.enabled && it.matcher in matchers }.map { it.id }.toSet()
            rules.map { rule ->
                when {
                    rule.id in stepIds -> rule.copy(enabled = false)
                    rule.id in baselineIds && rule.matcher in matchers -> rule.copy(enabled = true)
                    else -> rule
                }
            }
        }

    private fun updateIfChanged(transform: (List<OverrideRule>) -> List<OverrideRule>) {
        val current = store.currentSnapshot().rules
        if (transform(current) != current) store.update(transform)
    }

    private fun targets(scenario: KawarimiScenario, rules: List<OverrideRule>): List<OverrideRule> {
        val initial = KawarimiScenarioTokens.normalize(scenario.initial)
        val initialIds =
            scenario.cases
                .filter { initial != null && KawarimiScenarioTokens.normalize(it.kawarimiId) == initial }
                .map { it.ruleId }
                .toSet()
        return referencedRules(scenario, rules)
            .groupBy { it.matcher }
            .values
            .map { group -> group.firstOrNull { it.id in initialIds } ?: group.first() }
    }

    private fun referencedRules(scenario: KawarimiScenario, rules: List<OverrideRule>): List<OverrideRule> {
        val rulesById = rules.associateBy { it.id }
        return scenario.cases.mapNotNull { rulesById[it.ruleId] }.distinctBy { it.id }
    }
}

internal class HengeScenarioState(
    val scenario: KawarimiScenario,
    val steps: List<HengeScenarioStep>,
    val targetCount: Int,
    val enabledTargetCount: Int,
) {
    val canEnable: Boolean get() = targetCount > 0
    val canDisable: Boolean get() = steps.any { it.rule?.enabled == true }
}

/** @property rule null if the store has no rule with the id that [case] references */
internal class HengeScenarioStep(val case: KawarimiScenarioCase, val rule: OverrideRule?)
