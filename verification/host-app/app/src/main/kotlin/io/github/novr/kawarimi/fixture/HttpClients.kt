package io.github.novr.kawarimi.fixture

import okhttp3.Interceptor
import okhttp3.OkHttpClient

public fun buildClient(interceptors: List<Interceptor>): OkHttpClient =
    OkHttpClient.Builder()
        .apply { interceptors.forEach { addInterceptor(it) } }
        .build()