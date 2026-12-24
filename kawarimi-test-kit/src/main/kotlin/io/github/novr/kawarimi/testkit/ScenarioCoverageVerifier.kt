package io.github.novr.kawarimi.testkit

import io.github.novr.kawarimi.core.PathMatcher
import io.github.novr.kawarimi.core.RequestMatcher
import io.github.novr.kawarimi.core.RuleValidator
import io.github.novr.kawarimi.core.Severity
import io.github.novr.kawarimi.testkit.internal.PathTemplates
import io.github.novr.kawarimi.testkit.internal.describe

public object ScenarioCoverageVerifier {
    public fun verify(
        document: ScenarioDocument,
        expected: Set<Endpoint>,
        ignored: Set<Endpoint> = emptySet(),
    ): VerificationReport {
        val issues = mutableListOf<VerificationIssue>()
        RuleValidator.validate(document.rules).forEach { issue ->
            issues +=
                VerificationIssue(
                    severity = issue.severity,
                    code = issue.code,
                    ruleId = issue.ruleId,
                    message = issue.message,
                )
        }
        val scenarioIds = document.scenarios.map { it.id }
        scenarioIds.groupingBy { it }.eachCount().filter { it.value > 1 }.keys.forEach { id ->
            issues +=
                VerificationIssue(
                    severity = Severity.ERROR,
                    code = "DUPLICATE_SCENARIO_ID",
                    ruleId = null,
                    message = "Duplicate scenarioId: $id",
                )
        }
        val ruleIds = document.rules.map { it.id }.toSet()
        document.scenarios.forEach { scenario ->
            scenario.ruleIds.forEach { ruleId ->
                if (ruleId !in ruleIds) {
                    issues +=
                        VerificationIssue(
                            severity = Severity.ERROR,
                            code = "ORPHAN_RULE_ID",
                            ruleId = ruleId,
                            message = "Scenario ${scenario.id} references unknown rowId: $ruleId",
                        )
                }
            }
        }
        detectScenarioConflicts(document, issues)
        val referenced = document.scenarios.flatMap { it.ruleIds }.toSet()
        val expectedPaths = expected.map { it.pathTemplate }.toSet()
        val covered =
            document.rules
                .filter { it.enabled || it.id in referenced }
                .filter { it.matcher.path !is PathMatcher.Prefix }
                .flatMap { rule ->
                    PathTemplates.resolve(rule.matcher.path, expectedPaths).map { Endpoint(rule.matcher.method, it) }
                }.toSet()
        (expected - ignored).forEach { endpoint ->
            if (endpoint !in covered) {
                issues +=
                    VerificationIssue(
                        severity = Severity.ERROR,
                        code = "MISSING_ENDPOINT_COVERAGE",
                        ruleId = null,
                        message = "No rule covers ${endpoint.method.name} ${endpoint.pathTemplate}",
                    )
            }
        }
        return VerificationReport(issues)
    }

    // Matching treats an unset exampleId as this key.
    private fun exampleKey(exampleId: String?): String = exampleId?.trim()?.takeIf { it.isNotEmpty() } ?: "__default"

    private fun detectScenarioConflicts(
        document: ScenarioDocument,
        issues: MutableList<VerificationIssue>,
    ) {
        val byId = document.rules.associateBy { it.id }
        document.scenarios.forEach { scenario ->
            val rules = scenario.ruleIds.mapNotNull { byId[it] }
            val seen = mutableSetOf<Triple<RequestMatcher, Int, String>>()
            rules.forEach { rule ->
                if (!seen.add(Triple(rule.matcher, rule.priority, exampleKey(rule.exampleId)))) {
                    issues +=
                        VerificationIssue(
                            severity = Severity.ERROR,
                            code = "SCENARIO_RULE_CONFLICT",
                            ruleId = rule.id,
                            message = "Scenario ${scenario.id} has rules with the same matcher, priority and exampleId: " +
                                "${rule.matcher.method.name} ${rule.matcher.path.describe()}",
                        )
                }
            }
        }
    }
}
