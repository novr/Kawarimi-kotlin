package io.github.novr.kawarimi.testkit.internal

import io.github.novr.kawarimi.core.HttpMethod
import io.github.novr.kawarimi.core.KawarimiScenario
import io.github.novr.kawarimi.core.KawarimiScenarioCase
import io.github.novr.kawarimi.core.MockFailureMode
import io.github.novr.kawarimi.core.OverrideRule
import io.github.novr.kawarimi.core.PathMatcher
import io.github.novr.kawarimi.core.RequestMatcher
import io.github.novr.kawarimi.core.StubResponse
import io.github.novr.kawarimi.testkit.ScenarioDefinition
import io.github.novr.kawarimi.testkit.ScenarioDocument

internal object ScenarioJsonMapper {
    /** @throws IllegalArgumentException if the document cannot be represented as rules. */
    fun toDocument(
        dto: ScenarioFileDto,
        readBodyFile: (String) -> ByteArray = { throw IllegalArgumentException("bodyFile is not available: $it") },
    ): ScenarioDocument {
        val rules = dto.rules.map { toRule(it, readBodyFile) }
        val rulesById = rules.associateBy { it.id }
        return ScenarioDocument(rules = rules, scenarios = dto.scenarios.map { toScenario(it, rulesById) })
    }

    private fun toScenario(dto: ScenarioDto, rulesById: Map<String, OverrideRule>): ScenarioDefinition {
        val id = requireId("id", dto.id, "scenarioId", dto.scenarioId)
        require((dto.ruleIds == null) != (dto.cases == null)) { "Scenario $id needs either ruleIds or cases" }
        if (dto.cases == null) {
            require(dto.initial == null && dto.description == null) { "Scenario $id sets initial or description without cases" }
            return ScenarioDefinition(id = id, ruleIds = dto.ruleIds.orEmpty())
        }
        val cases =
            dto.cases.map { case ->
                case.endpoint?.let { endpoint -> requireSameEndpoint(id, case, endpoint, rulesById[case.rowId]) }
                KawarimiScenarioCase(kawarimiId = case.kawarimiId, ruleId = case.rowId, next = case.next)
            }
        val steps =
            KawarimiScenario(
                scenarioId = id,
                initial = requireNotNull(dto.initial) { "Scenario $id has cases but no initial" },
                cases = cases,
                description = dto.description,
            )
        return ScenarioDefinition(id = id, ruleIds = cases.map { it.ruleId }.distinct(), steps = steps)
    }

    private fun requireSameEndpoint(scenarioId: String, case: CaseDto, endpoint: EndpointDto, rule: OverrideRule?) {
        // An unknown rowId is left to the verification report.
        val matcher = rule?.matcher ?: return
        require(HttpMethod.parseOrNull(endpoint.method) == matcher.method && matcher.path.matches(endpoint.path)) {
            "Scenario $scenarioId case ${case.kawarimiId}: endpoint ${endpoint.method} ${endpoint.path} " +
                "does not match rule ${rule.id} (${matcher.method.name} ${matcher.path.describe()})"
        }
    }

    private fun toRule(dto: RuleDto, readBodyFile: (String) -> ByteArray): OverrideRule {
        val id = requireId("id", dto.id, "rowId", dto.rowId)
        require(dto.body == null || dto.bodyFile == null) { "Rule $id sets both body and bodyFile" }
        val method =
            HttpMethod.parseOrNull(dto.method)
                ?: throw IllegalArgumentException("Unknown HTTP method: ${dto.method}")
        val pathMatcher =
            when (dto.pathMatchType.uppercase()) {
                "EXACT" -> PathMatcher.Exact(dto.path)
                "TEMPLATE" -> PathMatcher.Template(dto.path)
                "PREFIX" -> PathMatcher.Prefix(dto.path)
                else -> throw IllegalArgumentException("Unknown pathMatchType: ${dto.pathMatchType}")
            }
        val bodyBytes =
            dto.body?.toByteArray(Charsets.UTF_8)
                ?: dto.bodyFile?.let(readBodyFile)
                ?: ByteArray(0)
        return OverrideRule(
            id = id,
            matcher =
                RequestMatcher(
                    method = method,
                    path = pathMatcher,
                    query = dto.query,
                    headers = dto.headers,
                    host = dto.host,
                ),
            response =
                StubResponse(
                    statusCode = dto.statusCode,
                    body = bodyBytes,
                    contentType = dto.contentType,
                    headers = dto.responseHeaders,
                    delayMillis = dto.delayMs,
                    failureMode = dto.failureMode?.let(::toFailureMode),
                ),
            enabled = dto.isEnabled,
            priority = dto.priority,
            exampleId = dto.exampleId,
        )
    }

    private fun toFailureMode(value: String): MockFailureMode =
        when (value) {
            "hang" -> MockFailureMode.HANG
            "connectionClose" -> MockFailureMode.CONNECTION_CLOSE
            else -> throw IllegalArgumentException("Unknown failureMode: $value")
        }

    private fun requireId(name: String, id: String?, alias: String, aliasId: String?): String {
        require(id == null || aliasId == null || id == aliasId) { "$name and $alias differ: $id, $aliasId" }
        return requireNotNull(id ?: aliasId) { "$name or $alias is required" }
    }
}
