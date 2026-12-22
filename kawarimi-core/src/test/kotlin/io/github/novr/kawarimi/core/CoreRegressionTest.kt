package io.github.novr.kawarimi.core

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CoreRegressionTest {
    @Test
    fun templateDistinguishesTrailingAndDuplicateSlashes() {
        val matcher = PathMatcher.Template("/users/{id}")
        assertTrue(matcher.matches("/users/a%20b"))
        assertFalse(matcher.matches("/users/1/"))
        assertFalse(matcher.matches("//users/1"))
        assertFalse(matcher.matches("/users/"))
    }

    @Test
    fun invalidTemplatesAreReportedByValidator() {
        listOf("/a/{}", "/a/{x}/{x}", "/a/{x", "/a/b{x}", "/a/{x}.json").forEach { pattern ->
            val issues = RuleValidator.validate(listOf(rule(PathMatcher.Template(pattern))))
            assertTrue(issues.any { it.code == "INVALID_TEMPLATE" }, pattern)
        }
        val noSlash = RuleValidator.validate(listOf(rule(PathMatcher.Template("a/{x}"))))
        assertTrue(noSlash.any { it.code == "INVALID_PATH" })
    }

    @Test
    fun headerValuesAreCaseSensitive() {
        val matcher = RequestMatcher(HttpMethod.GET, PathMatcher.Exact("/a"), headers = mapOf("X-Token" to "Abc"))
        val store = AtomicRuleStore(listOf(OverrideRule("r", matcher, StubResponse.empty())))
        fun request(value: String) =
            KawarimiRequest(HttpMethod.GET, "/a", headers = mapOf("x-token" to listOf(value)))
        assertNotNull(store.match(request("Abc")))
        assertNull(store.match(request("aBC")))
    }

    @Test
    fun headersThatOkHttpWouldRejectAreInvalid() {
        listOf(
            StubResponse(200, headers = mapOf("X-A" to "line\nbreak")),
            StubResponse(200, headers = mapOf("X-A" to "日本語")),
            StubResponse(200, headers = mapOf("bad name" to "v")),
            StubResponse(200, headers = mapOf("" to "v")),
            StubResponse(200, contentType = "text/plain\n"),
        ).forEach { response ->
            val issues = RuleValidator.validate(listOf(rule(PathMatcher.Exact("/a"), response)))
            assertTrue(issues.any { it.code == "INVALID_RESPONSE_HEADER" }, response.headers.toString())
        }
    }

    @Test
    fun contentTypeHeaderWithoutFieldIsRejected() {
        val response = StubResponse(200, headers = mapOf("content-type" to "text/plain"))
        val issues = RuleValidator.validate(listOf(rule(PathMatcher.Exact("/a"), response)))
        assertTrue(issues.any { it.code == "CONTENT_TYPE_MISMATCH" })
    }

    @Test
    fun rejectedUpdatesDoNotConsumeVersions() {
        val store = AtomicRuleStore()
        assertThrows(IllegalArgumentException::class.java) {
            store.replace(listOf(rule(PathMatcher.Exact("no-slash"))))
        }
        assertEquals(2, store.clear().version)
    }

    @Test
    fun versionEqualsNumberOfConcurrentCommits() {
        val store = AtomicRuleStore()
        val pool = Executors.newFixedThreadPool(8)
        val tasks =
            (0 until 2_000).map { index ->
                pool.submit {
                    if (index % 2 == 0) store.replace(emptyList()) else store.update { it }
                }
            }
        var last = 0L
        while (tasks.any { !it.isDone }) {
            val version = store.currentSnapshot().version
            assertTrue(version >= last, "version went back from $last to $version")
            last = version
        }
        tasks.forEach { it.get(10, TimeUnit.SECONDS) }
        pool.shutdown()
        assertEquals(2_001, store.currentSnapshot().version)
    }

    @Test
    fun readersNeverObserveMixedGenerations() {
        fun generation(n: Int) =
            (0 until 5).map { rule(PathMatcher.Exact("/a"), StubResponse.empty()).copy(id = "$n-$it", priority = n) }
        val store = AtomicRuleStore(generation(0))
        val writer = Thread { (1..500).forEach { store.replace(generation(it)) } }
        writer.start()
        while (writer.isAlive) {
            assertEquals(1, store.currentSnapshot().rules.map { it.priority }.distinct().size)
        }
    }

    @Test
    fun extensionsFollowContract() {
        val store = AtomicRuleStore(listOf(rule(PathMatcher.Exact("/a"))))
        store.replace(store.currentSnapshot().rules, "s")
        assertEquals("s", store.setRuleEnabled("r", false).scenarioName)
        assertFalse(store.currentSnapshot().rules.single().enabled)
        assertThrows(IllegalArgumentException::class.java) { store.setRuleEnabled("unknown", true) }
        assertEquals(1, store.removeRule("unknown").rules.size)
        assertEquals(2, store.upsertRule(rule(PathMatcher.Exact("/b")).copy(id = "b")).rules.size)
        assertNull(store.clear().scenarioName)
    }

    private fun rule(path: PathMatcher, response: StubResponse = StubResponse.empty()) =
        OverrideRule("r", RequestMatcher(HttpMethod.GET, path), response)
}
