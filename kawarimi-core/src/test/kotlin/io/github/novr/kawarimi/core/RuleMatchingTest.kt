package io.github.novr.kawarimi.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class RuleMatchingTest {
  @Test
  fun skipsDisabledRules() {
    val store =
      AtomicRuleStore(
        listOf(
          rule("a", enabled = false, priority = 100),
          rule("b", enabled = true, priority = 0),
        ),
      )
    val match = store.match(request())
    assertEquals("b", match?.rule?.id)
  }

  @Test
  fun priorityAndRegistrationOrder() {
    val store =
      AtomicRuleStore(
        listOf(
          rule("low", priority = 0),
          rule("high", priority = 10),
          rule("tie-second", priority = 5),
          rule("tie-first", priority = 5),
        ),
      )
    assertEquals("high", store.match(request())?.rule?.id)
    store.replace(listOf(rule("tie-first", priority = 5), rule("tie-second", priority = 5)))
    assertEquals("tie-first", store.match(request())?.rule?.id)
  }

  @Test
  fun queryFlagAndHeaderCaseInsensitive() {
    val store =
      AtomicRuleStore(
        listOf(
          OverrideRule(
            id = "flag",
            matcher =
              RequestMatcher(
                method = HttpMethod.GET,
                path = PathMatcher.Exact("/api"),
                query = mapOf("flag" to null, "q" to "x"),
                headers = mapOf("Authorization" to "secret"),
              ),
            response = StubResponse.json("{}"),
          ),
        ),
      )
    val match =
      store.match(
        KawarimiRequest(
          method = HttpMethod.GET,
          encodedPath = "/api",
          query = mapOf("flag" to listOf(null), "q" to listOf("x")),
          headers = mapOf("authorization" to listOf("secret")),
        ),
      )
    assertEquals("flag", match?.rule?.id)
  }

  @Test
  fun returnsNullWhenUnmatched() {
    assertNull(AtomicRuleStore().match(request()))
  }

  private fun rule(id: String, enabled: Boolean = true, priority: Int = 0) =
    OverrideRule(
      id = id,
      matcher = RequestMatcher(HttpMethod.GET, PathMatcher.Exact("/api")),
      response = StubResponse.json("{}"),
      enabled = enabled,
      priority = priority,
    )

  private fun request() =
    KawarimiRequest(method = HttpMethod.GET, encodedPath = "/api")
}