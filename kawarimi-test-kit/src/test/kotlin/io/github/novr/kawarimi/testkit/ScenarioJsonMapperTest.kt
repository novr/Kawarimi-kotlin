package io.github.novr.kawarimi.testkit

import io.github.novr.kawarimi.core.HttpMethod
import io.github.novr.kawarimi.core.MockFailureMode
import io.github.novr.kawarimi.testkit.internal.RuleDto
import io.github.novr.kawarimi.testkit.internal.ScenarioJsonMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ScenarioJsonMapperTest {
    @Test
    fun mapsFullRuleDto() {
        val rule =
            ScenarioJsonMapper.toDocument(
                io.github.novr.kawarimi.testkit.internal.ScenarioFileDto(
                    schemaVersion = 1,
                    rules =
                        listOf(
                            RuleDto(
                                rowId = "row-1",
                                method = "post",
                                path = "/items/{id}",
                                host = "Api.Example.com",
                                pathMatchType = "TEMPLATE",
                                query = mapOf("q" to "1"),
                                headers = mapOf("X-Test" to "a"),
                                responseHeaders = mapOf("X-Resp" to "b"),
                                statusCode = 201,
                                contentType = "application/json",
                                body = "{}",
                                isEnabled = false,
                                priority = 2,
                                delayMs = 10,
                                failureMode = "hang",
                                exampleId = "empty",
                            ),
                        ),
                ),
            ).rules.single()
        assertEquals("row-1", rule.id)
        assertEquals(HttpMethod.POST, rule.matcher.method)
        assertEquals("api.example.com", rule.matcher.host)
        assertEquals(201, rule.response.statusCode)
        assertEquals("b", rule.response.headers["X-Resp"])
        assertEquals(10, rule.response.delayMillis)
        assertEquals(MockFailureMode.HANG, rule.response.failureMode)
        assertEquals("empty", rule.exampleId)
        assertTrue(!rule.enabled)
    }
}