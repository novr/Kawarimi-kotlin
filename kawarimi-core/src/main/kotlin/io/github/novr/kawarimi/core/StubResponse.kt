package io.github.novr.kawarimi.core

public class StubResponse(
    public val statusCode: Int,
    body: ByteArray = ByteArray(0),
    public val contentType: String? = null,
    headers: Map<String, String> = emptyMap(),
    public val delayMillis: Long = 0L,
    public val failureMode: MockFailureMode? = null,
) {
    private val bodyInternal: ByteArray = body.copyOf()
    public val headers: Map<String, String> = headers.toMap()

    public fun bodyBytes(): ByteArray = bodyInternal.copyOf()

    internal fun hasBody(): Boolean = bodyInternal.isNotEmpty()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is StubResponse) return false
        return statusCode == other.statusCode &&
            bodyInternal.contentEquals(other.bodyInternal) &&
            contentType == other.contentType &&
            headers == other.headers &&
            delayMillis == other.delayMillis &&
            failureMode == other.failureMode
    }

    override fun hashCode(): Int {
        var result = statusCode
        result = 31 * result + bodyInternal.contentHashCode()
        result = 31 * result + (contentType?.hashCode() ?: 0)
        result = 31 * result + headers.hashCode()
        result = 31 * result + delayMillis.hashCode()
        result = 31 * result + (failureMode?.hashCode() ?: 0)
        return result
    }

    public companion object {
        public fun json(
            body: String,
            statusCode: Int = 200,
            delayMillis: Long = 0L,
            failureMode: MockFailureMode? = null,
        ): StubResponse =
            StubResponse(
                statusCode = statusCode,
                body = body.toByteArray(Charsets.UTF_8),
                contentType = "application/json; charset=utf-8",
                delayMillis = delayMillis,
                failureMode = failureMode,
            )

        public fun empty(
            statusCode: Int = 204,
            delayMillis: Long = 0L,
            failureMode: MockFailureMode? = null,
        ): StubResponse = StubResponse(statusCode = statusCode, delayMillis = delayMillis, failureMode = failureMode)
    }
}