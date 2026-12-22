package io.github.novr.kawarimi.gradle.internal

import io.github.novr.kawarimi.core.OperationDefinition

internal class SpecModel(
    val operations: List<OperationDefinition>,
    /** Ordered so that concrete paths come before templates that also match them. */
    val stubs: List<OperationStub>,
    val warnings: List<String>,
)

internal class OperationStub(
    val definition: OperationDefinition,
    val functionName: String,
    val response: StubContent,
)

internal data class StubContent(
    val statusCode: Int,
    val body: String = "",
    val contentType: String? = null,
)
