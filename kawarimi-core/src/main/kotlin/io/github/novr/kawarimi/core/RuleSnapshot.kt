package io.github.novr.kawarimi.core

public class RuleSnapshot internal constructor(
    public val version: Long,
    public val rules: List<OverrideRule>,
    public val scenarioName: String?,
)