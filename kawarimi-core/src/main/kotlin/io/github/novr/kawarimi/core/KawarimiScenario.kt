package io.github.novr.kawarimi.core

/**
 * A flow of steps that answers successive requests with different rules.
 *
 * @property initial `kawarimiId` of the step used when no step has been recorded yet
 */
public data class KawarimiScenario(
    public val scenarioId: String,
    public val initial: String,
    public val cases: List<KawarimiScenarioCase>,
    public val description: String? = null,
)

/**
 * @property kawarimiId step id; cases may share it when their rules match different requests
 * @property ruleId [OverrideRule.id] of the rule that answers this step, even if that rule is disabled
 * @property next `kawarimiId` of the following step; null ends the flow
 */
public data class KawarimiScenarioCase(
    public val kawarimiId: String,
    public val ruleId: String,
    public val next: String? = null,
)
