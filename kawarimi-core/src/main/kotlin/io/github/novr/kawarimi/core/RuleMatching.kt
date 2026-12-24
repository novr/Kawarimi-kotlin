package io.github.novr.kawarimi.core

private const val EXAMPLE_ID_HEADER = "x-kawarimi-example-id"
private const val DEFAULT_EXAMPLE_ID = "__default"

internal object RuleMatching {
    fun match(request: KawarimiRequest, snapshot: RuleSnapshot): MatchResult? {
        val candidates = snapshot.rules.filter { it.enabled && matchesRule(request, it) }
        // The sort is stable, so ties keep registration order.
        val rule =
            narrowByExampleId(request, candidates)
                .sortedWith(
                    compareByDescending<OverrideRule> { it.priority }
                        .thenByDescending { it.matcher.host != null }
                        .thenByDescending { pathSpecificity(it.matcher.path) },
                ).firstOrNull() ?: return null
        return MatchResult(rule = rule, snapshotVersion = snapshot.version)
    }

    private fun narrowByExampleId(request: KawarimiRequest, candidates: List<OverrideRule>): List<OverrideRule> {
        val requested = request.headers[EXAMPLE_ID_HEADER]?.singleOrNull()
        if (requested.isNullOrBlank()) return candidates
        val wanted = normalizeExampleId(requested)
        return candidates.filter { normalizeExampleId(it.exampleId) == wanted }.ifEmpty { candidates }
    }

    private fun normalizeExampleId(raw: String?): String = raw?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_EXAMPLE_ID

    private fun pathSpecificity(path: PathMatcher): Int =
        when (path) {
            is PathMatcher.Exact -> 3_000_000
            is PathMatcher.Template -> {
                val segments = path.pattern.split('/')
                val literalCount = segments.count { '{' !in it }
                2_000_000 + literalCount * 1_000 - segments.size
            }
            is PathMatcher.Prefix -> 1_000_000 + path.encodedPrefix.length
        }

    /** Ignores [OverrideRule.enabled]. */
    fun matchesRule(request: KawarimiRequest, rule: OverrideRule): Boolean {
        val matcher = rule.matcher
        if (matcher.host != null && matcher.host != request.host) {
            return false
        }
        if (request.method != matcher.method) {
            return false
        }
        if (!matcher.path.matches(request.encodedPath)) {
            return false
        }
        matcher.query.forEach { (name, expected) ->
            val actual = request.query[name]
            if (actual == null) return false
            if (expected == null) return@forEach
            if (expected !in actual) return false
        }
        matcher.headers.forEach { (name, expected) ->
            val actual = request.headers[name]
            if (actual == null) return false
            if (expected == null) return@forEach
            if (expected !in actual) return false
        }
        return true
    }
}