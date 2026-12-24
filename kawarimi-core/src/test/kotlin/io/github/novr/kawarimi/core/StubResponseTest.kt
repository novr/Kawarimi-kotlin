package io.github.novr.kawarimi.core

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class StubResponseTest {
    @Test
    fun bodyBytesAreDefensivelyCopied() {
        val input = "hello".toByteArray()
        val response = StubResponse(statusCode = 200, body = input)
        input[0] = 'X'.code.toByte()
        assertArrayEquals("hello".toByteArray(), response.bodyBytes())
        val returned = response.bodyBytes()
        returned[0] = 'Y'.code.toByte()
        assertArrayEquals("hello".toByteArray(), response.bodyBytes())
    }

    @Test
    fun equalsUsesContentNotReference() {
        val a = StubResponse(statusCode = 200, body = "a".toByteArray())
        val b = StubResponse(statusCode = 200, body = "a".toByteArray())
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
    }

    @Test
    fun failureModeIsOptionalAndPartOfEquality() {
        val hang = StubResponse.json("{}", failureMode = MockFailureMode.HANG)
        assertNull(StubResponse.json("{}").failureMode)
        assertEquals(MockFailureMode.HANG, hang.failureMode)
        assertEquals(hang, StubResponse.json("{}", failureMode = MockFailureMode.HANG))
        assertNotEquals(hang, StubResponse.json("{}"))
        assertNotEquals(hang, StubResponse.json("{}", failureMode = MockFailureMode.CONNECTION_CLOSE))
        assertEquals(MockFailureMode.CONNECTION_CLOSE, StubResponse.empty(failureMode = MockFailureMode.CONNECTION_CLOSE).failureMode)
    }
}
