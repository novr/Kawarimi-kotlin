package io.github.novr.kawarimi.testkit

import io.github.novr.kawarimi.core.Severity

public class VerificationReport(
    public val issues: List<VerificationIssue>,
) {
    public val isValid: Boolean = issues.none { it.severity == Severity.ERROR }

    public fun assertValid() {
        if (isValid) return
        val lines =
            issues
                .filter { it.severity == Severity.ERROR }
                .joinToString("\n") { it.describe() }
        throw AssertionError("Kawarimi verification failed:\n$lines")
    }
}

internal fun VerificationIssue.describe(): String = code + ruleId?.let { " [$it]" }.orEmpty() + ": " + message
