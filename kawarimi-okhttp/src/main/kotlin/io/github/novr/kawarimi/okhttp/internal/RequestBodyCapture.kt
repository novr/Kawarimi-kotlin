package io.github.novr.kawarimi.okhttp.internal

import java.io.IOException
import java.nio.CharBuffer
import okhttp3.MediaType
import okhttp3.RequestBody
import okio.Buffer
import okio.BufferedSink
import okio.ForwardingSink
import okio.Sink
import okio.blackholeSink
import okio.buffer

/** Keeps the start of a request body, up to [MAX_BYTES]. */
internal class RequestBodyCapture {
    private val prefix = Buffer()
    private var truncated = false
    private var complete = false

    /** Reads [body] for a request that is not passed on. */
    fun read(body: RequestBody) {
        // The app writes a duplex body only after writeTo returns.
        if (body.isDuplex()) return
        try {
            writeObserved(body, blackholeSink(), stopWhenFull = true)
        } catch (_: CaptureFullException) {
            // The prefix is all that is recorded.
        } catch (_: Exception) {
            // Recording must not change how the request is answered.
            restart()
        }
    }

    /** Returns a body that sends the same bytes and captures them as they are written. */
    fun observe(body: RequestBody): RequestBody =
        if (body.isDuplex()) {
            body
        } else {
            object : RequestBody() {
                override fun contentType(): MediaType? = body.contentType()

                override fun contentLength(): Long = body.contentLength()

                override fun isOneShot(): Boolean = body.isOneShot()

                override fun writeTo(sink: BufferedSink) = writeObserved(body, sink, stopWhenFull = false)
            }
        }

    @Synchronized
    fun text(): String? {
        val bytes = prefix.snapshot().asByteBuffer()
        val chars = CharBuffer.allocate(bytes.remaining())
        // Unless this is the end of the body, a character cut off at the end is dropped rather than an error.
        val result = Charsets.UTF_8.newDecoder().decode(bytes, chars, complete)
        if (result.isError) return null
        // Not flip(): its Java 9 signature is missing on old Android versions.
        return chars.array().concatToString(0, chars.position()).ifEmpty { null }
    }

    // OkHttp may write a body again to retry, so each pass replaces the previous one.
    private fun writeObserved(body: RequestBody, sink: Sink, stopWhenFull: Boolean) {
        restart()
        val observed =
            object : ForwardingSink(sink) {
                override fun write(source: Buffer, byteCount: Long) {
                    val fits = capture(source, byteCount)
                    if (!fits && stopWhenFull) throw CaptureFullException()
                    super.write(source, byteCount)
                }
            }.buffer()
        body.writeTo(observed)
        // Some bodies, such as gzip wrappers, close the sink. Not flush: it would also flush the connection.
        if (observed.isOpen) observed.emit()
        markComplete()
    }

    @Synchronized
    private fun restart() {
        prefix.clear()
        complete = false
        truncated = false
    }

    @Synchronized
    private fun capture(source: Buffer, byteCount: Long): Boolean {
        val copied = minOf(byteCount, MAX_BYTES - prefix.size)
        source.copyTo(prefix, 0, copied)
        if (copied < byteCount) truncated = true
        return !truncated
    }

    @Synchronized
    private fun markComplete() {
        complete = !truncated
    }

    private class CaptureFullException : IOException()

    internal companion object {
        const val MAX_BYTES: Long = 1_048_576
    }
}
