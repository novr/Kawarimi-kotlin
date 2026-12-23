package io.github.novr.kawarimi.henge

import android.app.Activity
import io.github.novr.kawarimi.core.MutableRuleStore
import io.github.novr.kawarimi.core.OperationMock
import io.github.novr.kawarimi.core.OverrideRule

public object KawarimiHenge {
    public fun show(
        activity: Activity,
        store: MutableRuleStore,
        catalog: List<OperationMock>,
        resetRules: List<OverrideRule>,
        host: String? = null,
    ) {
        HengeDialog(activity, HengeController(store, catalog, resetRules, host)).show()
    }
}