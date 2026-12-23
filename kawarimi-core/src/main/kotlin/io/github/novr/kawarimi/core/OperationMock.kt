package io.github.novr.kawarimi.core

public class ResponseOption(
    public val responseKey: String,
    public val statusCode: Int,
    public val example: String?,
)

public class OperationMock(
    public val definition: OperationDefinition,
    public val options: List<ResponseOption>,
    private val factory: (ResponseOption, String?) -> OverrideRule,
) {
    public fun createRule(
        option: ResponseOption,
        host: String? = null,
    ): OverrideRule = factory(option, host)
}