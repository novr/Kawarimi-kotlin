package io.github.novr.kawarimi.okhttp

import kotlin.reflect.KClass
import okhttp3.Interceptor
import okhttp3.OkHttpClient

/**
 * Inserts [interceptor] at [placement]. Only its position relative to the target is guaranteed;
 * the order among existing interceptors is the iteration order of the receiver.
 *
 * @throws IllegalStateException if the target is absent or Kawarimi is already installed.
 */
public fun Iterable<Interceptor>.withKawarimi(
    interceptor: KawarimiInterceptor,
    placement: InterceptorPlacement,
): List<Interceptor> = KawarimiInstallation.order(toList(), interceptor, placement)

/**
 * Same as [withKawarimi] for application interceptors already added to this builder.
 * Call it last: interceptors added afterwards run inside Kawarimi and are skipped on a match.
 */
public fun OkHttpClient.Builder.installKawarimi(
    interceptor: KawarimiInterceptor,
    placement: InterceptorPlacement,
): OkHttpClient.Builder {
    val ordered = KawarimiInstallation.order(interceptors().toList(), interceptor, placement)
    interceptors().clear()
    interceptors().addAll(ordered)
    return this
}

internal object KawarimiInstallation {
    fun order(
        existing: List<Interceptor>,
        interceptor: KawarimiInterceptor,
        placement: InterceptorPlacement,
    ): List<Interceptor> {
        if (existing.any { it is KawarimiInterceptor }) {
            throw IllegalStateException("KawarimiInterceptor is already installed")
        }
        val mutable = existing.toMutableList()
        when (placement) {
            is InterceptorPlacement.First -> mutable.add(0, interceptor)
            is InterceptorPlacement.Last -> mutable.add(interceptor)
            is InterceptorPlacement.Before -> {
                val index = firstIndexOf(mutable, placement.target)
                    ?: throw IllegalStateException("Placement target not found: ${placement.target}")
                mutable.add(index, interceptor)
            }
            is InterceptorPlacement.After -> {
                val index = lastIndexOf(mutable, placement.target)
                    ?: throw IllegalStateException("Placement target not found: ${placement.target}")
                mutable.add(index + 1, interceptor)
            }
        }
        return mutable
    }

    private fun firstIndexOf(
        interceptors: List<Interceptor>,
        target: KClass<out Interceptor>,
    ): Int? = interceptors.indexOfFirst { target.isInstance(it) }.takeIf { it >= 0 }

    private fun lastIndexOf(
        interceptors: List<Interceptor>,
        target: KClass<out Interceptor>,
    ): Int? = interceptors.indexOfLast { target.isInstance(it) }.takeIf { it >= 0 }
}