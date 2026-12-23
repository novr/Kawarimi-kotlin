package io.github.novr.kawarimi.core

public sealed interface PathMatcher {
    public fun matches(encodedPath: String): Boolean

    public data class Exact(public val encodedPath: String) : PathMatcher {
        override fun matches(encodedPath: String): Boolean =
            normalizeHexCase(this.encodedPath) == normalizeHexCase(encodedPath)
    }

    /**
     * Each `{name}` matches one non-empty segment. A malformed [pattern] matches nothing and is
     * reported by [RuleValidator].
     */
    public data class Template(public val pattern: String) : PathMatcher {
        private val segments: List<String>? =
            if (templateError(pattern) == null) normalizeHexCase(pattern).split('/') else null

        override fun matches(encodedPath: String): Boolean {
            val expected = segments ?: return false
            val actual = normalizeHexCase(encodedPath).split('/')
            return expected.size == actual.size &&
                expected.indices.all { i ->
                    if (expected[i].startsWith("{")) actual[i].isNotEmpty() else expected[i] == actual[i]
                }
        }
    }

    public data class Prefix(public val encodedPrefix: String) : PathMatcher {
        override fun matches(encodedPath: String): Boolean {
            val prefix = normalizeHexCase(encodedPrefix)
            val path = normalizeHexCase(encodedPath)
            if (!path.startsWith(prefix)) return false
            return path.length == prefix.length || prefix.endsWith("/") || path[prefix.length] == '/'
        }
    }
}

internal fun templateError(pattern: String): String? {
    val names = mutableSetOf<String>()
    pattern.split('/').filter { '{' in it || '}' in it }.forEach { segment ->
        val name = segment.removeSurrounding("{", "}")
        when {
            name == segment || '{' in name || '}' in name -> return "Parameter must span a whole segment: $segment"
            name.isEmpty() -> return "Empty template parameter: $pattern"
            !names.add(name) -> return "Duplicate template parameter: $name"
        }
    }
    return null
}

private val percentEncoded = Regex("%[0-9a-fA-F]{2}")

private fun normalizeHexCase(path: String): String =
    if ('%' in path) percentEncoded.replace(path) { it.value.uppercase() } else path
