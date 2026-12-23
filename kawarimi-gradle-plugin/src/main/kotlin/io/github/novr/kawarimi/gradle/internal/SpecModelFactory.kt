package io.github.novr.kawarimi.gradle.internal

import io.github.novr.kawarimi.core.OperationDefinition
import io.github.novr.kawarimi.core.OverrideRule
import io.github.novr.kawarimi.core.PathMatcher
import io.github.novr.kawarimi.core.RequestMatcher
import io.github.novr.kawarimi.core.RuleValidator
import io.github.novr.kawarimi.core.Severity
import io.github.novr.kawarimi.core.StubResponse
import io.github.novr.kawarimi.openapi.BasePaths
import io.github.novr.kawarimi.openapi.DocumentOperation
import io.github.novr.kawarimi.openapi.OpenApiDocument
import java.nio.file.Path

internal object SpecModelFactory {
    // Members of the generated object that an operation must not overload.
    private val reservedNames = setOf("defaultRules", "toString", "hashCode", "equals")

    fun create(path: Path, explicitBasePath: String?): SpecModel {
        val document = OpenApiDocument.read(path)
        val basePath = BasePaths.select(document.basePaths, explicitBasePath)
        val warnings = mutableListOf<String>()
        document.unsupportedPaths.forEach {
            warnings += "$it: skipped operations that use a path item \$ref, their own servers or TRACE"
        }
        val ids = mutableSetOf<String>()
        val names = reservedNames.toMutableSet()
        val operations = mutableListOf<OperationDefinition>()
        val stubs = mutableListOf<OperationStub>()
        document.operations.forEach { operation ->
            val id = unique(operationId(operation), ids)
            val definition =
                OperationDefinition(id, operation.method, BasePaths.join(basePath, operation.path), operation.responses.keys)
            operations += definition
            val (content, variants) = StubContentFactory(document) { warnings += "$id: $it" }.create(operation)
            val errors = validate(definition, content)
            if (errors.isEmpty()) {
                stubs += OperationStub(definition, unique(identifier(id), names), content, variants)
            } else {
                warnings += "$id: no rule generated: ${errors.joinToString("; ")}"
            }
        }
        val ordered =
            stubs.sortedBy { stub -> stub.definition.path.split('/').joinToString("") { if ('{' in it) "1" else "0" } }
        val catalog =
            ordered.mapNotNull { stub ->
                CatalogFactory.entries(stub, warnings)
            }
        return SpecModel(operations, ordered, catalog, warnings)
    }

    // One rejected rule would make the rule store reject all of defaultRules().
    private fun validate(definition: OperationDefinition, content: StubContent): List<String> {
        val path = if (isTemplate(definition.path)) PathMatcher.Template(definition.path) else PathMatcher.Exact(definition.path)
        val response = StubResponse(content.statusCode, content.body.toByteArray(), content.contentType)
        val rule = OverrideRule(definition.operationId, RequestMatcher(definition.method, path), response)
        return RuleValidator.validate(listOf(rule)).filter { it.severity == Severity.ERROR }.map { it.message }
    }

    fun isTemplate(path: String): Boolean = '{' in path || '}' in path

    private fun operationId(operation: DocumentOperation): String =
        operation.definition["operationId"]?.toString()?.takeIf { it.isNotBlank() }
            ?: identifier("${operation.method.name.lowercase()} ${operation.path}")

    private fun identifier(raw: String): String {
        val words = raw.split(Regex("""[^\p{L}\p{Nd}]+""")).filter { it.isNotEmpty() }
        val name = words.joinToString("") { word -> word.replaceFirstChar { it.uppercase() } }.replaceFirstChar { it.lowercase() }
        return if (name.isEmpty() || name.first().isDigit()) "operation$name" else name
    }

    private fun unique(base: String, used: MutableSet<String>): String =
        (sequenceOf(base) + generateSequence(2) { it + 1 }.map { "$base$it" }).first { used.add(it) }
}
