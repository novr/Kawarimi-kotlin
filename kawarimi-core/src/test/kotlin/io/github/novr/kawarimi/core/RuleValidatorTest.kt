package io.github.novr.kawarimi.core

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RuleValidatorTest {
  @Test
  fun rejectsInvalidStatusAndDelayBoundaries() {
    assertHasError(rule(status = 199))
    assertHasError(rule(status = 600))
    assertNoError(rule(status = 200))
    assertNoError(rule(status = 599))
    assertHasError(rule(delayMillis = -1))
    assertNoError(rule(delayMillis = 0))
    assertNoError(rule(delayMillis = 30_000))
    assertHasError(rule(delayMillis = 30_001))
  }

  @Test
  fun rejectsBodyOnBodyLessStatusAndMissingContentType() {
    assertHasError(
      OverrideRule(
        id = "x",
        matcher = RequestMatcher(HttpMethod.GET, PathMatcher.Exact("/a")),
        response = StubResponse(statusCode = 204, body = "x".toByteArray()),
      ),
    )
    assertHasError(
      OverrideRule(
        id = "x",
        matcher = RequestMatcher(HttpMethod.GET, PathMatcher.Exact("/a")),
        response = StubResponse(statusCode = 200, body = "x".toByteArray(), contentType = null),
      ),
    )
  }

  @Test
  fun rejectsDuplicateIdsAndForbiddenHeaders() {
    val issues =
      RuleValidator.validate(
        listOf(
          rule("dup"),
          rule("dup"),
          OverrideRule(
            id = "hdr",
            matcher = RequestMatcher(HttpMethod.GET, PathMatcher.Exact("/a")),
            response =
              StubResponse(
                statusCode = 200,
                body = "{}".toByteArray(),
                contentType = "application/json",
                headers = mapOf("X-Kawarimi-Override" to "false"),
              ),
          ),
        ),
      )
    assertTrue(issues.any { it.code == "DUPLICATE_RULE_ID" })
    assertTrue(issues.any { it.code == "FORBIDDEN_RESPONSE_HEADER" })
  }

  @Test
  fun rejectsHostsThatNeverMatch() {
    listOf("", " ", "https://a.example", "a.example/api", "a.example:8080", "[::1]").forEach { assertHasError(hostRule(it)) }
    listOf(null, "a.example", "A.Example", "127.0.0.1", "::1").forEach { assertNoError(hostRule(it)) }
  }

  private fun hostRule(host: String?) =
    OverrideRule("h", RequestMatcher(HttpMethod.GET, PathMatcher.Exact("/a"), host = host), StubResponse.json("{}"))

  private fun rule(id: String = "r", status: Int = 200, delayMillis: Long = 0) =
    OverrideRule(
      id = id,
      matcher = RequestMatcher(HttpMethod.GET, PathMatcher.Exact("/api")),
      response = StubResponse.json("{}", statusCode = status, delayMillis = delayMillis),
    )

  private fun assertHasError(rule: OverrideRule) {
    assertFalse(RuleValidator.validate(listOf(rule)).none { it.severity == Severity.ERROR })
  }

  private fun assertNoError(rule: OverrideRule) {
    assertTrue(RuleValidator.validate(listOf(rule)).none { it.severity == Severity.ERROR })
  }
}