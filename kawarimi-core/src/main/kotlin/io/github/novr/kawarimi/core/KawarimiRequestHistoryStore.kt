package io.github.novr.kawarimi.core

private const val REDACTED = "[redacted]"
private val REDACTED_HEADERS = setOf("authorization", "proxy-authorization", "cookie", "set-cookie")

/**
 * Thread-safe, in-memory history of requests. The oldest entry is dropped when [maxEntries] is exceeded.
 *
 * @param maxEntries values below 1 are treated as 1
 */
public class KawarimiRequestHistoryStore(
    maxEntries: Int = 500,
) {
    private val maxEntries = maxEntries.coerceAtLeast(1)
    private val entries = ArrayDeque<RecordedRequest>()

    /** Header names are stored in lowercase, and credentials and cookies as `[redacted]`. */
    public fun record(request: RecordedRequest) {
        val headers =
            request.headers.entries.associate { (name, value) ->
                val key = name.lowercase()
                key to if (key in REDACTED_HEADERS) REDACTED else value
            }
        val entry = request.copy(queryItems = request.queryItems.toList(), headers = headers)
        synchronized(entries) {
            entries.addLast(entry)
            if (entries.size > maxEntries) entries.removeFirst()
        }
    }

    /**
     * Returns a copy of the entries that satisfy all given filters, in the order they were recorded.
     *
     * @param path exact encoded path, not a template
     * @param method case-insensitive
     */
    public fun requests(
        ruleId: String? = null,
        path: String? = null,
        method: String? = null,
    ): List<RecordedRequest> =
        synchronized(entries) {
            entries.filter {
                (ruleId == null || it.matchedRuleId == ruleId) &&
                    (path == null || it.path == path) &&
                    (method == null || it.method.equals(method, ignoreCase = true))
            }
        }

    public fun clear() {
        synchronized(entries) { entries.clear() }
    }
}
