package io.github.novr.kawarimi.core

/** Reports scenario mistakes that resolution would silently turn into a fallback. */
public object KawarimiScenarioValidator {
    public fun validate(
        scenarios: List<KawarimiScenario>,
        rules: List<OverrideRule>,
    ): List<ValidationIssue> {
        val issues = mutableListOf<ValidationIssue>()
        val rulesById = rules.associateBy { it.id }
        val seenIds = mutableSetOf<String>()
        scenarios.forEach { scenario ->
            val scenarioId = KawarimiScenarioTokens.normalize(scenario.scenarioId)
            if (scenarioId == null) {
                issues += error("INVALID_SCENARIO_ID", "Invalid scenarioId: '${scenario.scenarioId}'")
            } else if (!seenIds.add(scenarioId)) {
                issues += error("DUPLICATE_SCENARIO_ID", "Duplicate scenarioId: $scenarioId")
            }
            validateSteps(scenario, rulesById, issues)
        }
        return issues
    }

    private fun validateSteps(
        scenario: KawarimiScenario,
        rulesById: Map<String, OverrideRule>,
        issues: MutableList<ValidationIssue>,
    ) {
        val label = "Scenario ${scenario.scenarioId}"
        val steps = scenario.cases.mapNotNull { KawarimiScenarioTokens.normalize(it.kawarimiId) }.toSet()
        val initial = KawarimiScenarioTokens.normalize(scenario.initial)
        if (initial == null) {
            issues += error("INVALID_INITIAL", "$label has an invalid initial: '${scenario.initial}'")
        } else if (initial !in steps) {
            issues += error("INITIAL_CASE_NOT_FOUND", "$label has no case for initial: $initial")
        }

        val seenCases = mutableSetOf<Pair<String, RequestMatcher>>()
        scenario.cases.forEach { case ->
            val rule = rulesById[case.ruleId]
            if (rule == null) {
                issues += error("ORPHAN_RULE_ID", "$label references an unknown rule id: ${case.ruleId}", case.ruleId)
            }
            case.next?.let { raw ->
                val next = KawarimiScenarioTokens.normalize(raw)
                if (next == null) {
                    issues += error("INVALID_NEXT", "$label case ${case.kawarimiId} has an invalid next: '$raw'", case.ruleId)
                } else if (next !in steps) {
                    issues +=
                        ValidationIssue(
                            severity = Severity.WARNING,
                            code = "NEXT_CASE_NOT_FOUND",
                            ruleId = case.ruleId,
                            message = "$label case ${case.kawarimiId} has no case for next: $next",
                        )
                }
            }
            val step = KawarimiScenarioTokens.normalize(case.kawarimiId)
            if (step == null) {
                issues += error("INVALID_KAWARIMI_ID", "$label has an invalid kawarimiId: '${case.kawarimiId}'", case.ruleId)
            } else if (rule != null && !seenCases.add(step to rule.matcher)) {
                issues += error("DUPLICATE_CASE", "$label has several cases for $step that match the same request", case.ruleId)
            }
        }
    }

    private fun error(code: String, message: String, ruleId: String? = null) =
        ValidationIssue(severity = Severity.ERROR, code = code, ruleId = ruleId, message = message)
}
