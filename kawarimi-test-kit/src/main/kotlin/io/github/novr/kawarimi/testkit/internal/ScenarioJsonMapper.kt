package io.github.novr.kawarimi.testkit.internal

import io.github.novr.kawarimi.core.HttpMethod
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
        val scenarios =
            dto.scenarios.map { scenario ->
                ScenarioDefinition(
                    id = requireId("id", scenario.id, "scenarioId", scenario.scenarioId),
                    ruleIds = scenario.ruleIds,
                )
            }
        return ScenarioDocument(rules = rules, scenarios = scenarios)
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
