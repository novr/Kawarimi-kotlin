package io.github.novr.kawarimi.core

public enum class Severity {
    ERROR,
    WARNING,
}

public data class ValidationIssue(
    public val severity: Severity,
    public val code: String,
    public val ruleId: String?,
    public val message: String,
)