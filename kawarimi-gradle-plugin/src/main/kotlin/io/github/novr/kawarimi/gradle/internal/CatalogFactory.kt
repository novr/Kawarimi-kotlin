package io.github.novr.kawarimi.gradle.internal

import io.github.novr.kawarimi.core.OperationDefinition
import io.github.novr.kawarimi.core.OverrideRule
import io.github.novr.kawarimi.core.PathMatcher
import io.github.novr.kawarimi.core.RequestMatcher
import io.github.novr.kawarimi.core.ResponseOption
import io.github.novr.kawarimi.core.RuleValidator
import io.github.novr.kawarimi.core.Severity
import io.github.novr.kawarimi.core.StubResponse

internal data class CatalogEntry(
    val definition: OperationDefinition,
    val functionName: String,
    val options: List<ResponseOption>,
)

internal object CatalogFactory {
    fun entries(stub: OperationStub, warnings: MutableList<String>): CatalogEntry? {
        val declared = stub.definition.responseKeys
        val raw =
            stub.variants
                .filter { variant ->
                    variant.exampleName != null || stub.variants.none { other ->
                        other.responseKey == variant.responseKey && other.exampleName != null
                    }
                }
                .distinctBy { it.responseKey to it.exampleName }
                .mapNotNull { variant ->
                    val status = representativeStatus(variant.responseKey, declared) ?: run {
                        warnings += "${stub.definition.operationId}: catalog skips response ${variant.responseKey}"
                        return@mapNotNull null
                    }
                    if (resolveKey(status, declared) != variant.responseKey) {
                        warnings += "${stub.definition.operationId}: catalog skips response ${variant.responseKey}"
                        return@mapNotNull null
                    }
                    ResponseOption(variant.responseKey, status, variant.exampleName)
                }
                .filter { option -> validates(stub, option) }
        if (raw.isEmpty()) return null
        return CatalogEntry(stub.definition, stub.functionName, raw)
    }

    private fun validates(stub: OperationStub, option: ResponseOption): Boolean {
        val path =
            if (SpecModelFactory.isTemplate(stub.definition.path)) {
                PathMatcher.Template(stub.definition.path)
            } else {
                PathMatcher.Exact(stub.definition.path)
            }
        val variant =
            stub.variants.firstOrNull { it.responseKey == option.responseKey && it.exampleName == option.example }
                ?: return false
        val content = variant.content
        val response = StubResponse(option.statusCode, content.body.toByteArray(), content.contentType)
        val rule =
            OverrideRule(
                id = "${stub.definition.operationId}-catalog",
                matcher = RequestMatcher(stub.definition.method, path),
                response = response,
            )
        return RuleValidator.validate(listOf(rule)).none { it.severity == Severity.ERROR }
    }

    internal fun representativeStatus(responseKey: String, declared: Set<String>): Int? {
        responseKey.toIntOrNull()?.let { return it }
        if (responseKey == "DEFAULT") {
            val candidates = listOf(200) + (500..599) + (400..499) + (300..399) + (100..199)
            return candidates.firstOrNull { code -> resolveKey(code, declared) == "DEFAULT" }
        }
        if (responseKey.length == 3 && responseKey.endsWith("XX")) {
            val base = responseKey[0].digitToInt() * 100
            return (base until base + 100).firstOrNull { code -> resolveKey(code, declared) == responseKey }
        }
        return null
    }

    internal fun resolveKey(status: Int, declared: Set<String>): String {
        val exact = status.toString()
        if (exact in declared) return exact
        val range = "${status / 100}XX"
        if (range in declared) return range
        if ("DEFAULT" in declared) return "DEFAULT"
        return exact
    }
}