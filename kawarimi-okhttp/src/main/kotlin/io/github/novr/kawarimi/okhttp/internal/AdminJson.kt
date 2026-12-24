package io.github.novr.kawarimi.okhttp.internal

import io.github.novr.kawarimi.core.MockFailureMode
import io.github.novr.kawarimi.core.RecordedQueryItem
import io.github.novr.kawarimi.okhttp.KawarimiServerRecordedRequest
import io.github.novr.kawarimi.okhttp.KawarimiServerScenario
import io.github.novr.kawarimi.okhttp.KawarimiServerSpec
import io.github.novr.kawarimi.okhttp.MockOverride
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Path segment of the KawarimiServer admin API. */
internal const val ADMIN_PATH_SEGMENT = "__kawarimi"

private val ISO_8601 = Regex("""(\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2})(?:\.(\d+))?(Z|[+-]\d{2}:\d{2})""")

/** Wire format of the admin API. Unknown keys are ignored; decoding throws [IllegalArgumentException]. */
internal object AdminJson {
    fun encodeOverride(override: MockOverride): String =
        buildJsonObject {
            override.name?.let { put("name", it) }
            override.rowId?.let { put("rowId", it.toString()) }
            put("path", override.path)
            put("method", override.method.uppercase())
            put("statusCode", override.statusCode)
            override.exampleId?.let { put("exampleId", it) }
            put("isEnabled", override.isEnabled)
            override.body?.let { put("body", it) }
            override.contentType?.let { put("contentType", it) }
            override.delayMs?.let { put("delayMs", it) }
            override.failureMode?.let { put("failureMode", it.wireName) }
        }.toString()

    fun decodeOverrides(json: String): List<MockOverride> =
        decodeArray(json) {
            MockOverride(
                path = it.string("path"),
                method = it.string("method").uppercase(),
                statusCode = it.int("statusCode"),
                exampleId = it.stringOrNull("exampleId"),
                isEnabled = it.value("isEnabled")?.boolean() ?: true,
                body = it.stringOrNull("body"),
                contentType = it.stringOrNull("contentType"),
                delayMs = it.intOrNull("delayMs"),
                failureMode = it.stringOrNull("failureMode")?.let(::failureMode),
                name = it.stringOrNull("name"),
                // Like upstream, treats a malformed rowId as absent.
                rowId = it.stringOrNull("rowId")?.let(::uuidOrNull),
            )
        }

    fun decodeScenarios(json: String): List<KawarimiServerScenario> =
        decodeArray(json) { scenario ->
            KawarimiServerScenario(
                scenarioId = scenario.string("scenarioId"),
                initial = scenario.string("initial"),
                cases =
                    scenario.list("cases") {
                        val case = it.jsonObject
                        val endpoint = case.required("endpoint").jsonObject
                        KawarimiServerScenario.Case(
                            kawarimiId = case.string("kawarimiId"),
                            rowId = case.uuid("rowId"),
                            endpoint = KawarimiServerScenario.Endpoint(endpoint.string("method"), endpoint.string("path")),
                            next = case.stringOrNull("next"),
                        )
                    },
                description = scenario.stringOrNull("description"),
            )
        }

    fun decodeRequests(json: String): List<KawarimiServerRecordedRequest> =
        decodeArray(json) { request ->
            KawarimiServerRecordedRequest(
                id = request.uuid("id"),
                timestampMillis = epochMillis(request.string("timestamp")),
                method = request.string("method"),
                path = request.string("path"),
                queryItems =
                    request.list("queryItems") {
                        RecordedQueryItem(it.jsonObject.string("name"), it.jsonObject.stringOrNull("value"))
                    },
                headers = request.required("headers").jsonObject.mapValues { (_, value) -> value.string() },
                body = request.stringOrNull("body"),
                matchedOperationId = request.stringOrNull("matchedOperationId"),
                action = request.enum("action"),
                responseStatusCode = request.intOrNull("responseStatusCode"),
            )
        }

    fun decodeSpec(json: String): KawarimiServerSpec {
        val spec = Json.parseToJsonElement(json).jsonObject
        val meta = spec.required("meta").jsonObject
        return KawarimiServerSpec(
            meta =
                KawarimiServerSpec.Meta(
                    title = meta.string("title"),
                    version = meta.string("version"),
                    serverUrl = meta.string("serverURL"),
                    apiPathPrefix = meta.string("apiPathPrefix"),
                    description = meta.stringOrNull("description"),
                ),
            endpoints = spec.list("endpoints") { endpoint(it.jsonObject) },
            securitySchemes = spec.listOrNull("securitySchemes") { securityScheme(it.jsonObject) },
        )
    }

    private fun endpoint(json: JsonObject) =
        KawarimiServerSpec.Endpoint(
            path = json.string("path"),
            method = json.string("method").uppercase(),
            operationId = json.string("operationId"),
            responses = json.list("responses") { mockResponse(it.jsonObject) },
            tags = json.listOrNull("tags") { it.string() },
            security =
                json.listOrNull("security") { requirement ->
                    KawarimiServerSpec.SecurityRequirement(
                        requirement.jsonObject.list("schemes") { scheme ->
                            KawarimiServerSpec.ScopedSecurityScheme(
                                name = scheme.jsonObject.string("name"),
                                scopes = scheme.jsonObject.listOrNull("scopes") { it.string() },
                            )
                        },
                    )
                },
            parameters = json.listOrNull("parameters") { parameter(it.jsonObject) },
            requestBodies = json.listOrNull("requestBodies") { requestBody(it.jsonObject) },
        )

    private fun mockResponse(json: JsonObject) =
        KawarimiServerSpec.MockResponse(
            statusCode = json.int("statusCode"),
            contentType = json.string("contentType"),
            body = json.string("body"),
            exampleId = json.stringOrNull("exampleId"),
            summary = json.stringOrNull("summary"),
            description = json.stringOrNull("description"),
        )

    private fun parameter(json: JsonObject) =
        KawarimiServerSpec.Parameter(
            location = json.enum("location"),
            name = json.string("name"),
            required = json.boolean("required"),
            description = json.stringOrNull("description"),
            schemaType = json.stringOrNull("schemaType"),
        )

    private fun requestBody(json: JsonObject) =
        KawarimiServerSpec.RequestBody(
            required = json.boolean("required"),
            contentType = json.string("contentType"),
            body = json.string("body"),
            exampleId = json.stringOrNull("exampleId"),
            description = json.stringOrNull("description"),
        )

    private fun securityScheme(json: JsonObject) =
        KawarimiServerSpec.SecurityScheme(
            name = json.string("name"),
            type = json.string("type"),
            description = json.stringOrNull("description"),
            apiKeyName = json.stringOrNull("apiKeyName"),
            apiKeyIn = json.stringOrNull("apiKeyIn"),
            httpScheme = json.stringOrNull("httpScheme"),
            bearerFormat = json.stringOrNull("bearerFormat"),
            openIdConnectUrl = json.stringOrNull("openIdConnectURL"),
        )
}

private val MockFailureMode.wireName: String
    get() =
        when (this) {
            MockFailureMode.HANG -> "hang"
            MockFailureMode.CONNECTION_CLOSE -> "connectionClose"
        }

private fun failureMode(raw: String): MockFailureMode =
    requireNotNull(MockFailureMode.entries.firstOrNull { it.wireName == raw }) { "Unknown failureMode: $raw" }

private fun <T> decodeArray(json: String, decode: (JsonObject) -> T): List<T> =
    Json.parseToJsonElement(json).jsonArray.map { decode(it.jsonObject) }

private fun JsonObject.value(key: String): JsonElement? = get(key)?.takeUnless { it is JsonNull }

private fun JsonObject.required(key: String): JsonElement = requireNotNull(value(key)) { "Missing value: $key" }

private fun JsonElement.string(): String =
    jsonPrimitive.also { require(it.isString) { "Expected a string but was $it" } }.content

/** Unlike `JsonPrimitive.boolean`, rejects quoted values and throws [IllegalArgumentException]. */
private fun JsonElement.boolean(): Boolean =
    requireNotNull(jsonPrimitive.takeUnless { it.isString }?.booleanOrNull) { "Expected a boolean but was $this" }

private fun JsonObject.string(key: String): String = required(key).string()

private fun JsonObject.stringOrNull(key: String): String? = value(key)?.string()

private fun JsonObject.int(key: String): Int = required(key).jsonPrimitive.int

private fun JsonObject.intOrNull(key: String): Int? = value(key)?.jsonPrimitive?.int

private fun JsonObject.boolean(key: String): Boolean = required(key).boolean()

private fun <T> JsonObject.listOrNull(key: String, decode: (JsonElement) -> T): List<T>? =
    value(key)?.jsonArray?.map(decode)

private fun <T> JsonObject.list(key: String, decode: (JsonElement) -> T): List<T> = required(key).jsonArray.map(decode)

private inline fun <reified T : Enum<T>> JsonObject.enum(key: String): T {
    val raw = string(key)
    return requireNotNull(enumValues<T>().firstOrNull { it.name.lowercase() == raw }) { "Unknown $key: $raw" }
}

private fun JsonObject.uuid(key: String): UUID {
    val raw = string(key)
    return requireNotNull(uuidOrNull(raw)) { "Invalid UUID in $key: $raw" }
}

private fun uuidOrNull(raw: String): UUID? {
    val text = raw.trim()
    val uuid =
        try {
            UUID.fromString(text)
        } catch (_: IllegalArgumentException) {
            return null
        }
    // fromString also accepts abbreviated groups such as "1-1-1-1-1".
    return uuid.takeIf { it.toString().equals(text, ignoreCase = true) }
}

/** `java.time` needs API 26 and the `X` pattern of [SimpleDateFormat] API 24, both above our minSdk. */
private fun epochMillis(raw: String): Long {
    val (seconds, fraction, zone) =
        requireNotNull(ISO_8601.matchEntire(raw)) { "Expected an ISO 8601 date but was $raw" }.destructured
    val offset = if (zone == "Z") "+0000" else zone.replace(":", "")
    val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).apply { isLenient = false }
    val date =
        try {
            format.parse(seconds + offset)
        } catch (e: ParseException) {
            throw IllegalArgumentException("Invalid date: $raw", e)
        }
    return requireNotNull(date).time + fraction.take(3).padEnd(3, '0').toLong()
}
