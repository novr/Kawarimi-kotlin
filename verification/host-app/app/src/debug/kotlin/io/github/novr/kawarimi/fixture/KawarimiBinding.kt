package io.github.novr.kawarimi.fixture

import io.github.novr.kawarimi.core.AtomicRuleStore
import io.github.novr.kawarimi.okhttp.InterceptorPlacement
import io.github.novr.kawarimi.okhttp.KawarimiInterceptor
import io.github.novr.kawarimi.okhttp.withKawarimi
import okhttp3.Interceptor

private val store = AtomicRuleStore(KawarimiSpec.defaultRules())

public fun bindKawarimi(interceptors: Iterable<Interceptor>): List<Interceptor> {
    val kawarimi = KawarimiInterceptor(store)
    return interceptors.withKawarimi(kawarimi, InterceptorPlacement.Last)
}

public fun debugRuleStore(): AtomicRuleStore = store
