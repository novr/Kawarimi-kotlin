package io.github.novr.kawarimi.gradle.internal

import io.github.novr.kawarimi.core.HttpMethod
import io.github.novr.kawarimi.openapi.DocumentOperation
import io.github.novr.kawarimi.openapi.OpenApiDocument
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/** Chooses the default response of an operation: examples first, then a value synthesized from the schema. */
internal class StubContentFactory(
    private val document: OpenApiDocument,
    private val warn: (String) -> Unit,
) {
    private val synthesizer = SchemaSynthesizer(document, warn)

    fun create(operation: DocumentOperation): Pair<StubContent, List<ResponseVariant>> {
        val (defaultStatus, defaultKey, defaultNode) = selectResponse(operation.responses)
        val defaultVariants = buildVariants(operation, defaultStatus, defaultKey, defaultNode)
        val defaultContent = defaultVariants.firstOrNull { it.exampleName == null }?.content ?: StubContent(defaultStatus)
        val allVariants = mutableListOf<ResponseVariant>()
        val seenKeys = mutableSetOf<Pair<String, String?>>()
        fun addVariant(variant: ResponseVariant) {
            if (seenKeys.add(variant.responseKey to variant.exampleName)) {
                allVariants += variant
            }
        }
        defaultVariants.forEach(::addVariant)
        operation.responses.entries
            .filter { (key, _) -> isSupportedResponseKey(key) && (key to null) !in seenKeys }
            .sortedBy { it.key }
            .forEach { (key, node) ->
                val status = representativeStatus(key)
                buildVariants(operation, status, key, node).forEach(::addVariant)
            }
        return defaultContent to allVariants
    }

    private fun isSupportedResponseKey(key: String): Boolean =
        key == "DEFAULT" ||
            (key.length == 3 && key[0] in '2'..'5' && key.endsWith("XX")) ||
            key.toIntOrNull()?.let { it in 200..599 } == true

    private fun representativeStatus(key: String): Int =
        when {
            key == "DEFAULT" -> 200
            key.endsWith("XX") -> key[0].digitToInt() * 100
            else -> key.toInt()
        }

    private fun selectResponse(responses: Map<String, Any?>): Triple<Int, String, Any?> {
        val codes = responses.keys.mapNotNull { it.toIntOrNull() }.filter { it in 200..599 }.sorted()
        val success = codes.firstOrNull { it < 300 }
        return when {
            success != null -> Triple(success, success.toString(), responses[success.toString()])
            "2XX" in responses -> Triple(200, "2XX", responses["2XX"])
            "DEFAULT" in responses -> Triple(200, "DEFAULT", responses["DEFAULT"])
            codes.isNotEmpty() -> Triple(codes.first(), codes.first().toString(), responses[codes.first().toString()])
            else -> {
                warn("no response to use as the default among ${responses.keys}, using an empty 200")
                Triple(200, "200", null)
            }
        }
    }

    private fun buildVariants(
        operation: DocumentOperation,
        status: Int,
        responseKey: String,
        node: Any?,
    ): List<ResponseVariant> {
        val empty = StubContent(status)
        if (status in setOf(204, 205, 304) || operation.method == HttpMethod.HEAD || node == null) {
            return listOf(ResponseVariant(responseKey, null, empty))
        }
        val response = document.resolve(node)
        if (response == null) {
            warn("response $responseKey cannot be resolved, using an empty body")
            return listOf(ResponseVariant(responseKey, null, empty))
        }
        val content = response["content"].asMap().orEmpty()
        val (declaredType, media) =
            content.entries.firstOrNull { isJson(concrete(it.key)) }
                ?: content.entries.firstOrNull { it.key.startsWith("text/") }
                ?: content.entries.firstOrNull()
                ?: return listOf(ResponseVariant(responseKey, null, empty))
        val contentType = concrete(declaredType)
        val mediaMap = media.asMap().orEmpty()
        val json = isJson(contentType)
        val namedExamples = extractNamedExamples(mediaMap, json, contentType, status, responseKey)
        if (namedExamples.isNotEmpty()) {
            val defaultForStatus = ResponseVariant(responseKey, null, namedExamples.first().content)
            return listOf(defaultForStatus) + namedExamples
        }
        val body = bodyWithoutNamedExamples(mediaMap, json)
        if (body == null) {
            warn("no usable $contentType example, using an empty body")
            return listOf(ResponseVariant(responseKey, null, empty))
        }
        return listOf(ResponseVariant(responseKey, null, StubContent(status, body, contentType)))
    }

    private fun extractNamedExamples(
        media: Map<String, Any?>,
        json: Boolean,
        contentType: String,
        status: Int,
        responseKey: String,
    ): List<ResponseVariant> {
        val examples = media["examples"].asMap().orEmpty()
        if (examples.isEmpty()) return emptyList()
        val variants =
            examples.entries.mapNotNull { (name, node) ->
                val resolved = document.resolve(node)?.takeIf { "value" in it } ?: return@mapNotNull null
                val formatted = formatValue(resolved["value"], fromSchema = false, json = json, schema = media["schema"]) ?: return@mapNotNull null
                ResponseVariant(responseKey, name, StubContent(status, formatted, contentType))
            }
        val ignored = examples.keys - variants.map { it.exampleName }.toSet()
        if (ignored.isNotEmpty()) warn("response $responseKey: examples $ignored have no usable inline value, ignoring them")
        return variants
    }

    private fun bodyWithoutNamedExamples(media: Map<String, Any?>, json: Boolean): String? {
        val fromSchema = "example" !in media
        val value =
            when {
                !fromSchema -> media["example"]
                "schema" in media -> synthesizer.synthesize(media["schema"])
                else -> return null
            }
        return formatValue(value, fromSchema, json, media["schema"])
    }

    private fun formatValue(value: Any?, fromSchema: Boolean, json: Boolean, schema: Any?): String? =
        when {
            json && !fromSchema && value is String && isSerializedJson(value, schema) -> value
            json -> value.toJson().toString()
            value is String || value is Number || value is Boolean -> value.toString()
            else -> null
        }

    /** Specs often write the example of an object or array as a string holding JSON. */
    private fun isSerializedJson(text: String, schema: Any?): Boolean {
        if (document.resolve(schema)?.get("type") == "string") return false
        return try {
            val element = Json.parseToJsonElement(text)
            element !is JsonPrimitive && element.isStrict()
        } catch (_: SerializationException) {
            false
        }
    }

    // The parser accepts unquoted text such as [draft].
    private fun JsonElement.isStrict(): Boolean =
        when (this) {
            is JsonObject -> values.all { it.isStrict() }
            is JsonArray -> all { it.isStrict() }
            is JsonNull -> true
            is JsonPrimitive -> isString || booleanOrNull != null || content.toBigDecimalOrNull() != null
        }

    private fun concrete(mediaType: String): String =
        when (mediaType.trim()) {
            "*/*", "application/*" -> "application/json"
            "text/*" -> "text/plain"
            else -> mediaType.trim()
        }

    private fun isJson(mediaType: String): Boolean {
        val type = mediaType.substringBefore(';').trim().lowercase()
        return type.endsWith("/json") || type.endsWith("+json")
    }

    private fun Any?.toJson(): JsonElement =
        when (this) {
            null -> JsonNull
            is Map<*, *> -> JsonObject(entries.associate { (key, value) -> key.toString() to value.toJson() })
            is List<*> -> JsonArray(map { it.toJson() })
            is Boolean -> JsonPrimitive(this)
            // JSON has no NaN or infinity.
            is Double -> if (isFinite()) JsonPrimitive(this) else JsonNull
            is Number -> JsonPrimitive(this)
            else -> JsonPrimitive(toString())
        }
}

@Suppress("UNCHECKED_CAST")
internal fun Any?.asMap(): Map<String, Any?>? = this as? Map<String, Any?>
