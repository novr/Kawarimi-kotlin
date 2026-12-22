package io.github.novr.kawarimi.openapi

import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import org.snakeyaml.engine.v2.exceptions.YamlEngineException

internal object DocumentReader {
    fun read(path: Path): Map<String, Any?> {
        val root =
            try {
                when (path.extension.lowercase()) {
                    "json" -> Json.parseToJsonElement(path.readText()).toPlain()
                    "yaml", "yml" -> normalize(Load(yamlSettings()).loadFromString(path.readText()))
                    else -> throw OpenApiDocumentException("Unsupported OpenAPI extension: ${path.name}")
                }
            } catch (e: YamlEngineException) {
                throw OpenApiDocumentException("Invalid YAML (${path.name}): ${e.message}", e)
            } catch (e: SerializationException) {
                throw OpenApiDocumentException("Invalid JSON (${path.name}): ${e.message}", e)
            } catch (e: NumberFormatException) {
                // The JSON parser accepts unquoted text, which then fails to convert to a number.
                throw OpenApiDocumentException("Invalid JSON literal (${path.name}): ${e.message}", e)
            }
        return root.asObject() ?: throw OpenApiDocumentException("OpenAPI root must be an object (${path.name})")
    }

    // The default limit of 3 MB rejects large but valid specifications.
    private fun yamlSettings() = LoadSettings.builder().setCodePointLimit(Int.MAX_VALUE).build()

    private fun normalize(value: Any?): Any? =
        when (value) {
            is Map<*, *> -> value.entries.associate { (key, item) -> key.toString() to normalize(item) }
            is List<*> -> value.map(::normalize)
            else -> value
        }

    private fun JsonElement.toPlain(): Any? =
        when (this) {
            is JsonNull -> null
            is JsonObject -> mapValues { (_, value) -> value.toPlain() }
            is JsonArray -> map { it.toPlain() }
            is JsonPrimitive ->
                if (isString) content else booleanOrNull ?: content.toLongOrNull() ?: content.toBigDecimal()
        }
}
