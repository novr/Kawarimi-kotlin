package io.github.novr.kawarimi.testkit.internal

import io.github.novr.kawarimi.core.PathMatcher

/** Resolves rule matchers against OpenAPI path templates, which may contain partial parameters such as `{name}.json`. */
internal object PathTemplates {
    private val parameter = Regex("""\{[^{}]*}""")

    fun resolve(matcher: PathMatcher, templates: Set<String>): Set<String> =
        when (matcher) {
            is PathMatcher.Exact -> {
                val static = templates.filter { matcher.matches(it) }
                static.ifEmpty { templates.filter { matchesConcrete(it, matcher.encodedPath) } }
            }
            is PathMatcher.Template -> templates.filter { sameStructure(it, matcher.pattern) }
            is PathMatcher.Prefix -> templates.filter { startsWith(it, matcher.encodedPrefix) }
        }.toSet()

    private fun matchesConcrete(template: String, path: String): Boolean =
        segmentsMatch(template.split('/'), path.split('/'))

    private fun sameStructure(left: String, right: String): Boolean =
        sameText(parameter.replace(left, "{}"), parameter.replace(right, "{}"))

    private fun startsWith(template: String, prefix: String): Boolean {
        val expected = prefix.removeSuffix("/").split('/')
        val actual = template.split('/')
        val minimum = if (prefix.endsWith("/")) expected.size + 1 else expected.size
        return actual.size >= minimum && segmentsMatch(actual.take(expected.size), expected)
    }

    private fun segmentsMatch(templates: List<String>, values: List<String>): Boolean =
        templates.size == values.size &&
            templates.zip(values).all { (template, value) ->
                if (parameter.containsMatchIn(template)) {
                    template.split(parameter).joinToString(".+") { Regex.escape(it) }.toRegex().matches(value)
                } else {
                    sameText(template, value)
                }
            }

    // PathMatcher.Exact ignores the hex case of percent-encoding.
    private fun sameText(left: String, right: String): Boolean = PathMatcher.Exact(left).matches(right)
}

internal fun PathMatcher.describe(): String =
    when (this) {
        is PathMatcher.Exact -> encodedPath
        is PathMatcher.Template -> pattern
        is PathMatcher.Prefix -> encodedPrefix
    }
