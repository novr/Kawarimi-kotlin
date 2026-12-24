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

  @Test
  fun exampleIdNarrowsBeforePriority() {
    val store =
      AtomicRuleStore(
        listOf(
          itemsRule("default", exampleId = null, priority = 10),
          itemsRule("empty", exampleId = " empty "),
          itemsRule("empty-later", exampleId = "empty"),
          itemsRule("disabled", exampleId = "off").copy(enabled = false),
          itemsRule("blank", exampleId = " ", priority = 20),
        ),
      )
    fun matched(vararg header: String) =
      store.match(KawarimiRequest(HttpMethod.GET, "/v1/items", headers = mapOf("X-Kawarimi-Example-Id" to header.toList())))?.rule?.id

    assertEquals("empty", matched("empty"))
    assertEquals("empty", matched("  empty "))
    assertEquals("blank", matched("__default"))
    listOf(" ", "EMPTY", "off", "unknown").forEach { assertEquals("blank", matched(it), it) }
    assertEquals("blank", matched("empty", "other"))
    assertEquals("blank", store.match(KawarimiRequest(HttpMethod.GET, "/v1/items"))?.rule?.id)
  }

  @Test
  fun exampleIdConsidersOnlyRulesMatchingTheRequest() {
    val exact = itemsRule("exact", path = PathMatcher.Exact("/v1/items/me"))
    val template = itemsRule("template", exampleId = "empty", path = PathMatcher.Template("/v1/items/{id}"))
    val otherPath = itemsRule("other", exampleId = "other", path = PathMatcher.Exact("/v1/pets"))
    val store = AtomicRuleStore(listOf(exact, template, otherPath))
    fun matched(exampleId: String) =
      store.match(KawarimiRequest(HttpMethod.GET, "/v1/items/me", headers = mapOf("x-kawarimi-example-id" to listOf(exampleId))))?.rule?.id

    assertEquals("template", matched("empty"))
    assertEquals("exact", matched("other"))
  }

  private fun itemsRule(
    id: String,
    exampleId: String? = null,
    priority: Int = 0,
    path: PathMatcher = PathMatcher.Exact("/v1/items"),
  ) = OverrideRule(id, RequestMatcher(HttpMethod.GET, path), StubResponse.json("{}"), priority = priority, exampleId = exampleId)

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