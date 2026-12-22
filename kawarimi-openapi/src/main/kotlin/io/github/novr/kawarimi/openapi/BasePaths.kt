package io.github.novr.kawarimi.openapi

public object BasePaths {
    private val authority = Regex("""^([A-Za-z][A-Za-z0-9+.-]*:)?//[^/]*""")
    private val encodable = Regex("""\{[^{}]*}|[^!-~]+""")
    private val variable = Regex("""\{([^}]+)}""")

    /** @throws IllegalArgumentException if [explicit] is null and [candidates] are ambiguous. */
    public fun select(candidates: List<String>, explicit: String?): String {
        if (explicit != null) return explicit
        val distinct = candidates.distinct()
        require(distinct.size <= 1) { "OpenAPI servers have several base paths, pass basePath explicitly: $distinct" }
        return distinct.firstOrNull().orEmpty()
    }

    /** Percent-encodes spaces and non-ASCII characters outside `{name}`, because rules match the encoded path. */
    public fun join(base: String, path: String): String {
        val trimmed = base.trim('/')
        return encode((if (trimmed.isEmpty()) "" else "/$trimmed") + "/" + path.removePrefix("/"))
    }

    private fun encode(path: String): String =
        encodable.replace(path) { match ->
            if (match.value.startsWith("{")) {
                match.value
            } else {
                match.value.toByteArray().joinToString("") { "%%%02X".format(it) }
            }
        }

    internal fun fromServers(servers: Any?): List<String> =
        (servers as? List<*>).orEmpty().mapNotNull { fromServer(it.asObject()) }.distinct().ifEmpty { listOf("") }

    private fun fromServer(server: Map<String, Any?>?): String? {
        val url = server?.get("url")?.toString() ?: return null
        val variables = server["variables"].asObject().orEmpty()
        val expanded = variable.replace(url) { variables[it.groupValues[1]].asObject()?.get("default")?.toString().orEmpty() }
        // java.net.URI would decode percent-encoding, but rules are matched on the encoded path.
        val path = expanded.substringBefore('?').substringBefore('#').replace(authority, "").trim('/')
        return if (path.isEmpty()) "" else "/$path"
    }
}
