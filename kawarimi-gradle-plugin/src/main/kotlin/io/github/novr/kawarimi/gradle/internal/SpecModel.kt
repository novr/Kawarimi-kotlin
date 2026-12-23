package io.github.novr.kawarimi.gradle.internal

import io.github.novr.kawarimi.core.OperationDefinition

internal class SpecModel(
    val operations: List<OperationDefinition>,
    /** Ordered so that concrete paths come before templates that also match them. */
    val stubs: List<OperationStub>,
    val catalog: List<CatalogEntry>,
    val warnings: List<String>,
)

internal class OperationStub(
    val definition: OperationDefinition,
    val functionName: String,
    val response: StubContent,
    val variants: List<ResponseVariant> = emptyList(),
)

internal data class ResponseVariant(
    val responseKey: String,
    val exampleName: String?,
    val content: StubContent,
)

internal data class StubContent(
    val statusCode: Int,
    val body: String = "",
    val contentType: String? = null,
)
