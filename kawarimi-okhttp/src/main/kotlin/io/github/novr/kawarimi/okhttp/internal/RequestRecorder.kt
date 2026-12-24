package io.github.novr.kawarimi.okhttp.internal

import io.github.novr.kawarimi.core.KawarimiRequestHistoryStore
import io.github.novr.kawarimi.core.RecordedProxyAction
import io.github.novr.kawarimi.core.RecordedQueryItem
import io.github.novr.kawarimi.core.RecordedRequest
import io.github.novr.kawarimi.core.StubResponse
import java.util.UUID
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response

/** Records one request as it was received, before Kawarimi headers are removed. */
internal class RequestRecorder private constructor(
    private val store: KawarimiRequestHistoryStore,
    private val request: Request,
) {
    private val receivedAtMillis = System.currentTimeMillis()

    /** @param stub null if a handler did not return a valid response */
    fun recordMock(ruleId: String?, stub: StubResponse?) {
        record(RecordedProxyAction.MOCK, ruleId, stub?.takeIf { it.failureMode == null }?.statusCode, readBody())
    }

    fun recordUnmatched() {
        record(RecordedProxyAction.UNMATCHED, ruleId = null, statusCode = null, body = readBody())
    }

    fun proceed(chain: Interceptor.Chain, outgoing: Request): Response {
        val capture = RequestBodyCapture()
        val body = outgoing.body
        val observed =
            if (body == null) {
                outgoing
            } else {
                outgoing.newBuilder().method(outgoing.method, capture.observe(body)).build()
            }
        var statusCode: Int? = null
        try {
            return chain.proceed(observed).also { statusCode = it.code }
        } finally {
            record(RecordedProxyAction.PASSTHROUGH, ruleId = null, statusCode = statusCode, body = capture.text())
        }
    }

    private fun readBody(): String? = request.body?.let { body -> RequestBodyCapture().apply { read(body) }.text() }

    private fun record(action: RecordedProxyAction, ruleId: String?, statusCode: Int?, body: String?) {
        val url = request.url
        store.record(
            RecordedRequest(
                id = UUID.randomUUID(),
                timestampMillis = receivedAtMillis,
                method = request.method,
                host = url.host,
                path = url.encodedPath,
                queryItems =
                    (0 until url.querySize)
                        .map { RecordedQueryItem(url.queryParameterName(it), url.queryParameterValue(it)) }
                        // OkHttp reports an empty item for "?" and "&&".
                        .filterNot { it.name.isEmpty() && it.value == null },
                headers = request.headers.associate { (name, value) -> name.lowercase() to value },
                body = body,
                matchedRuleId = ruleId,
                action = action,
                responseStatusCode = statusCode,
            ),
        )
    }

    companion object {
        /** Returns null for the admin API of a KawarimiServer, which is not app traffic. */
        fun create(store: KawarimiRequestHistoryStore, request: Request): RequestRecorder? =
            if (ADMIN_PATH_SEGMENT in request.url.pathSegments) null else RequestRecorder(store, request)
    }
}
