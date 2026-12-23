package io.github.novr.kawarimi.core

import java.util.concurrent.atomic.AtomicReference

public class AtomicRuleStore(
    initialRules: List<OverrideRule> = emptyList(),
) : MutableRuleStore {
    private val snapshotRef =
        AtomicReference(RuleSnapshot(version = 1, rules = validated(initialRules), scenarioName = null))

    override fun currentSnapshot(): RuleSnapshot = snapshotRef.get()

    override fun match(request: KawarimiRequest): MatchResult? = RuleMatching.match(request, snapshotRef.get())

    override fun replace(rules: List<OverrideRule>, scenarioName: String?): RuleSnapshot {
        val next = validated(rules)
        return commit { current -> RuleSnapshot(current.version + 1, next, scenarioName) }
    }

    override fun update(transform: (List<OverrideRule>) -> List<OverrideRule>): RuleSnapshot =
        commit { current ->
            RuleSnapshot(current.version + 1, validated(transform(current.rules)), current.scenarioName)
        }

    override fun clear(): RuleSnapshot = replace(emptyList(), scenarioName = null)

    private inline fun commit(next: (RuleSnapshot) -> RuleSnapshot): RuleSnapshot {
        while (true) {
            val current = snapshotRef.get()
            val candidate = next(current)
            if (snapshotRef.compareAndSet(current, candidate)) return candidate
        }
    }

    private fun validated(rules: List<OverrideRule>): List<OverrideRule> {
        val copy = rules.toList()
        val errors = RuleValidator.validate(copy).filter { it.severity == Severity.ERROR }
        require(errors.isEmpty()) { errors.joinToString("; ") { "${it.code} [${it.ruleId}]: ${it.message}" } }
        return copy
    }
}
