package io.github.novr.kawarimi.core

public interface RuleStore {
    public fun currentSnapshot(): RuleSnapshot

    public fun match(request: KawarimiRequest): MatchResult?
}

public interface MutableRuleStore : RuleStore {
    public fun replace(rules: List<OverrideRule>, scenarioName: String? = null): RuleSnapshot

    /**
     * Applies [transform] to the current rule list. The transform may run more than once on contention;
     * it must be side-effect free.
     */
    public fun update(transform: (List<OverrideRule>) -> List<OverrideRule>): RuleSnapshot

    public fun clear(): RuleSnapshot
}