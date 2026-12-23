package io.github.novr.kawarimi.core

public class RequestMatcher(
    public val method: HttpMethod,
    public val path: PathMatcher,
    query: Map<String, String?> = emptyMap(),
    headers: Map<String, String?> = emptyMap(),
    host: String? = null,
) {
    public val host: String? = host?.lowercase()
    public val query: Map<String, String?> = query.toMap()
    public val headers: Map<String, String?> = headers.mapKeys { (key, _) -> key.lowercase() }.toMap()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RequestMatcher) return false
        return method == other.method &&
            path == other.path &&
            host == other.host &&
            query == other.query &&
            headers == other.headers
    }

    override fun hashCode(): Int {
        var result = method.hashCode()
        result = 31 * result + path.hashCode()
        result = 31 * result + (host?.hashCode() ?: 0)
        result = 31 * result + query.hashCode()
        result = 31 * result + headers.hashCode()
        return result
    }
}