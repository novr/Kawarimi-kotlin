package io.github.novr.kawarimi.henge

import io.github.novr.kawarimi.core.HttpMethod
import io.github.novr.kawarimi.core.KawarimiRequest
import io.github.novr.kawarimi.core.MutableRuleStore
import io.github.novr.kawarimi.core.OperationMock
import io.github.novr.kawarimi.core.OverrideRule
import io.github.novr.kawarimi.core.PathMatcher
import io.github.novr.kawarimi.core.ResponseOption
import io.github.novr.kawarimi.core.StubResponse
import io.github.novr.kawarimi.core.upsertRule

public class HengeController(
    private val store: MutableRuleStore,
    private val catalog: List<OperationMock>,
    private val resetRules: List<OverrideRule>,
    private val host: String? = null,
) {
    public fun operations(): List<HengeOperationState> =
        catalog.map { mock ->
            val ruleId = mock.createRule(mock.options.first(), host).id
            val rule = store.currentSnapshot().rules.firstOrNull { it.id == ruleId }
            val selected =
                mock.options.firstOrNull { option ->
                    rule != null && responsesEqual(rule.response, mock.createRule(option, host).response)
                }
            HengeOperationState(
                operationId = mock.definition.operationId,
                method = mock.definition.method,
                path = mock.definition.path,
                enabled = rule?.enabled == true,
                selectedOption = selected,
                custom = rule != null && selected == null,
                effectiveRuleId = effectiveMatcherId(mock.definition.path, mock.definition.method),
                options = mock.options,
            )
        }

    public fun extraRules(): List<HengeExtraRuleState> {
        val knownIds = catalog.flatMap { mock -> mock.options.map { mock.createRule(it, host).id } }.toSet()
        return store.currentSnapshot().rules
            .filterNot { it.id in knownIds }
            .map { HengeExtraRuleState(it.id, it.enabled, it.matcher.method, pathLabel(it)) }
    }

    public fun setEnabled(operationId: String, enabled: Boolean) {
        val mock = catalog.firstOrNull { it.definition.operationId == operationId } ?: return
        val ruleId = mock.createRule(mock.options.first(), host).id
        val existing = store.currentSnapshot().rules.firstOrNull { it.id == ruleId }
        if (existing == null) {
            if (!enabled) return
            store.upsertRule(mock.createRule(mock.options.first(), host))
            return
        }
        if (enabled) {
            store.upsertRule(existing.copy(enabled = true))
        } else {
            store.upsertRule(existing.copy(enabled = false))
        }
    }

    public fun selectOption(operationId: String, option: ResponseOption) {
        val mock = catalog.firstOrNull { it.definition.operationId == operationId } ?: return
        val existing = store.currentSnapshot().rules.firstOrNull { it.id == mock.createRule(option, host).id }
        val next = mock.createRule(option, host)
        store.upsertRule(
            next.copy(
                enabled = existing?.enabled ?: true,
                priority = existing?.priority ?: next.priority,
                response =
                    next.response.copyPreservingTiming(existing?.response),
            ),
        )
    }

    public fun setExtraEnabled(ruleId: String, enabled: Boolean) {
        val existing = store.currentSnapshot().rules.firstOrNull { it.id == ruleId } ?: return
        store.upsertRule(existing.copy(enabled = enabled))
    }

    public fun reset() {
        store.replace(resetRules, scenarioName = store.currentSnapshot().scenarioName)
    }

    private fun effectiveMatcherId(path: String, method: HttpMethod): String? {
        if ('{' in path) return null
        val request = KawarimiRequest(method, path, host = host)
        return store.match(request)?.rule?.id
    }

    private fun pathLabel(rule: OverrideRule): String =
        when (val matcher = rule.matcher.path) {
            is PathMatcher.Exact -> matcher.encodedPath
            is PathMatcher.Template -> matcher.pattern
            is PathMatcher.Prefix -> matcher.encodedPrefix + "*"
        }

    private fun responsesEqual(left: StubResponse, right: StubResponse): Boolean =
        left.statusCode == right.statusCode &&
            left.contentType == right.contentType &&
            left.bodyBytes().contentEquals(right.bodyBytes())

    private fun StubResponse.copyPreservingTiming(previous: StubResponse?): StubResponse =
        StubResponse(
            statusCode = statusCode,
            body = bodyBytes(),
            contentType = contentType,
            headers = headers,
            delayMillis = previous?.delayMillis ?: delayMillis,
            // Not carried over: a hang would mask the newly selected response, and the UI cannot clear it.
            failureMode = failureMode,
        )
}

public data class HengeOperationState(
    public val operationId: String,
    public val method: HttpMethod,
    public val path: String,
    public val enabled: Boolean,
    public val selectedOption: ResponseOption?,
    public val custom: Boolean,
    public val effectiveRuleId: String?,
    public val options: List<ResponseOption>,
)

public data class HengeExtraRuleState(
    public val ruleId: String,
    public val enabled: Boolean,
    public val method: HttpMethod,
    public val path: String,
)