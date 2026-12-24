package io.github.novr.kawarimi.okhttp.internal

import io.github.novr.kawarimi.core.StubResponse
import io.github.novr.kawarimi.okhttp.KawarimiHeaders
import io.github.novr.kawarimi.okhttp.KawarimiScenarioHeaders
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

internal object SyntheticResponseFactory {
    fun create(request: Request, stub: StubResponse, nextKawarimiId: String? = null): Response {
        val mediaType = stub.contentType?.toMediaTypeOrNull()
        val builder =
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(stub.statusCode)
                .message(defaultMessage(stub.statusCode))
                .body(stub.bodyBytes().toResponseBody(mediaType))
                .header(KawarimiHeaders.OVERRIDE_NAME, KawarimiHeaders.OVERRIDE_VALUE)
        stub.contentType?.let { type ->
            builder.header("Content-Type", type)
        }
        stub.headers.forEach { (name, value) ->
            if (!name.equals("Content-Type", ignoreCase = true)) {
                builder.header(name, value)
            }
        }
        nextKawarimiId?.let { builder.header(KawarimiScenarioHeaders.NEXT_KAWARIMI_ID, it) }
        return builder.build()
    }

    private fun defaultMessage(code: Int): String =
        when (code) {
            200 -> "OK"
            204 -> "No Content"
            304 -> "Not Modified"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            403 -> "Forbidden"
            404 -> "Not Found"
            500 -> "Internal Server Error"
            else -> ""
        }
}