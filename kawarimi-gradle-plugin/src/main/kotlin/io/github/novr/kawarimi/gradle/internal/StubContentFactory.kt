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

    fun create(operation: DocumentOperation): StubContent {
        val (status, node) = selectResponse(operation.responses)
        val empty = StubContent(status)
        if (status in setOf(204, 205, 304) || operation.method == HttpMethod.HEAD || node == null) return empty
        val response = document.resolve(node)
        if (response == null) {
            warn("response $status cannot be resolved, using an empty body")
            return empty
        }
        val content = response["content"].asMap().orEmpty()
        val (declaredType, media) =
            content.entries.firstOrNull { isJson(concrete(it.key)) }
                ?: content.entries.firstOrNull { it.key.startsWith("text/") }
                ?: content.entries.firstOrNull()
                ?: return empty
        val contentType = concrete(declaredType)
        val body = body(media.asMap().orEmpty(), isJson(contentType))
        if (body == null) {
            warn("no usable $contentType example, using an empty body")
            return empty
        }
        return StubContent(status, body, contentType)
    }

    private fun selectResponse(responses: Map<String, Any?>): Pair<Int, Any?> {
        val codes = responses.keys.mapNotNull { it.toIntOrNull() }.filter { it in 200..599 }.sorted()
        val success = codes.firstOrNull { it < 300 }
        return when {
            success != null -> success to responses[success.toString()]
            "2XX" in responses -> 200 to responses["2XX"]
            "DEFAULT" in responses -> 200 to responses["DEFAULT"]
            codes.isNotEmpty() -> codes.first() to responses[codes.first().toString()]
            else -> {
                warn("no response to use as the default among ${responses.keys}, using an empty 200")
                200 to null
            }
        }
    }

    private fun body(media: Map<String, Any?>, json: Boolean): String? {
        val example =
            media["examples"].asMap().orEmpty().values.firstNotNullOfOrNull { node ->
                document.resolve(node)?.takeIf { "value" in it }
            }
        if (example == null && !media["examples"].asMap().isNullOrEmpty()) warn("examples have no inline value, ignoring them")
        val fromSchema = example == null && "example" !in media
        val value =
            when {
                example != null -> example["value"]
                !fromSchema -> media["example"]
                "schema" in media -> synthesizer.synthesize(media["schema"])
                else -> return null
            }
        return when {
            json && !fromSchema && value is String && isSerializedJson(value, media["schema"]) -> value
            json -> value.toJson().toString()
            value is String || value is Number || value is Boolean -> value.toString()
            else -> null
        }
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
