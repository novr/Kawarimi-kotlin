package io.github.novr.kawarimi.henge

import io.github.novr.kawarimi.core.AtomicRuleStore
import io.github.novr.kawarimi.core.HttpMethod
import io.github.novr.kawarimi.core.MockFailureMode
import io.github.novr.kawarimi.core.OperationDefinition
import io.github.novr.kawarimi.core.OperationMock
import io.github.novr.kawarimi.core.OverrideRule
import io.github.novr.kawarimi.core.PathMatcher
import io.github.novr.kawarimi.core.RequestMatcher
import io.github.novr.kawarimi.core.ResponseOption
import io.github.novr.kawarimi.core.StubResponse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HengeControllerTest {
    private val definition = OperationDefinition("getGreeting", HttpMethod.GET, "/api/greet", setOf("200"))
    private val options = listOf(ResponseOption("200", 200, "success"), ResponseOption("200", 200, "empty"))
    private val mock =
        OperationMock(definition, options) { option, host ->
            val body =
                when (option.example) {
                    "success" -> """{"message":"hi"}"""
                    "empty" -> "[]"
                    else -> ""
                }
            OverrideRule(
                id = if (host == null) "getGreeting" else "getGreeting@$host",
                matcher = RequestMatcher(HttpMethod.GET, PathMatcher.Exact("/api/greet"), host = host),
                response = StubResponse(option.statusCode, body.toByteArray(), "application/json"),
            )
        }

    @Test
    fun enablesFirstOptionAndSelectsExample() {
        val store = AtomicRuleStore()
        val controller = HengeController(store, listOf(mock), emptyList())
        controller.setEnabled("getGreeting", true)
        assertTrue(controller.operations().single().enabled)
        controller.selectOption("getGreeting", options[1])
        val state = controller.operations().single()
        assertEquals("empty", state.selectedOption?.example)
    }

    @Test
    fun resetRestoresBaseline() {
        val baseline =
            listOf(
                OverrideRule(
                    "getGreeting",
                    RequestMatcher(HttpMethod.GET, PathMatcher.Exact("/api/greet")),
                    StubResponse(200, """{"message":"base"}""".toByteArray(), "application/json"),
                ),
            )
        val store = AtomicRuleStore(baseline)
        val controller = HengeController(store, listOf(mock), baseline)
        controller.selectOption("getGreeting", options[0])
        controller.reset()
        assertEquals("""{"message":"base"}""", String(store.currentSnapshot().rules.single().response.bodyBytes()))
    }

    @Test
    fun togglingKeepsFailureModeAndSelectingAnotherResponseClearsIt() {
        val hanging =
            OverrideRule(
                "getGreeting",
                RequestMatcher(HttpMethod.GET, PathMatcher.Exact("/api/greet")),
                StubResponse(200, "[]".toByteArray(), "application/json", delayMillis = 100, failureMode = MockFailureMode.HANG),
            )
        val store = AtomicRuleStore(listOf(hanging))
        val controller = HengeController(store, listOf(mock), listOf(hanging))

        controller.setEnabled("getGreeting", false)
        controller.setEnabled("getGreeting", true)
        assertEquals(hanging, store.currentSnapshot().rules.single())

        controller.selectOption("getGreeting", options[0])
        val selected = store.currentSnapshot().rules.single().response
        assertNull(selected.failureMode)
        assertEquals(100, selected.delayMillis)
    }

    @Test
    fun selectingKeepsFailureModeOfTheOption() {
        val failing =
            OperationMock(definition, options) { option, host ->
                val rule = mock.createRule(option, host)
                rule.copy(response = StubResponse(option.statusCode, failureMode = MockFailureMode.CONNECTION_CLOSE))
            }
        val store = AtomicRuleStore()
        HengeController(store, listOf(failing), emptyList()).selectOption("getGreeting", options[1])
        assertEquals(MockFailureMode.CONNECTION_CLOSE, store.currentSnapshot().rules.single().response.failureMode)
    }

    @Test
    fun notifiesOnceAfterEachWrite() {
        val extra =
            OverrideRule(
                "extra",
                RequestMatcher(HttpMethod.GET, PathMatcher.Exact("/api/extra")),
                StubResponse(204),
            )
        val store = AtomicRuleStore(listOf(extra))
        val notifiedVersions = mutableListOf<Long>()
        val controller = notifyingController(store, listOf(extra)) { notifiedVersions += store.currentSnapshot().version }

        controller.setEnabled("getGreeting", true)
        controller.setEnabled("getGreeting", false)
        controller.selectOption("getGreeting", options[1])
        controller.setExtraEnabled("extra", false)
        controller.reset()

        assertEquals(listOf(2L, 3L, 4L, 5L, 6L), notifiedVersions)
        assertEquals(listOf(extra), store.currentSnapshot().rules)
    }

    @Test
    fun doesNotNotifyWithoutAWrite() {
        var notifications = 0
        val controller = notifyingController(AtomicRuleStore()) { notifications++ }

        controller.setEnabled("getGreeting", false)
        controller.setEnabled("unknown", true)
        controller.setExtraEnabled("unknown", true)

        assertEquals(0, notifications)
    }

    @Test
    fun doesNotNotifyWhenAWriteFails() {
        val duplicate =
            OverrideRule(
                "duplicate",
                RequestMatcher(HttpMethod.GET, PathMatcher.Exact("/api/greet")),
                StubResponse(200),
            )
        var notifications = 0
        val controller = notifyingController(AtomicRuleStore(), listOf(duplicate, duplicate)) { notifications++ }

        assertThrows(IllegalArgumentException::class.java) { controller.reset() }
        assertEquals(0, notifications)
    }

    private fun notifyingController(
        store: AtomicRuleStore,
        resetRules: List<OverrideRule> = emptyList(),
        onChanged: () -> Unit,
    ) = HengeController(NotifyingRuleStore(store, onChanged), listOf(mock), resetRules)
}
