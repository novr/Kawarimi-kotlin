package io.github.novr.kawarimi.okhttp

import okhttp3.Interceptor
import okhttp3.OkHttpClient

/**
 * Appends [interceptor] after existing application interceptors.
 * [KawarimiInterceptor] must appear earlier in the chain when both are installed.
 */
public fun Iterable<Interceptor>.withKawarimiServer(interceptor: KawarimiServerInterceptor): List<Interceptor> =
    KawarimiInstallation.orderServer(toList(), interceptor)

/** Same as [withKawarimiServer] for interceptors already added to this builder. */
public fun OkHttpClient.Builder.installKawarimiServer(interceptor: KawarimiServerInterceptor): OkHttpClient.Builder {
    val ordered = KawarimiInstallation.orderServer(interceptors().toList(), interceptor)
    interceptors().clear()
    interceptors().addAll(ordered)
    return this
}