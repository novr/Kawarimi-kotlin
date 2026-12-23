package io.github.novr.kawarimi.testkit

import io.github.novr.kawarimi.core.Severity

public data class VerificationIssue(
    public val severity: Severity,
    public val code: String,
    public val ruleId: String?,
    public val message: String,
)