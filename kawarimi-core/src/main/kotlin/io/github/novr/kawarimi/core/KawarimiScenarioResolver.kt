package io.github.novr.kawarimi.core

public enum class KawarimiScenarioFallbackReason {
    SCENARIO_ID_MISSING,
    INVALID_TOKEN,
    SCENARIO_NOT_FOUND,
    DUPLICATE_CASES,
    CASE_NOT_FOUND,
    RULE_NOT_FOUND,
}

public sealed interface KawarimiScenarioResolution {
    public class Matched internal constructor(
        public val match: MatchResult,
        public val nextKawarimiId: String?,
    ) : KawarimiScenarioResolution

    /** The scenario does not answer the request; use [RuleStore.match] instead. */
    public class Fallback internal constructor(
        public val reason: KawarimiScenarioFallbackReason,
    ) : KawarimiScenarioResolution
}

public object KawarimiScenarioResolver {
    /** @param kawarimiId current step; [KawarimiScenario.initial] is used if it is null or malformed */
    public fun resolve(
        scenarios: List<KawarimiScenario>,
        snapshot: RuleSnapshot,
        request: KawarimiRequest,
        scenarioId: String?,
        kawarimiId: String?,
    ): KawarimiScenarioResolution {
        if (scenarioId == null) return fallback(KawarimiScenarioFallbackReason.SCENARIO_ID_MISSING)
        val wantedScenario =
            KawarimiScenarioTokens.normalize(scenarioId) ?: return fallback(KawarimiScenarioFallbackReason.INVALID_TOKEN)
        val scenario =
            scenarios.firstOrNull { KawarimiScenarioTokens.normalize(it.scenarioId) == wantedScenario }
                ?: return fallback(KawarimiScenarioFallbackReason.SCENARIO_NOT_FOUND)
        val step =
            KawarimiScenarioTokens.normalize(kawarimiId)
                ?: KawarimiScenarioTokens.normalize(scenario.initial)
                ?: return fallback(KawarimiScenarioFallbackReason.INVALID_TOKEN)

        val candidates =
            scenario.cases
                .filter { KawarimiScenarioTokens.normalize(it.kawarimiId) == step }
                .map { case -> case to snapshot.rules.firstOrNull { it.id == case.ruleId } }
        val matches =
            candidates.mapNotNull { (case, rule) ->
                rule?.takeIf { RuleMatching.matchesRule(request, it) }?.let { case to it }
            }
        if (matches.size > 1) return fallback(KawarimiScenarioFallbackReason.DUPLICATE_CASES)
        val (case, rule) =
            matches.firstOrNull()
                ?: return fallback(
                    if (candidates.any { it.second == null }) {
                        KawarimiScenarioFallbackReason.RULE_NOT_FOUND
                    } else {
                        KawarimiScenarioFallbackReason.CASE_NOT_FOUND
                    },
                )
        return KawarimiScenarioResolution.Matched(
            match = MatchResult(rule = rule, snapshotVersion = snapshot.version),
            nextKawarimiId = KawarimiScenarioTokens.normalize(case.next),
        )
    }

    private fun fallback(reason: KawarimiScenarioFallbackReason) = KawarimiScenarioResolution.Fallback(reason)
}
