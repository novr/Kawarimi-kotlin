package io.github.novr.kawarimi.core

/**
 * @property exampleId selects this rule among the matching ones when a request sends `X-Kawarimi-Example-Id`;
 * null or blank is equivalent to `__default`
 */
public data class OverrideRule(
    public val id: String,
    public val matcher: RequestMatcher,
    public val response: StubResponse,
    public val enabled: Boolean = true,
    public val priority: Int = 0,
    public val exampleId: String? = null,
)
