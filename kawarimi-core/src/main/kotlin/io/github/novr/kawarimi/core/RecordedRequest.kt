package io.github.novr.kawarimi.core

import java.util.UUID

/**
 * A request in a [KawarimiRequestHistoryStore].
 *
 * @property timestampMillis when the request was received, in milliseconds since the Unix epoch
 * @property path encoded path, without the query
 * @property body UTF-8 text, possibly truncated; null if absent, empty, unread or not UTF-8
 * @property matchedRuleId the rule or scenario step rule that answered; null for handlers and unmatched requests
 * @property responseStatusCode null if a failure prevented or replaced the response
 */
public data class RecordedRequest(
    public val id: UUID,
    public val timestampMillis: Long,
    public val method: String,
    public val host: String,
    public val path: String,
    public val queryItems: List<RecordedQueryItem>,
    public val headers: Map<String, String>,
    public val body: String?,
    public val matchedRuleId: String?,
    public val action: RecordedProxyAction,
    public val responseStatusCode: Int?,
)

/** @property value null if the item has no `=` */
public data class RecordedQueryItem(
    public val name: String,
    public val value: String?,
)

public enum class RecordedProxyAction {
    /** Answered by a scenario, rule or handler, including simulated failures. */
    MOCK,

    /** Passed on, normally to the network. */
    PASSTHROUGH,

    /** Rejected because nothing answers it. */
    UNMATCHED,
}
