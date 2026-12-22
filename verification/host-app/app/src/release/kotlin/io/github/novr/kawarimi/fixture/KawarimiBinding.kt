package io.github.novr.kawarimi.fixture

import okhttp3.Interceptor

public fun bindKawarimi(interceptors: Iterable<Interceptor>): List<Interceptor> = interceptors.toList()
