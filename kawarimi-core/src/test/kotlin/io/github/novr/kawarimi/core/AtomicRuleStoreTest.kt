package io.github.novr.kawarimi.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class AtomicRuleStoreTest {
  @Test
  fun replaceIncrementsVersion() {
    val store = AtomicRuleStore()
    assertEquals(1, store.currentSnapshot().version)
    val v1 = store.replace(listOf(rule("a")))
    val v2 = store.clear()
    assertEquals(2, v1.version)
    assertEquals(3, v2.version)
    assertEquals(0, store.currentSnapshot().rules.size)
  }

  @Test
  fun invalidReplaceKeepsPreviousSnapshot() {
    val store = AtomicRuleStore(listOf(rule("ok")))
    assertThrows(IllegalArgumentException::class.java) {
      store.replace(listOf(rule("bad", status = 600)))
    }
    assertEquals(1, store.currentSnapshot().rules.size)
    assertEquals("ok", store.currentSnapshot().rules.single().id)
  }

  @Test
  fun concurrentUpdatesDoNotLoseWrites() {
    val store = AtomicRuleStore()
    val pool = Executors.newFixedThreadPool(8)
    val marker = AtomicInteger()
    repeat(100) { index ->
      pool.submit {
        store.update { rules ->
          rules +
            rule("r$index").copy(
              response =
                StubResponse.json(
                  body = """{"g":${marker.incrementAndGet()}}""",
                ),
            )
        }
      }
    }
    pool.shutdown()
    check(pool.awaitTermination(30, TimeUnit.SECONDS))
    assertEquals(100, store.currentSnapshot().rules.size)
  }

  @Test
  fun instancesAreIndependent() {
    val a = AtomicRuleStore(listOf(rule("a")))
    val b = AtomicRuleStore()
    assertEquals(1, a.currentSnapshot().rules.size)
    assertEquals(0, b.currentSnapshot().rules.size)
  }

  private fun rule(id: String, status: Int = 200) =
    OverrideRule(
      id = id,
      matcher = RequestMatcher(HttpMethod.GET, PathMatcher.Exact("/api")),
      response = if (status == 204) StubResponse.empty() else StubResponse.json("{}", statusCode = status),
    )
}