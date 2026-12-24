package io.github.novr.kawarimi.okhttp

import io.github.novr.kawarimi.core.MockFailureMode
import io.github.novr.kawarimi.core.RecordedQueryItem
import java.io.IOException
import java.util.UUID

/**
 * A response override stored by a KawarimiServer.
 *
 * @property path path template of the operation; the server adds its path prefix if missing
 * @property exampleId null selects the default example
 * @property body null or empty uses the example of the OpenAPI document
 * @property contentType null means JSON when [body] is set
 * @property failureMode takes precedence over [delayMs]
 * @property rowId assigned by the server; keep it when changing a fetched override
 */
public data class MockOverride(
    public val path: String,
    public val method: String,
    public val statusCode: Int,
    public val exampleId: String? = null,
    public val isEnabled: Boolean = true,
    public val body: String? = null,
    public val contentType: String? = null,
    public val delayMs: Int? = null,
    public val failureMode: MockFailureMode? = null,
    public val name: String? = null,
    public val rowId: UUID? = null,
)

public enum class KawarimiReloadResult {
    APPLIED,

    /** The files contained the overrides that were already in use. */
    UNCHANGED,
}

public data class KawarimiReloadResponse(
    public val result: KawarimiReloadResult,
    public val overrides: List<MockOverride>,
)

/** A scenario of a KawarimiServer. Unlike a local `KawarimiScenario`, its cases refer to [MockOverride.rowId]. */
public data class KawarimiServerScenario(
    public val scenarioId: String,
    public val initial: String,
    public val cases: List<Case>,
    public val description: String? = null,
) {
    public data class Case(
        public val kawarimiId: String,
        public val rowId: UUID,
        public val endpoint: Endpoint,
        public val next: String? = null,
    )

    public data class Endpoint(
        public val method: String,
        public val path: String,
    )
}

/**
 * A request recorded by a KawarimiServer.
 *
 * @property timestampMillis in milliseconds since the Unix epoch
 */
public data class KawarimiServerRecordedRequest(
    public val id: UUID,
    public val timestampMillis: Long,
    public val method: String,
    public val path: String,
    public val queryItems: List<RecordedQueryItem>,
    public val headers: Map<String, String>,
    public val body: String?,
    public val matchedOperationId: String?,
    public val action: Action,
    public val responseStatusCode: Int?,
) {
    public enum class Action {
        MOCK,

        /** Sent to the upstream API. */
        FORWARD,

        /** Handled by the server application itself. */
        PASSTHROUGH,
    }
}

/** The OpenAPI document as described by a KawarimiServer. */
public data class KawarimiServerSpec(
    public val meta: Meta,
    public val endpoints: List<Endpoint>,
    public val securitySchemes: List<SecurityScheme>? = null,
) {
    public data class Meta(
        public val title: String,
        public val version: String,
        public val serverUrl: String,
        public val apiPathPrefix: String,
        public val description: String? = null,
    )

    public data class Endpoint(
        public val path: String,
        public val method: String,
        public val operationId: String,
        public val responses: List<MockResponse>,
        public val tags: List<String>? = null,
        public val security: List<SecurityRequirement>? = null,
        public val parameters: List<Parameter>? = null,
        public val requestBodies: List<RequestBody>? = null,
    )

    public data class MockResponse(
        public val statusCode: Int,
        public val contentType: String,
        public val body: String,
        public val exampleId: String? = null,
        public val summary: String? = null,
        public val description: String? = null,
    )

    public data class Parameter(
        public val location: ParameterLocation,
        public val name: String,
        public val required: Boolean,
        public val description: String? = null,
        public val schemaType: String? = null,
    )

    public enum class ParameterLocation { PATH, QUERY, HEADER }

    public data class RequestBody(
        public val required: Boolean,
        public val contentType: String,
        public val body: String,
        public val exampleId: String? = null,
        public val description: String? = null,
    )

    public data class SecurityScheme(
        public val name: String,
        public val type: String,
        public val description: String? = null,
        public val apiKeyName: String? = null,
        public val apiKeyIn: String? = null,
        public val httpScheme: String? = null,
        public val bearerFormat: String? = null,
        public val openIdConnectUrl: String? = null,
    )

    public data class SecurityRequirement(
        public val schemes: List<ScopedSecurityScheme>,
    )

    public data class ScopedSecurityScheme(
        public val name: String,
        public val scopes: List<String>? = null,
    )
}

/**
 * A KawarimiServer rejected an admin request, or answered it with an unexpected body or header ([cause] is then set).
 *
 * @property body the response body; the message contains its first 200 characters
 */
public class KawarimiApiException(
    public val statusCode: Int,
    public val body: String,
    cause: Throwable? = null,
) : IOException(
        buildString {
            if (cause != null) append("Unexpected response: ")
            append("HTTP ").append(statusCode)
            if (body.isNotEmpty()) append(" — ").append(body.take(200))
        },
        cause,
    )
