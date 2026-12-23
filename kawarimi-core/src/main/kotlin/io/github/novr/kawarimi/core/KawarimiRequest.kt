package io.github.novr.kawarimi.core

public class KawarimiRequest(
    public val method: HttpMethod,
    public val encodedPath: String,
    query: Map<String, List<String?>> = emptyMap(),
    headers: Map<String, List<String>> = emptyMap(),
    host: String? = null,
) {
    public val host: String? = host?.lowercase()
    public val query: Map<String, List<String?>> =
        query.mapValues { (_, values) -> values.toList() }.toMap()
    public val headers: Map<String, List<String>> =
        headers
            .mapKeys { (key, _) -> key.lowercase() }
            .mapValues { (_, values) -> values.toList() }
            .toMap()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is KawarimiRequest) return false
        return method == other.method &&
            encodedPath == other.encodedPath &&
            host == other.host &&
            query == other.query &&
            headers == other.headers
    }

    override fun hashCode(): Int {
        var result = method.hashCode()
        result = 31 * result + encodedPath.hashCode()
        result = 31 * result + (host?.hashCode() ?: 0)
        result = 31 * result + query.hashCode()
        result = 31 * result + headers.hashCode()
        return result
    }
}