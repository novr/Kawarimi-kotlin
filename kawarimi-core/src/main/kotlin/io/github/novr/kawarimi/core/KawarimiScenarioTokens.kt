package io.github.novr.kawarimi.core

/** Syntax shared by scenario ids and step ids, which travel in HTTP headers. */
public object KawarimiScenarioTokens {
    private val allowed = Regex("""[A-Za-z0-9._-]+""")

    /** Trims [raw]; returns null if it is blank or has characters other than ASCII letters, digits, `.`, `_` and `-`. */
    public fun normalize(raw: String?): String? = raw?.trim()?.takeIf { allowed.matches(it) }
}
