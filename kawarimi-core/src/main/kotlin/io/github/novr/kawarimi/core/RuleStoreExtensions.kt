package io.github.novr.kawarimi.core

public fun MutableRuleStore.upsertRule(rule: OverrideRule): RuleSnapshot =
    update { rules ->
        val index = rules.indexOfFirst { it.id == rule.id }
        if (index < 0) {
            rules + rule
        } else {
            rules.toMutableList().apply { this[index] = rule }
        }
    }

public fun MutableRuleStore.setRuleEnabled(ruleId: String, enabled: Boolean): RuleSnapshot =
    update { rules ->
        val index = rules.indexOfFirst { it.id == ruleId }
        if (index < 0) {
            throw IllegalArgumentException("Unknown rule id: $ruleId")
        }
        rules.toMutableList().apply {
            val existing = this[index]
            this[index] = existing.copy(enabled = enabled)
        }
    }

public fun MutableRuleStore.removeRule(ruleId: String): RuleSnapshot =
    update { rules ->
        rules.filterNot { it.id == ruleId }
    }