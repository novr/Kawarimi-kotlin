package io.github.novr.kawarimi.core

public data class OverrideRule(
    public val id: String,
    public val matcher: RequestMatcher,
    public val response: StubResponse,
    public val enabled: Boolean = true,
    public val priority: Int = 0,
)