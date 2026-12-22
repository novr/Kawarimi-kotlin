package io.github.novr.kawarimi.core

internal object RuleMatching {
    fun match(request: KawarimiRequest, snapshot: RuleSnapshot): MatchResult? {
        val candidates =
            snapshot.rules
                .withIndex()
                .filter { (_, rule) -> rule.enabled }
                .sortedWith(
                    compareByDescending<IndexedValue<OverrideRule>> { it.value.priority }
                        .thenBy { it.index },
                )
        for ((_, rule) in candidates) {
            if (matchesRule(request, rule)) {
                return MatchResult(rule = rule, snapshotVersion = snapshot.version)
            }
        }
        return null
    }

    private fun matchesRule(request: KawarimiRequest, rule: OverrideRule): Boolean {
        val matcher = rule.matcher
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