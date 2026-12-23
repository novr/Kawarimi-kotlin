package io.github.novr.kawarimi.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class HttpMethodTest {
    @Test
    fun parseOrNullAcceptsLowerCase() {
        assertEquals(HttpMethod.GET, HttpMethod.parseOrNull("get"))
    }

    @Test
    fun parseOrNullReturnsNullForUnknown() {
        assertNull(HttpMethod.parseOrNull("PROPFIND"))
    }
}