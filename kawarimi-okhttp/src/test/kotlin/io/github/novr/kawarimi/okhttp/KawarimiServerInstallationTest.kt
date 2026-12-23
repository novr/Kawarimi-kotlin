package io.github.novr.kawarimi.okhttp

import io.github.novr.kawarimi.core.AtomicRuleStore
import mockwebserver3.MockWebServer
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class KawarimiServerInstallationTest {
    private class Passthrough : Interceptor {
        override fun intercept(chain: Interceptor.Chain) = chain.proceed(chain.request())
    }

  private val serverInterceptor =
        KawarimiServerInterceptor("http://127.0.0.1:1", setOf("example.com"))

    @Test
    fun appendsAtEnd() {
        val a = Passthrough()
        assertEquals(listOf(a, serverInterceptor), listOf(a).withKawarimiServer(serverInterceptor))
    }

    @Test
    fun rejectsDuplicateServer() {
        assertThrows(IllegalStateException::class.java) {
            listOf(serverInterceptor).withKawarimiServer(serverInterceptor)
        }
    }

    @Test
    fun rejectsKawarimiAfterServer() {
        val kawarimi = KawarimiInterceptor(AtomicRuleStore())
        assertThrows(IllegalStateException::class.java) {
            listOf(serverInterceptor).withKawarimi(kawarimi, InterceptorPlacement.Last)
        }
    }

    @Test
    fun allowsKawarimiBeforeServer() {
        val kawarimi = KawarimiInterceptor(AtomicRuleStore())
        val ordered =
            listOf(kawarimi)
                .withKawarimiServer(serverInterceptor)
        assertEquals(listOf(kawarimi, serverInterceptor), ordered)
    }
}