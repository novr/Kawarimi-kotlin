package io.github.novr.kawarimi.gradle.internal

import io.github.novr.kawarimi.openapi.OpenApiDocument

internal class SchemaSynthesizer(
    private val document: OpenApiDocument,
    private val warn: (String) -> Unit,
) {
    /** Marks a recursive reference, which is left out of the surrounding object or array. */
    private object Recursive

    private var remaining = 0

    fun synthesize(schema: Any?): Any? {
        remaining = MAX_NODES
        val value = visit(schema, emptySet()).takeIf { it != Recursive }
        if (remaining <= 0) warn("schema expands to more than $MAX_NODES values, leaving out further references")
        return value
    }

    private fun visit(node: Any?, visited: Set<String>): Any? {
        val schema = node.asMap() ?: return emptyMap<String, Any?>()
        remaining--
        val ref = schema["\$ref"] as? String
        if (ref != null) {
            if (ref in visited || remaining <= 0) return Recursive
            val target = document.lookup(ref)
            if (target == null) warn("cannot resolve $ref, using {}")
            return visit(target, visited + ref)
        }
        listOf("example", "const", "default").firstOrNull { it in schema }?.let { return schema[it] }
        listOf("examples", "enum").forEach { key ->
            (schema[key] as? List<*>)?.takeIf { it.isNotEmpty() }?.let { return it.first() }
        }
        val type = type(schema)
        val parts =
            (schema["allOf"] as? List<*>).orEmpty().map { visit(it, visited) } +
                listOfNotNull(alternative(schema, visited))
        val values = parts.filter { it != Recursive }
        val objects = values.mapNotNull { it.asMap() }
        return when {
            values.isNotEmpty() && objects.isEmpty() -> values.first()
            parts.isNotEmpty() || type == "object" ->
                objects.fold(emptyMap<String, Any?>()) { merged, part -> merged + part } + properties(schema, visited)
            type == "array" -> listOf(visit(schema["items"], visited)).filter { it != Recursive }
            else -> scalar(type, schema)
        }
    }

    private fun alternative(schema: Map<String, Any?>, visited: Set<String>): Any? {
        val candidates = (schema["oneOf"] ?: schema["anyOf"]) as? List<*> ?: return null
        return candidates
            .asSequence()
            .filter { it.asMap()?.get("type") != "null" }
            .map { visit(it, visited) }
            .firstOrNull { it != Recursive }
    }

    private fun properties(schema: Map<String, Any?>, visited: Set<String>): Map<String, Any?> =
        schema["properties"].asMap().orEmpty()
            .filterValues { document.resolve(it)?.get("writeOnly") != true }
            .mapValues { (_, property) -> visit(property, visited) }
            .filterValues { it != Recursive }

    private fun type(schema: Map<String, Any?>): String? {
        val declared = schema["type"]
        return when {
            declared is String -> declared
            declared is List<*> -> declared.firstOrNull { it != "null" }?.toString()
            "items" in schema -> "array"
            else -> "object"
        }
    }

    private fun scalar(type: String?, schema: Map<String, Any?>): Any? =
        when (type) {
            "integer", "number" -> (schema["minimum"] as? Number)?.takeIf { it.toDouble() > 0 } ?: 0
            "boolean" -> false
            "string" ->
                when (schema["format"]) {
                    "date" -> "2026-01-01"
                    "date-time" -> "2026-01-01T00:00:00Z"
                    "uuid" -> "00000000-0000-0000-0000-000000000000"
                    "uri" -> "https://example.com"
                    "email" -> "user@example.com"
                    else -> ""
                }
            else -> null
        }

    private companion object {
        // Expansion is exponential for schemas that reference each other densely.
        const val MAX_NODES = 5_000
    }
}
