package io.github.novr.kawarimi.henge

import io.github.novr.kawarimi.core.MutableRuleStore
import io.github.novr.kawarimi.core.OverrideRule
import io.github.novr.kawarimi.core.RuleSnapshot

internal class NotifyingRuleStore(
    private val delegate: MutableRuleStore,
    private val onChanged: () -> Unit,
) : MutableRuleStore by delegate {
    override fun replace(rules: List<OverrideRule>, scenarioName: String?): RuleSnapshot =
        delegate.replace(rules, scenarioName).also { onChanged() }

    override fun update(transform: (List<OverrideRule>) -> List<OverrideRule>): RuleSnapshot =
        delegate.update(transform).also { onChanged() }

    override fun clear(): RuleSnapshot = delegate.clear().also { onChanged() }
}
