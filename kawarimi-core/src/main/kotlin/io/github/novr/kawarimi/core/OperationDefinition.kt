package io.github.novr.kawarimi.core

/**
 * An operation declared in an OpenAPI document.
 *
 * @property path path template including the server base path
 * @property responseKeys declared response keys in upper case, such as `200`, `4XX` or `DEFAULT`
 */
public data class OperationDefinition(
    public val operationId: String,
    public val method: HttpMethod,
    public val path: String,
    public val responseKeys: Set<String>,
)
