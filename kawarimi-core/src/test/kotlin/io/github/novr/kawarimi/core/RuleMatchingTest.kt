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

  @Test
  fun hostMatchingIsCaseInsensitiveAndOptional() {
    val hostRule =
      OverrideRule(
        id = "api-host",
        matcher = RequestMatcher(HttpMethod.GET, PathMatcher.Exact("/api"), host = "API.Example.com"),
        response = StubResponse.json("""{"host":"api"}"""),
      )
    val anyHostRule = rule("any-host")
    val store = AtomicRuleStore(listOf(anyHostRule, hostRule))

    assertEquals("api-host", store.match(KawarimiRequest(HttpMethod.GET, "/api", host = "api.example.com"))?.rule?.id)
    assertEquals("any-host", store.match(KawarimiRequest(HttpMethod.GET, "/api", host = "other.example.com"))?.rule?.id)
    assertEquals("any-host", store.match(KawarimiRequest(HttpMethod.GET, "/api"))?.rule?.id)

    store.replace(listOf(hostRule))
    assertNull(store.match(KawarimiRequest(HttpMethod.GET, "/api", host = "other.example.com")))
    assertNull(store.match(KawarimiRequest(HttpMethod.GET, "/api")))
  }

  @Test
  fun moreSpecificPathWinsAtSamePriority() {
    val template =
      OverrideRule(
        id = "template",
        matcher = RequestMatcher(HttpMethod.GET, PathMatcher.Template("/items/{id}")),
        response = StubResponse.json("{}"),
      )
    val exact =
      OverrideRule(
        id = "exact",
        matcher = RequestMatcher(HttpMethod.GET, PathMatcher.Exact("/items/me")),
        response = StubResponse.json("{}"),
      )
    val store = AtomicRuleStore(listOf(template))
    store.upsertRule(exact)

    assertEquals("exact", store.match(KawarimiRequest(HttpMethod.GET, "/items/me"))?.rule?.id)
    assertEquals("template", store.match(KawarimiRequest(HttpMethod.GET, "/items/42"))?.rule?.id)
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