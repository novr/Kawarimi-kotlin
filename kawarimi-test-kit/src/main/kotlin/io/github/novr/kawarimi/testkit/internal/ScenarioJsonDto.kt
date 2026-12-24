package io.github.novr.kawarimi.testkit.internal

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
internal data class ScenarioFileDto(
    val schemaVersion: Int,
    val rules: List<RuleDto> = emptyList(),
    val scenarios: List<ScenarioDto> = emptyList(),
)

@Serializable
internal data class RuleDto(
    val id: String? = null,
    @SerialName("rowId") val rowId: String? = null,
    val method: String,
    val path: String,
    val host: String? = null,
    val pathMatchType: String = "EXACT",
    val query: Map<String, String?> = emptyMap(),
    val headers: Map<String, String?> = emptyMap(),
    @SerialName("responseHeaders") val responseHeaders: Map<String, String> = emptyMap(),
    val statusCode: Int,
    val contentType: String? = null,
    val body: String? = null,
    val bodyFile: String? = null,
    @SerialName("isEnabled") val isEnabled: Boolean = true,
    val priority: Int = 0,
    @SerialName("delayMs") val delayMs: Long = 0,
    val failureMode: String? = null,
    val exampleId: String? = null,
)

@Serializable
internal data class ScenarioDto(
    val id: String? = null,
    @SerialName("scenarioId") val scenarioId: String? = null,
    val ruleIds: List<String>? = null,
    val initial: String? = null,
    val cases: List<CaseDto>? = null,
    val description: String? = null,
)

@Serializable
internal data class CaseDto(
    val kawarimiId: String,
    val next: String? = null,
    val rowId: String,
    val endpoint: EndpointDto? = null,
)

@Serializable
internal data class EndpointDto(
    val method: String,
    val path: String,
)
