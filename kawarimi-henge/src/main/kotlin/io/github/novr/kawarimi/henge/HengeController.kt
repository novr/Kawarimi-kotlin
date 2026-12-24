package io.github.novr.kawarimi.henge

import io.github.novr.kawarimi.core.HttpMethod
import io.github.novr.kawarimi.core.KawarimiRequest
import io.github.novr.kawarimi.core.MockFailureMode
import io.github.novr.kawarimi.core.MutableRuleStore
import io.github.novr.kawarimi.core.OperationMock
import io.github.novr.kawarimi.core.OverrideRule
import io.github.novr.kawarimi.core.PathMatcher
import io.github.novr.kawarimi.core.ResponseOption
import io.github.novr.kawarimi.core.RuleValidator
import io.github.novr.kawarimi.core.Severity
import io.github.novr.kawarimi.core.StubResponse
import io.github.novr.kawarimi.core.ValidationIssue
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
            .map { HengeExtraRuleState(it.id, it.enabled, it.matcher.method, it.pathLabel()) }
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

    /** The rule that the operation switch controls, or the one it would add if the store has none. */
    internal fun operationRule(operationId: String): OverrideRule? {
        val mock = catalog.firstOrNull { it.definition.operationId == operationId } ?: return null
        val default = mock.createRule(mock.options.first(), host)
        return rule(default.id) ?: default
    }

    internal fun rule(ruleId: String): OverrideRule? = store.currentSnapshot().rules.firstOrNull { it.id == ruleId }

    /**
     * Replaces the response of [rule], as it was when editing started, and adds the rule if the store has none.
     *
     * @return the errors that prevented saving; empty on success
     */
    internal fun saveResponse(
        rule: OverrideRule,
        statusCode: Int,
        body: String,
        delayMillis: Long,
        failureMode: MockFailureMode?,
    ): List<ValidationIssue> {
        val previous = rule.response
        val previousBytes = previous.bodyBytes()
        val bytes =
            when {
                // Bodies that are not UTF-8 text would not survive the round trip through the editor.
                body == String(previousBytes) -> previousBytes
                body.isBlank() -> ByteArray(0)
                else -> body.toByteArray()
            }
        val response =
            StubResponse(
                statusCode = statusCode,
                body = bytes,
                contentType = previous.contentType ?: "application/json".takeIf { bytes.isNotEmpty() },
                headers = previous.headers,
                delayMillis = delayMillis,
                failureMode = failureMode,
            )
        val current = rule(rule.id)
        val next = (current ?: rule).copy(response = response)
        val errors = RuleValidator.validate(listOf(next)).filter { it.severity == Severity.ERROR }
        if (errors.isEmpty() && next != current) store.upsertRule(next)
        return errors
    }

    private fun effectiveMatcherId(path: String, method: HttpMethod): String? {
        if ('{' in path) return null
        val request = KawarimiRequest(method, path, host = host)
        return store.match(request)?.rule?.id
    }

    private fun responsesEqual(left: StubResponse, right: StubResponse): Boolean =
        left.statusCode == right.statusCode &&
            left.contentType == right.contentType &&
            left.failureMode == right.failureMode &&
            left.bodyBytes().contentEquals(right.bodyBytes())

    private fun StubResponse.copyPreservingTiming(previous: StubResponse?): StubResponse =
        StubResponse(
            statusCode = statusCode,
            body = bodyBytes(),
            contentType = contentType,
            headers = headers,
            delayMillis = previous?.delayMillis ?: delayMillis,
            // Not carried over: a hang would mask the newly selected response.
            failureMode = failureMode,
        )
}

internal fun OverrideRule.pathLabel(): String =
    when (val path = matcher.path) {
        is PathMatcher.Exact -> path.encodedPath
        is PathMatcher.Template -> path.pattern
        is PathMatcher.Prefix -> path.encodedPrefix + "*"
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