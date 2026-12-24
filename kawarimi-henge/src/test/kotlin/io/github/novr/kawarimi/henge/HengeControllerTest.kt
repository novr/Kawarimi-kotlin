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
import org.junit.jupiter.api.Assertions.assertArrayEquals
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

    @Test
    fun savingAResponseKeepsEverythingElse() {
        val rule =
            OverrideRule(
                "items-error",
                RequestMatcher(HttpMethod.GET, PathMatcher.Exact("/v1/items")),
                StubResponse(200, "[]".toByteArray(), "application/problem+json", mapOf("X-Page" to "1")),
                enabled = false,
                priority = 3,
                exampleId = "error",
            )
        val store = AtomicRuleStore(listOf(rule))
        val controller = HengeController(store, emptyList(), emptyList())

        val errors = controller.saveResponse(rule, 503, """{"message":"down"}""", 250, MockFailureMode.HANG)

        assertTrue(errors.isEmpty())
        val response =
            StubResponse(
                503,
                """{"message":"down"}""".toByteArray(),
                "application/problem+json",
                mapOf("X-Page" to "1"),
                delayMillis = 250,
                failureMode = MockFailureMode.HANG,
            )
        assertEquals(rule.copy(response = response), store.currentSnapshot().rules.single())

        controller.saveResponse(controller.rule("items-error")!!, 503, """{"message":"down"}""", 250, null)
        assertNull(store.currentSnapshot().rules.single().response.failureMode)
    }

    @Test
    fun savingAnUnregisteredOperationEnablesIt() {
        val store = AtomicRuleStore()
        val controller = HengeController(store, listOf(mock), emptyList())

        controller.saveResponse(controller.operationRule("getGreeting")!!, 418, "{}", 0, null)

        val state = controller.operations().single()
        assertTrue(state.enabled)
        assertTrue(state.custom)
        controller.selectOption("getGreeting", options[0])
        assertFalse(controller.operations().single().custom)
    }

    @Test
    fun savingKeepsRuleChangesMadeWhileEditing() {
        val store = AtomicRuleStore()
        val controller = HengeController(store, listOf(mock), emptyList())
        controller.setEnabled("getGreeting", true)
        val opened = controller.operationRule("getGreeting")!!
        controller.setEnabled("getGreeting", false)

        controller.saveResponse(opened, 500, "{}", 0, null)

        assertFalse(store.currentSnapshot().rules.single().enabled)
    }

    @Test
    fun savingRejectsInvalidResponsesWithoutWriting() {
        val store = AtomicRuleStore()
        val controller = HengeController(store, listOf(mock), emptyList())
        val rule = controller.operationRule("getGreeting")!!

        fun codes(statusCode: Int, body: String, delayMillis: Long = 0) =
            controller.saveResponse(rule, statusCode, body, delayMillis, null).map { it.code }

        assertEquals(listOf("INVALID_STATUS"), codes(600, "{}"))
        assertEquals(listOf("BODY_ON_BODY_LESS_STATUS"), codes(204, "{}"))
        assertEquals(listOf("INVALID_DELAY"), codes(200, "{}", delayMillis = 30_001))
        assertTrue(store.currentSnapshot().rules.isEmpty())
        assertEquals(emptyList<String>(), codes(204, " \n"))
    }

    @Test
    fun savingKeepsAnUneditedBinaryBodyAndAddsAMissingContentType() {
        val bytes = byteArrayOf(0x50, 0xFF.toByte(), 0x00)
        val matcher = RequestMatcher(HttpMethod.GET, PathMatcher.Exact("/v1/items"))
        val binary = OverrideRule("binary", matcher, StubResponse(200, bytes, "image/png"))
        val empty = OverrideRule("empty", matcher, StubResponse(204))
        val store = AtomicRuleStore(listOf(binary, empty))
        val controller = HengeController(store, emptyList(), emptyList())

        controller.saveResponse(binary, 404, String(bytes), 0, null)
        controller.saveResponse(empty, 200, "[]", 0, null)

        assertArrayEquals(bytes, controller.rule("binary")!!.response.bodyBytes())
        assertEquals("application/json", controller.rule("empty")!!.response.contentType)
    }

    @Test
    fun failureModeMarksDocumentedResponseAsCustom() {
        val store = AtomicRuleStore(listOf(mock.createRule(options[0], null)))
        val controller = HengeController(store, listOf(mock), emptyList())
        assertFalse(controller.operations().single().custom)

        val rule = controller.operationRule("getGreeting")!!
        controller.saveResponse(rule, 200, """{"message":"hi"}""", 0, MockFailureMode.HANG)
        val state = controller.operations().single()
        assertTrue(state.custom)
        assertNull(state.selectedOption)
    }

    @Test
    fun savingWithoutChangesDoesNotNotify() {
        var notifications = 0
        val store = AtomicRuleStore()
        val controller = notifyingController(store) { notifications++ }
        repeat(2) { controller.saveResponse(controller.operationRule("getGreeting")!!, 500, "{}", 10, null) }
        assertEquals(1, notifications)
    }

    private fun notifyingController(
        store: AtomicRuleStore,
        resetRules: List<OverrideRule> = emptyList(),
        onChanged: () -> Unit,
    ) = HengeController(NotifyingRuleStore(store, onChanged), listOf(mock), resetRules)
}
