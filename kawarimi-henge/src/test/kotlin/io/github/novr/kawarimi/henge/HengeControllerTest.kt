package io.github.novr.kawarimi.henge

import io.github.novr.kawarimi.core.AtomicRuleStore
import io.github.novr.kawarimi.core.HttpMethod
import io.github.novr.kawarimi.core.OperationDefinition
import io.github.novr.kawarimi.core.OperationMock
import io.github.novr.kawarimi.core.OverrideRule
import io.github.novr.kawarimi.core.PathMatcher
import io.github.novr.kawarimi.core.RequestMatcher
import io.github.novr.kawarimi.core.ResponseOption
import io.github.novr.kawarimi.core.StubResponse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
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
}