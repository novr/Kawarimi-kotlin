package io.github.novr.kawarimi.okhttp

import io.github.novr.kawarimi.core.HttpMethod
import io.github.novr.kawarimi.core.MockFailureMode

/**
 * Reported just before the stub is returned or, when [failureMode] is set, just before the failure starts.
 * [statusCode] is the configured value even when a failure means the client never receives it.
 */
public data class MatchEvent(
    public val ruleId: String,
    public val snapshotVersion: Long,
    public val method: HttpMethod,
    public val encodedPath: String,
    public val statusCode: Int,
    public val failureMode: MockFailureMode? = null,
)