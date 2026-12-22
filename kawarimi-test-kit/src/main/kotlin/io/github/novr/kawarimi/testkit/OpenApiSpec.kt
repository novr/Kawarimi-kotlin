package io.github.novr.kawarimi.testkit

import io.github.novr.kawarimi.core.HttpMethod
import io.github.novr.kawarimi.openapi.BasePaths

public data class Endpoint(
    public val method: HttpMethod,
    public val pathTemplate: String,
)

public data class OpenApiOperation(
    public val endpoint: Endpoint,
    public val responseKeys: Set<String>,
)

public data class OpenApiSpec(
    public val basePaths: List<String>,
    public val operations: List<OpenApiOperation>,
    public val unsupportedPaths: Set<String> = emptySet(),
) {
    /** @throws IllegalArgumentException if there are several [basePaths] and [basePath] is null. */
    public fun endpoints(basePath: String? = null): Set<Endpoint> {
        val prefix = resolveBasePath(basePath)
        return operations
            .map { op ->
                val path = BasePaths.join(prefix, op.endpoint.pathTemplate)
                Endpoint(method = op.endpoint.method, pathTemplate = path)
            }.toSet()
    }
}

internal fun OpenApiSpec.resolveBasePath(explicit: String?): String = BasePaths.select(basePaths, explicit)
