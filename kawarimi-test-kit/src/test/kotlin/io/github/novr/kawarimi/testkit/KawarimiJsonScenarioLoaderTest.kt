package io.github.novr.kawarimi.testkit

import io.github.novr.kawarimi.core.AtomicRuleStore
import io.github.novr.kawarimi.core.KawarimiScenario
import io.github.novr.kawarimi.core.KawarimiScenarioCase
import io.github.novr.kawarimi.core.MockFailureMode
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class KawarimiJsonScenarioLoaderTest {
    private val loader = KawarimiJsonScenarioLoader()

    @TempDir
    lateinit var dir: Path

    @Test
    fun fixtureAppliesToStoreIncludingRelativeBodyFile() {
        val document = loader.load(Path.of("src/test/resources/scenario-happy.json"))
        val snapshot = AtomicRuleStore().replace(document.rulesFor("happy"), "happy")
        assertEquals("""{"message":"Hello from API"}""", snapshot.rules.single().response.bodyBytes().decodeToString().trim())
    }

    @Test
    fun bodyFileBytesArePreserved() {
        val bytes = byteArrayOf(0, -1, -2, 0x80.toByte(), 10)
        dir.resolve("bodies").createDirectories().resolve("a..b.bin").writeBytes(bytes)
        val rule = load(rule(""""contentType":"image/png","bodyFile":"bodies/a..b.bin"""")).rules.single()
        assertArrayEquals(bytes, rule.response.bodyBytes())
    }

    @Test
    fun rejectsBodyFileOutsideScenarioDirectory() {
        val outside = dir.resolve("secret.txt").apply { writeText("secret") }
        val base = dir.resolve("scenarios").createDirectories()
        Files.createSymbolicLink(base.resolve("link.txt"), outside)
        listOf("../secret.txt", outside.toString(), "link.txt", "missing.json").forEach { bodyFile ->
            assertFails(rule(""""bodyFile":"$bodyFile""""), base)
        }
    }

    @Test
    fun malformedInputFailsWithFileName() {
        listOf(
            "{",
            """{"schemaVersion":2}""",
            """{"schemaVersion":1,"unknown":1}""",
            rule(""""body":"{}","bodyFile":"x.json""""),
            rule(""""pathMatchType":"REGEX""""),
            rule(""""failureMode":"timeout""""),
            rule(""""failureMode":"HANG""""),
            rule("").replace("GET", "PROPFIND"),
            rule("").replace(""""id":"r",""", ""),
            rule(""""rowId":"other""""),
            """{"schemaVersion":1,"scenarios":[{"ruleIds":[]}]}""",
        ).forEach { assertFails(it) }
    }

    @Test
    fun failureModeUsesUpstreamNames() {
        val modes =
            listOf("", """"failureMode":null""", """"failureMode":"hang"""", """"failureMode":"connectionClose"""")
                .map { load(rule(it)).rules.single().response.failureMode }
        assertEquals(listOf(null, null, MockFailureMode.HANG, MockFailureMode.CONNECTION_CLOSE), modes)
    }

    @Test
    fun invalidContentIsLeftToTheReport() {
        val document =
            load(rule(""""pathMatchType":"TEMPLATE"""").replace("/a", "/a/{x}/{x}").replace("200", "999"))
        val codes = ScenarioCoverageVerifier.verify(document, emptySet()).issues.map { it.code }
        assertTrue(codes.containsAll(listOf("INVALID_TEMPLATE", "INVALID_STATUS")), codes.toString())
    }

    @Test
    fun rulesForKeepsOrderAndEnables() {
        val document =
            load(
                """
                {"schemaVersion":1,"rules":[
                  {"id":"a","method":"GET","path":"/a","statusCode":204,"isEnabled":false},
                  {"id":"b","method":"GET","path":"/b","statusCode":204}],
                 "scenarios":[{"id":"s","ruleIds":["b","a"]},{"id":"orphan","ruleIds":["x"]}]}
                """.trimIndent(),
            )
        assertEquals(listOf("b", "a"), document.rulesFor("s").map { it.id })
        assertTrue(document.rulesFor("s").all { it.enabled })
        assertThrows(IllegalArgumentException::class.java) { document.rulesFor("unknown") }
        assertThrows(IllegalArgumentException::class.java) { document.rulesFor("orphan") }
    }

    @Test
    fun loadsUpstreamStepScenario() {
        val document = load(steps())
        val expected =
            KawarimiScenario(
                scenarioId = "items",
                initial = "empty",
                cases =
                    listOf(
                        KawarimiScenarioCase("empty", ruleId = "items-empty", next = "filled"),
                        KawarimiScenarioCase("filled", ruleId = "items-filled"),
                    ),
                description = "Fills the list",
            )
        assertEquals(listOf(expected), document.stepScenarios)
        assertEquals(listOf("items-empty" to false, "items-filled" to true), document.rulesFor("items").map { it.id to it.enabled })
        assertEquals(emptyList<VerificationIssue>(), ScenarioCoverageVerifier.verify(document, emptySet()).issues)
    }

    @Test
    fun endpointIsOptionalButMustMatchTheRule() {
        val endpoint = ""","endpoint":{"method":"GET","path":"/v1/items"}"""
        assertEquals(load(steps()).stepScenarios, load(steps().replace(endpoint, "")).stepScenarios)
        assertFails(steps().replace(endpoint, endpoint.replace("GET", "POST")))
        assertFails(steps().replace(endpoint, endpoint.replace("/v1/items", "/v1/pets")))
    }

    @Test
    fun rejectsMixedScenarioForms() {
        listOf(
            """{"id":"s"}""",
            """{"id":"s","ruleIds":[],"initial":"a"}""",
            """{"id":"s","ruleIds":[],"description":"d"}""",
            """{"id":"s","ruleIds":[],"initial":"a","cases":[]}""",
            """{"id":"s","cases":[]}""",
        ).forEach { assertFails("""{"schemaVersion":1,"scenarios":[$it]}""") }
    }

    private fun steps() =
        """
        {"schemaVersion":1,"rules":[
          {"rowId":"items-empty","method":"GET","path":"/v1/items","statusCode":204,"isEnabled":false},
          {"rowId":"items-filled","method":"GET","path":"/v1/items","statusCode":204}],
         "scenarios":[{"scenarioId":"items","initial":"empty","description":"Fills the list","cases":[
          {"kawarimiId":"empty","next":"filled","rowId":"items-empty","endpoint":{"method":"GET","path":"/v1/items"}},
          {"kawarimiId":"filled","rowId":"items-filled","endpoint":{"method":"GET","path":"/v1/items"}}]}]}
        """.trimIndent()

    private fun rule(extra: String): String {
        val suffix = if (extra.isEmpty()) "" else ",$extra"
        return """{"schemaVersion":1,"rules":[{"id":"r","method":"GET","path":"/a","statusCode":200$suffix}]}"""
    }

    private fun load(text: String, base: Path = dir) = loader.load(base.resolve("scenario.json").apply { writeText(text) })

    private fun assertFails(text: String, base: Path = dir) {
        val error = assertThrows(ScenarioLoadException::class.java, { load(text, base) }, text)
        assertTrue(error.message!!.contains("scenario.json"), error.message)
    }
}
