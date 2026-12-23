package io.github.novr.kawarimi.core

public enum class HttpMethod {
    GET,
    POST,
    PUT,
    PATCH,
    DELETE,
    HEAD,
    OPTIONS,
    ;

    public companion object {
        public fun parseOrNull(raw: String): HttpMethod? {
            val normalized = raw.trim().uppercase()
            return entries.firstOrNull { it.name == normalized }
        }
    }
}