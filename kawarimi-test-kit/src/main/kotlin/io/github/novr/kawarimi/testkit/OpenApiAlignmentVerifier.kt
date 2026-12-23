package io.github.novr.kawarimi.testkit

import io.github.novr.kawarimi.core.OverrideRule
import io.github.novr.kawarimi.core.PathMatcher
import io.github.novr.kawarimi.core.Severity
import io.github.novr.kawarimi.openapi.BasePaths
import io.github.novr.kawarimi.testkit.internal.PathTemplates
import io.github.novr.kawarimi.testkit.internal.describe

public object OpenApiAlignmentVerifier {
    /** @throws IllegalArgumentException if [spec] has several base paths and [basePath] is null. */
    public fun verify(
        rules: List<OverrideRule>,
        spec: OpenApiSpec,
        basePath: String? = null,
    ): VerificationReport {
        val base = spec.resolveBasePath(basePath)
        val operations =
            spec.operations.map { op ->
                op.copy(endpoint = op.endpoint.copy(pathTemplate = BasePaths.join(base, op.endpoint.pathTemplate)))
            }
        val unsupported = spec.unsupportedPaths.map { BasePaths.join(base, it) }.toSet()
        val warnings =
            unsupported.map { path ->
                VerificationIssue(
                    severity = Severity.WARNING,
                    code = "UNSUPPORTED_PATH",
                    ruleId = null,
                    message = "OpenAPI path uses \$ref, its own servers or TRACE and was not verified: $path",
                )
            }
        return VerificationReport(warnings + rules.mapNotNull { align(it, operations, unsupported) })
    }

    private fun align(
        rule: OverrideRule,
        operations: List<OpenApiOperation>,
        unsupported: Set<String>,
    ): VerificationIssue? {
        val method = rule.matcher.method
        val target = "${method.name} ${rule.matcher.path.describe()}"
        val paths = operations.map { it.endpoint.pathTemplate }.toSet()
        val hits = PathTemplates.resolve(rule.matcher.path, paths + unsupported)
        val onPath = operations.filter { it.endpoint.pathTemplate in hits }
        val matched = onPath.filter { it.endpoint.method == method }
        val status = rule.response.statusCode
        return when {
            matched.any { it.definesStatus(status) } -> null
            matched.isNotEmpty() ->
                VerificationIssue(Severity.WARNING, "STATUS_NOT_DEFINED", rule.id, "Status $status is not defined for $target")
            hits.any { it in unsupported } ->
                VerificationIssue(Severity.WARNING, "UNVERIFIABLE_RULE", rule.id, "$target only matches unverified OpenAPI paths")
            onPath.isNotEmpty() -> {
                val defined = onPath.map { it.endpoint.method.name }.distinct().sorted().joinToString()
                VerificationIssue(Severity.ERROR, "METHOD_NOT_DEFINED", rule.id, "$target is not defined. Defined methods: $defined")
            }
            else ->
                VerificationIssue(Severity.ERROR, "PATH_NOT_FOUND", rule.id, "No OpenAPI path for $target.${hint(rule.matcher.path, paths)}")
        }
    }

    private fun OpenApiOperation.definesStatus(status: Int): Boolean =
        responseKeys.any { it == "DEFAULT" || it == status.toString() || it == "${status / 100}XX" }

    /** Looks for paths that would match if leading segments were added to or dropped from the rule path. */
    private fun hint(matcher: PathMatcher, paths: Set<String>): String {
        val candidates =
            paths.filter { path ->
                tails(path).any { PathTemplates.resolve(matcher, setOf(it)).isNotEmpty() } ||
                    tails(matcher.describe()).any { PathTemplates.resolve(matcher.withPath(it), setOf(path)).isNotEmpty() }
            }.take(3)
        return if (candidates.isEmpty()) "" else " Candidates: ${candidates.joinToString()} (check basePath)"
    }

    private fun tails(path: String): List<String> {
        val segments = path.removePrefix("/").split('/')
        return (1 until segments.size).map { "/" + segments.drop(it).joinToString("/") }
    }

    private fun PathMatcher.withPath(path: String): PathMatcher =
        when (this) {
            is PathMatcher.Exact -> PathMatcher.Exact(path)
            is PathMatcher.Template -> PathMatcher.Template(path)
            is PathMatcher.Prefix -> PathMatcher.Prefix(path)
        }
}
