package io.github.novr.kawarimi.okhttp

import io.github.novr.kawarimi.core.AtomicRuleStore
import io.github.novr.kawarimi.core.HttpMethod
import io.github.novr.kawarimi.core.OverrideRule
import io.github.novr.kawarimi.core.PathMatcher
import io.github.novr.kawarimi.core.RequestMatcher
import io.github.novr.kawarimi.core.StubResponse
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class KawarimiInstallationTest {
    private open class Passthrough : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response = chain.proceed(chain.request())
    }

    private class A : Passthrough()

    private class B : Passthrough()

    private class C : Passthrough()

    private val kawarimi = KawarimiInterceptor(AtomicRuleStore())

    @Test
    fun relativePlacementHoldsForEveryInputOrder() {
        val (a, b, c) = Triple(A(), B(), C())
        listOf(listOf(a, b, c), listOf(a, c, b), listOf(b, a, c), listOf(b, c, a), listOf(c, a, b), listOf(c, b, a))
            .forEach { input ->
                val before = input.withKawarimi(kawarimi, InterceptorPlacement.Before(B::class))
                assertEquals(before.indexOf(b) - 1, before.indexOf(kawarimi))
                assertEquals(input, before - kawarimi)
                val after = input.withKawarimi(kawarimi, InterceptorPlacement.After(B::class))
                assertEquals(after.indexOf(b) + 1, after.indexOf(kawarimi))
                assertEquals(input, after - kawarimi)
            }
    }

    @Test
    fun placesAroundMultipleTargetsAndAtEnds() {
        val (a, b1, c, b2) = listOf(A(), B(), C(), B())
        val input = listOf(a, b1, c, b2)
        assertEquals(listOf(a, kawarimi, b1, c, b2), input.withKawarimi(kawarimi, InterceptorPlacement.Before(B::class)))
        assertEquals(listOf(a, b1, c, b2, kawarimi), input.withKawarimi(kawarimi, InterceptorPlacement.After(B::class)))
        assertEquals(listOf(kawarimi) + input, input.withKawarimi(kawarimi, InterceptorPlacement.First))
        assertEquals(input + kawarimi, input.withKawarimi(kawarimi, InterceptorPlacement.Last))
    }

    @Test
    fun failedInstallLeavesBuilderUnchanged() {
        val a = A()
        val builder = OkHttpClient.Builder().addInterceptor(a)
        assertThrows(IllegalStateException::class.java) {
            builder.installKawarimi(kawarimi, InterceptorPlacement.Before(B::class))
        }
        assertEquals(listOf<Interceptor>(a), builder.interceptors())
        builder.installKawarimi(kawarimi, InterceptorPlacement.First)
        assertThrows(IllegalStateException::class.java) { builder.installKawarimi(kawarimi, InterceptorPlacement.Last) }
        assertEquals(listOf(kawarimi, a), builder.interceptors())
    }

    @Test
    fun lastSeesHeadersAddedByEarlierInterceptors() {
        val matcher =
            RequestMatcher(HttpMethod.GET, PathMatcher.Exact("/a"), headers = mapOf("Authorization" to "Bearer t"))
        val store = AtomicRuleStore(listOf(OverrideRule("auth", matcher, StubResponse.empty())))
        val auth =
            Interceptor { chain ->
                chain.proceed(chain.request().newBuilder().header("Authorization", "Bearer t").build())
            }
        val client =
            OkHttpClient.Builder()
                .addInterceptor(auth)
                .installKawarimi(KawarimiInterceptor(store), InterceptorPlacement.Last)
                .build()
        client.newCall(Request.Builder().url("http://localhost:1/a").build()).execute().use { assertEquals(204, it.code) }
    }
}
