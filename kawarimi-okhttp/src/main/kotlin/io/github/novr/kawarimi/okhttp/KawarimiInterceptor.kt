package io.github.novr.kawarimi.okhttp

import io.github.novr.kawarimi.core.HttpMethod
import io.github.novr.kawarimi.core.KawarimiRequest
import io.github.novr.kawarimi.core.MockFailureMode
import io.github.novr.kawarimi.core.RuleStore
import io.github.novr.kawarimi.okhttp.internal.SyntheticResponseFactory
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response

public class KawarimiInterceptor(
    private val store: RuleStore,
    private val onMatched: ((MatchEvent) -> Unit)? = null,
    private val onHookError: ((Exception) -> Unit)? = null,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.header("Upgrade")?.equals("websocket", ignoreCase = true) == true) {
            return proceedUnmatched(chain, request)
        }
        val method = HttpMethod.parseOrNull(request.method) ?: return proceedUnmatched(chain, request)

        val kawarimiRequest =
            KawarimiRequest(
                method = method,
                encodedPath = request.url.encodedPath,
                query = request.url.queryParameterNames.associateWith { name ->
                    request.url.queryParameterValues(name)
                },
                headers =
                    buildMap {
                        request.headers.names().forEach { name ->
                            put(name.lowercase(), request.headers.values(name))
                        }
                    },
                host = request.url.host,
            )

        val match = store.match(kawarimiRequest) ?: return proceedUnmatched(chain, request)
        val stub = match.rule.response
        val event =
            MatchEvent(
                ruleId = match.rule.id,
                snapshotVersion = match.snapshotVersion,
                method = method,
                encodedPath = kawarimiRequest.encodedPath,
                statusCode = stub.statusCode,
                failureMode = stub.failureMode,
            )
        when (stub.failureMode) {
            MockFailureMode.HANG -> {
                dispatchMatched(event)
                hangUntilCanceled(chain)
            }
            MockFailureMode.CONNECTION_CLOSE -> {
                dispatchMatched(event)
                throw IOException("Connection closed by Kawarimi rule ${match.rule.id}")
            }
            null -> Unit
        }
        if (stub.delayMillis > 0) {
            waitWithCancellation(chain, stub.delayMillis)
        }

        val response = SyntheticResponseFactory.create(request, stub)
        dispatchMatched(event)
        return response
    }

    // Scenario headers are kept because KawarimiServerInterceptor reads them further down the chain.
    private fun proceedUnmatched(chain: Interceptor.Chain, request: Request): Response {
        if (request.header(KawarimiHeaders.EXAMPLE_ID) == null) return chain.proceed(request)
        return chain.proceed(request.newBuilder().removeHeader(KawarimiHeaders.EXAMPLE_ID).build())
    }

    private fun hangUntilCanceled(chain: Interceptor.Chain): Nothing {
        while (true) waitWithCancellation(chain, HANG_CHUNK_MILLIS)
    }

    // Call.cancel() does not interrupt the thread, so cancellation is polled.
    private fun waitWithCancellation(chain: Interceptor.Chain, delayMillis: Long) {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(delayMillis)
        while (true) {
            if (chain.call().isCanceled()) throw IOException("Canceled")
            val remaining = deadline - System.nanoTime()
            if (remaining <= 0) return
            try {
                TimeUnit.NANOSECONDS.sleep(minOf(remaining, POLL_INTERVAL_NANOS))
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                throw InterruptedIOException("Interrupted during Kawarimi delay or hang")
            }
        }
    }

    private fun dispatchMatched(event: MatchEvent) {
        if (onMatched == null) return
        try {
            onMatched.invoke(event)
        } catch (e: Exception) {
            try {
                onHookError?.invoke(e)
            } catch (_: Exception) {
                // Isolated: hook errors must not affect the response.
            }
        }
    }

    private companion object {
        val POLL_INTERVAL_NANOS: Long = TimeUnit.MILLISECONDS.toNanos(50)
        val HANG_CHUNK_MILLIS: Long = TimeUnit.MINUTES.toMillis(1)
    }
}
