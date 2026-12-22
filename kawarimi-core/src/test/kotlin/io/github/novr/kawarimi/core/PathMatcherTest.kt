package io.github.novr.kawarimi.core

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PathMatcherTest {
    @Test
    fun exactRejectsTrailingSlashMismatch() {
        assertTrue(PathMatcher.Exact("/api").matches("/api"))
        assertFalse(PathMatcher.Exact("/api").matches("/api/"))
    }

    @Test
    fun exactTreatsPercentEncodingHexCaseAsEqual() {
        assertTrue(PathMatcher.Exact("/a%2fb").matches("/a%2Fb"))
        assertTrue(PathMatcher.Exact("/a%2Fb").matches("/a%2Fb".replace("%2F", "%2f")))
    }

    @Test
    fun templateMatchesParams() {
        val matcher = PathMatcher.Template("/v1/users/{userId}/items/{itemId}")
        assertTrue(matcher.matches("/v1/users/42/items/7"))
        assertFalse(matcher.matches("/v1/users//items/7"))
    }

    @Test
    fun prefixRespectsSegmentBoundary() {
        assertFalse(PathMatcher.Prefix("/v1/user").matches("/v1/users"))
        assertTrue(PathMatcher.Prefix("/v1/user").matches("/v1/user/profile"))
    }
}