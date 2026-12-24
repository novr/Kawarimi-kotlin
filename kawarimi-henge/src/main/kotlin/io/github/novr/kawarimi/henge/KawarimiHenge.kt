package io.github.novr.kawarimi.henge

import android.app.Activity
import io.github.novr.kawarimi.core.KawarimiScenario
import io.github.novr.kawarimi.core.MutableRuleStore
import io.github.novr.kawarimi.core.OperationMock
import io.github.novr.kawarimi.core.OverrideRule

public object KawarimiHenge {
    /**
     * Shows the admin dialog. Both callbacks run on the main thread.
     *
     * @param scenarios scenarios whose rules can be enabled or disabled together; pass the interceptor's list.
     * @param onRulesChanged called after each write this dialog makes to [store], without throttling.
     * Writes made to [store] elsewhere are not reported.
     * @param onDismiss called when the dialog closes, whether or not rules changed. Not guaranteed when
     * [activity] is destroyed while the dialog is open.
     */
    public fun show(
        activity: Activity,
        store: MutableRuleStore,
        catalog: List<OperationMock>,
        resetRules: List<OverrideRule>,
        host: String? = null,
        scenarios: List<KawarimiScenario> = emptyList(),
        onRulesChanged: (() -> Unit)? = null,
        onDismiss: (() -> Unit)? = null,
    ) {
        val dialogStore = onRulesChanged?.let { NotifyingRuleStore(store, it) } ?: store
        HengeDialog(
            activity,
            HengeController(dialogStore, catalog, resetRules, host),
            HengeScenarios(dialogStore, scenarios, resetRules),
            onDismiss,
        ).show()
    }
}