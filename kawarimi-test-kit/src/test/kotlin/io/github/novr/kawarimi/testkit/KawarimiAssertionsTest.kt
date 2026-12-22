package io.github.novr.kawarimi.testkit

import java.nio.file.Path
import kotlin.io.path.writeText
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class KawarimiAssertionsTest {
    private val resources = Path.of("src/test/resources")

    @TempDir
    lateinit var dir: Path

    @Test
    fun validScenarioPasses() {
        KawarimiAssertions.assertScenarios(resources.resolve("scenario-happy.json"), resources.resolve("openapi.json"))
    }

    @Test
    fun reportsCoverageAndAlignmentTogether() {
        val scenario = dir.resolve("scenario.json")
        scenario.writeText(
            """{"schemaVersion":1,"rules":[{"id":"typo","method":"GET","path":"/api/gret","statusCode":204}]}""",
        )
        val message =
            assertThrows(AssertionError::class.java) {
                KawarimiAssertions.assertScenarios(scenario, resources.resolve("openapi-two-paths.json"))
            }.message.orEmpty()
        listOf("MISSING_ENDPOINT_COVERAGE", "/api/items", "PATH_NOT_FOUND", "typo", "/api/gret").forEach {
            assertTrue(message.contains(it), "$it not in: $message")
        }
    }
}
