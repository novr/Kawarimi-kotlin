package io.github.novr.kawarimi.okhttp

import io.github.novr.kawarimi.core.HttpMethod

public data class MatchEvent(
    public val ruleId: String,
    public val snapshotVersion: Long,
    public val method: HttpMethod,
    public val encodedPath: String,
    public val statusCode: Int,
)