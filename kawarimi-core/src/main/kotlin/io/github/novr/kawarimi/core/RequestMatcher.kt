package io.github.novr.kawarimi.core

public class RequestMatcher(
    public val method: HttpMethod,
    public val path: PathMatcher,
    query: Map<String, String?> = emptyMap(),
    headers: Map<String, String?> = emptyMap(),
) {
    public val query: Map<String, String?> = query.toMap()
    public val headers: Map<String, String?> = headers.mapKeys { (key, _) -> key.lowercase() }.toMap()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RequestMatcher) return false
        return method == other.method &&
            path == other.path &&
            query == other.query &&
            headers == other.headers
    }

    override fun hashCode(): Int {
        var result = method.hashCode()
        result = 31 * result + path.hashCode()
        result = 31 * result + query.hashCode()
        result = 31 * result + headers.hashCode()
        return result
    }
}