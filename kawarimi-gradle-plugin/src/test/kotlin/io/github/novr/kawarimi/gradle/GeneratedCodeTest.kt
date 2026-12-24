package io.github.novr.kawarimi.gradle

import io.github.novr.kawarimi.core.OverrideRule
import java.io.File
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** Compiles the generated code in a real Kotlin project and runs it against the rule store. */
class GeneratedCodeTest {
    @TempDir
    lateinit var dir: Path

    @BeforeEach
    fun setUp() {
        val core = File(OverrideRule::class.java.protectionDomain.codeSource.location.toURI()).invariantSeparatorsPath
        dir.resolve("gradle.properties").writeText(
            """
            org.gradle.jvmargs=-Xmx3g -Dfile.encoding=UTF-8
            kotlin.daemon.jvmargs=-Xmx3g -Dfile.encoding=UTF-8
            """.trimIndent(),
        )
        dir.resolve("settings.gradle.kts").writeText(
            """
            pluginManagement { repositories { mavenCentral(); gradlePluginPortal() } }
            dependencyResolutionManagement { repositories { mavenCentral() } }
            rootProject.name = "sample"
            """.trimIndent(),
        )
        dir.resolve("build.gradle.kts").writeText(
            """
            plugins {
                id("org.jetbrains.kotlin.jvm") version "${System.getProperty("kotlinVersion")}"
                id("io.github.novr.kawarimi")
                application
            }
            java {
                sourceCompatibility = JavaVersion.VERSION_17
                targetCompatibility = JavaVersion.VERSION_17
            }
            kotlin {
                explicitApi()
                compilerOptions {
                    allWarningsAsErrors.set(true)
                    jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
                }
            }
            dependencies { implementation(files("$core")) }
            application { mainClass.set("MainKt") }
            kawarimi {
                openApiFile.set(file("openapi.yaml"))
                packageName.set("com.example.object")
                sourceSet.set("main")
            }
            """.trimIndent(),
        )
        val source = dir.resolve("src/main/kotlin").createDirectories()
        source.resolve("Main.kt").writeText(
            """
            import com.example.`object`.KawarimiSpec
            import io.github.novr.kawarimi.core.AtomicRuleStore
            import io.github.novr.kawarimi.core.HttpMethod
            import io.github.novr.kawarimi.core.KawarimiRequest

            internal fun main(args: Array<String>) {
                val store = AtomicRuleStore(KawarimiSpec.defaultRules())
                args.forEach { path ->
                    val rule = store.match(KawarimiRequest(HttpMethod.GET, path))?.rule
                    val response = rule?.response
                    println("${'$'}path|${'$'}{rule?.id}|${'$'}{response?.statusCode}|${'$'}{response?.contentType}|${'$'}{response?.bodyBytes()?.decodeToString()}")
                }
                KawarimiSpec.operations.forEach { println("op|" + it.operationId + "|" + it.method + "|" + it.path + "|" + it.responseKeys) }
                val custom = KawarimiSpec.special(statusCode = 500, body = "x", contentType = "text/plain")
                println("custom|" + store.replace(listOf(custom)).rules.single().response.statusCode)
                val empty500 = KawarimiSpec.special(statusCode = 500)
                println("empty500|" + empty500.response.statusCode + "|" + empty500.response.contentType + "|" + empty500.response.bodyBytes().decodeToString())
                val hostScoped = KawarimiSpec.special(host = "api.example.com")
                println("host|" + hostScoped.matcher.host)
            }
            """.trimIndent(),
        )
    }

    @Test
    fun generatedCodeCompilesAndServesDefaults() {
        writeSpec(
            """
            /items/{id}: { get: { operationId: getItem, responses: { 200: { content: { application/json: { example: { id: any } } } } } } }
            /items/special: { get: { operationId: special, responses: { 200: { content: { application/json: { example: { id: special } } } } } } }
            /keyword: { get: { operationId: object, responses: { 204: {} } } }
            /reserved: { get: { operationId: defaultRules, responses: { 204: {} } } }
            /dup1: { get: { operationId: get-thing, responses: { 204: {} } } }
            /dup2: { get: { operationId: getThing, responses: { 204: {} } } }
            /unnamed/{x}: { get: { responses: { 204: {} } } }
            /files/{name}.json: { get: { operationId: getFile, responses: { 200: {} } } }
            /response-ref: { get: { operationId: responseRef, responses: { 200: { ${'$'}ref: '#/components/responses/R' } } } }
            /example-ref: { get: { operationId: exampleRef, responses: { 200: { content: { application/json: { examples: { e: { ${'$'}ref: '#/components/examples/E' } } } } } } } }
            /range: { get: { operationId: range, responses: { 404: {}, 2XX: { content: { application/json: { example: 1 } } } } } }
            /default: { get: { operationId: fallback, responses: { default: { content: { application/json: { example: true } } } } } }
            /text: { get: { operationId: text, responses: { 200: { content: { text/plain: { example: hi } } } } } }
            /vendor: { get: { operationId: vendor, responses: { 200: { content: { application/vnd.x+json: { example: [] } } } } } }
            /any: { get: { operationId: any, responses: { 200: { content: { '*/*': { schema: { type: string } } } } } } }
            /escape: { get: { operationId: escape, responses: { 200: { content: { application/json: { example: { t: "${'$'}a\"\\\u0001\n日本" } } } } } } }
            /serialized: { get: { operationId: serialized, responses: { 200: { content: { application/json: { example: '{"a": 1}' } } } } } }
            /schema: { get: { operationId: schema, responses: { 200: { content: { application/json: { schema: { ${'$'}ref: '#/components/schemas/Node' } } } } } } }
            /other: { ${'$'}ref: './other.yaml' }
            """,
            """
            components:
              responses: { R: { content: { application/json: { example: { real: 1 } } } } }
              examples: { E: { value: { real: 2 } } }
              schemas:
                Base: { type: object, properties: { id: { type: integer, minimum: 1 } } }
                Node:
                  allOf: [{ ${'$'}ref: '#/components/schemas/Base' }]
                  properties:
                    secret: { type: string, writeOnly: true }
                    kind: { enum: [a, b] }
                    children: { type: array, items: { ${'$'}ref: '#/components/schemas/Node' } }
                    parent: { ${'$'}ref: '#/components/schemas/Node' }
                    either: { oneOf: [{ type: 'null' }, { type: boolean }] }
            """,
        )
        val expected =
            listOf(
                "/api/items/special|special|200|application/json|{\"id\":\"special\"}",
                "/api/items/1|getItem|200|application/json|{\"id\":\"any\"}",
                "/api/keyword|object|204|null|",
                "/api/reserved|defaultRules|204|null|",
                "/api/dup1|get-thing|204|null|",
                "/api/dup2|getThing|204|null|",
                "/api/unnamed/1|getUnnamedX|204|null|",
                "/api/files/a.json|null|null|null|null",
                "/api/response-ref|responseRef|200|application/json|{\"real\":1}",
                "/api/example-ref|exampleRef|200|application/json|{\"real\":2}",
                "/api/range|range|200|application/json|1",
                "/api/default|fallback|200|application/json|true",
                "/api/text|text|200|text/plain|hi",
                "/api/vendor|vendor|200|application/vnd.x+json|[]",
                "/api/any|any|200|application/json|\"\"",
                "/api/escape|escape|200|application/json|{\"t\":\"${'$'}a\\\"\\\\\\u0001\\n日本\"}",
                "/api/serialized|serialized|200|application/json|{\"a\": 1}",
                "/api/schema|schema|200|application/json|{\"id\":1,\"kind\":\"a\",\"children\":[],\"either\":false}",
            )
        val paths = expected.joinToString(" ") { it.substringBefore('|') }
        val result = runner("run", "--args=$paths", "--configuration-cache").build()
        val lines = result.output.lines()
        expected.forEach { assertTrue(it in lines, "missing: $it\n${result.output}") }
        assertTrue("op|getFile|GET|/api/files/{name}.json|[200]" in lines, result.output)
        assertTrue("op|range|GET|/api/range|[404, 2XX]" in lines, result.output)
        assertTrue("custom|500" in lines, result.output)
        assertTrue("empty500|500|null|" in lines, result.output)
        assertTrue("host|api.example.com" in lines, result.output)
        assertTrue(result.output.contains("kawarimi: getFile: no rule generated"), result.output)
        assertTrue(result.output.contains("kawarimi: /other: skipped"), result.output)
        assertEquals(TaskOutcome.UP_TO_DATE, runner("generateKawarimiSpec").build().task(":generateKawarimiSpec")?.outcome)
    }

    @Test
    fun ambiguousServersFailUnlessBasePathIsSet() {
        dir.resolve("openapi.yaml").writeText(
            "openapi: 3.0.0\nservers: [{ url: /v1 }, { url: /v2 }]\npaths: { /a: { get: { responses: { 204: {} } } } }",
        )
        assertTrue(runner("generateKawarimiSpec").buildAndFail().output.contains("pass basePath explicitly"))
        append("kawarimi { basePath.set(\"/v2\") }")
        runner("generateKawarimiSpec").build()
        val generated = dir.resolve("build/generated/kawarimi/kotlin/com/example/object/KawarimiSpec.kt").readText()
        assertTrue(generated.contains("\"/v2/a\""))
        assertFalse(generated.contains("/v1"))
    }

    @Test
    fun outputOutsideBuildDirectoryIsRejectedWithoutDeleting() {
        writeSpec("/a: { get: { responses: { 204: {} } } }")
        append("tasks.named<io.github.novr.kawarimi.gradle.GenerateKawarimiSpecTask>(\"generateKawarimiSpec\") { outputDir.set(file(\"src/main/kotlin\")) }")
        assertTrue(runner("generateKawarimiSpec").buildAndFail().output.contains("outputDir must be inside"))
        assertTrue(dir.resolve("src/main/kotlin/Main.kt").exists())
    }

    @Test
    fun generatesIntoTestSourcesByDefault() {
        writeSpec("/a: { get: { responses: { 204: {} } } }")
        append("kawarimi { sourceSet.set(null as String?) }")
        assertFalse(runner("compileKotlin", "--dry-run").build().output.contains("generateKawarimiSpec"))
        assertTrue(runner("compileTestKotlin", "--dry-run").build().output.contains("generateKawarimiSpec"))
    }

    @Test
    fun selectsDeclaredStatusAndNamedExamples() {
        writeSpec(
            """
            /items:
              get:
                operationId: listItems
                responses:
                  200:
                    content:
                      application/json:
                        examples:
                          populated: { value: [{ id: 1 }] }
                          empty: { value: [] }
                  404:
                    content:
                      application/json:
                        example: { error: not_found }
                  4XX:
                    content:
                      application/json:
                        example: { error: client_error }
                  default:
                    content:
                      application/json:
                        example: { error: fallback }
            """,
        )
        dir.resolve("src/main/kotlin/Main.kt").writeText(
            """
            import com.example.`object`.KawarimiSpec
            import io.github.novr.kawarimi.core.AtomicRuleStore
            import io.github.novr.kawarimi.core.HttpMethod
            import io.github.novr.kawarimi.core.KawarimiRequest
            import io.github.novr.kawarimi.core.MockFailureMode
            import io.github.novr.kawarimi.core.upsertRule

            internal fun main() {
                val defaultRule = KawarimiSpec.listItems()
                val emptyExample = KawarimiSpec.listItems(example = "empty")
                val notFound = KawarimiSpec.listItems(statusCode = 404)
                val range4xx = KawarimiSpec.listItems(statusCode = 422)
                val fallbackDefault = KawarimiSpec.listItems(statusCode = 500)
                println("default|" + defaultRule.response.statusCode + "|" + defaultRule.response.bodyBytes().decodeToString())
                println("empty|" + emptyExample.response.statusCode + "|" + emptyExample.response.bodyBytes().decodeToString())
                println("404|" + notFound.response.statusCode + "|" + notFound.response.bodyBytes().decodeToString())
                println("422|" + range4xx.response.statusCode + "|" + range4xx.response.bodyBytes().decodeToString())
                println("500|" + fallbackDefault.response.statusCode + "|" + fallbackDefault.response.bodyBytes().decodeToString())
                val store = AtomicRuleStore(KawarimiSpec.defaultRules(host = "a.example.com"))
                store.upsertRule(KawarimiSpec.listItems(statusCode = 404, host = "b.example.com"))
                println("hostA|" + store.match(KawarimiRequest(HttpMethod.GET, "/api/items", host = "a.example.com"))?.rule?.response?.statusCode)
                println("hostB|" + store.match(KawarimiRequest(HttpMethod.GET, "/api/items", host = "b.example.com"))?.rule?.response?.statusCode)
                println("hostCount|" + store.currentSnapshot().rules.size)
                val threw =
                    try {
                        KawarimiSpec.listItems(example = "missing")
                        false
                    } catch (_: IllegalArgumentException) {
                        true
                    }
                println("threw|" + threw)
                println("exampleId|" + defaultRule.exampleId + "|" + emptyExample.exampleId)
                val examples = AtomicRuleStore(KawarimiSpec.defaultRules())
                examples.upsertRule(KawarimiSpec.listItems(example = "empty", id = "listItems-empty"))
                val narrowed = KawarimiRequest(HttpMethod.GET, "/api/items", headers = mapOf("X-Kawarimi-Example-Id" to listOf("empty")))
                println("narrowed|" + examples.match(narrowed)?.rule?.id + "|" + examples.match(KawarimiRequest(HttpMethod.GET, "/api/items"))?.rule?.id)
                println("failure|" + defaultRule.response.failureMode + "|" + KawarimiSpec.listItems(failureMode = MockFailureMode.HANG).response.failureMode)
            }
            """.trimIndent(),
        )
        val lines = runner("run").build().output.lines()
        assertTrue("""default|200|[{"id":1}]""" in lines, lines.joinToString("\n"))
        assertTrue("empty|200|[]" in lines, lines.joinToString("\n"))
        assertTrue("""404|404|{"error":"not_found"}""" in lines, lines.joinToString("\n"))
        assertTrue("""422|422|{"error":"client_error"}""" in lines, lines.joinToString("\n"))
        assertTrue("""500|500|{"error":"fallback"}""" in lines, lines.joinToString("\n"))
        assertTrue("hostA|200" in lines, lines.joinToString("\n"))
        assertTrue("hostB|404" in lines, lines.joinToString("\n"))
        assertTrue("hostCount|2" in lines, lines.joinToString("\n"))
        assertTrue("threw|true" in lines, lines.joinToString("\n"))
        assertTrue("exampleId|null|empty" in lines, lines.joinToString("\n"))
        assertTrue("narrowed|listItems-empty|listItems" in lines, lines.joinToString("\n"))
        assertTrue("failure|null|HANG" in lines, lines.joinToString("\n"))
    }

    @Test
    fun fallbackResponsesStayConsistentWithTheStatus() {
        writeSpec(
            """
            /items:
              post:
                operationId: special
                responses:
                  201: { content: { application/json: { example: { id: 1 } } } }
                  404: { content: { application/json: { example: { error: not_found } } } }
                  default: { content: { application/json: { examples: { down: { value: { error: down } } } } } }
            """,
        )
        dir.resolve("src/main/kotlin/Main.kt").writeText(
            """
            import com.example.`object`.KawarimiSpec
            import io.github.novr.kawarimi.core.AtomicRuleStore

            internal fun main() {
                fun show(label: String, block: () -> io.github.novr.kawarimi.core.OverrideRule) =
                    println(label + "|" + runCatching { AtomicRuleStore(listOf(block())); block().response.bodyBytes().decodeToString() }.getOrElse { it.javaClass.simpleName })
                show("201") { KawarimiSpec.special() }
                show("204") { KawarimiSpec.special(statusCode = 204) }
                show("503-down") { KawarimiSpec.special(statusCode = 503, example = "down") }
                show("404-down") { KawarimiSpec.special(statusCode = 404, example = "down") }
            }
            """.trimIndent(),
        )
        val lines = runner("run").build().output.lines()
        val expected =
            listOf("""201|{"id":1}""", "204|", """503-down|{"error":"down"}""", "404-down|IllegalArgumentException")
        assertEquals(expected, lines.filter { it.startsWith("201|") || it.startsWith("204|") || "-down|" in it })
    }

    @Test
    fun largeDocumentsCompile() {
        val codes = listOf(200, 400, 401, 403, 404, 500).joinToString { "$it: {}" }
        val operations = (1..1500).joinToString("\n") { "/r$it: { get: { operationId: op$it, responses: { $codes } } }" }
        val example = "あ".repeat(70_000)
        writeSpec("$operations\n/special: { get: { operationId: special, responses: { 200: { content: { text/plain: { example: $example } } } } } }")
        val output = runner("run", "--args=/api/r1500 /api/special").build().output
        assertTrue("/api/r1500|op1500|200|null|" in output.lines())
        assertTrue("/api/special|special|200|text/plain|$example" in output.lines())
    }

    private fun append(text: String) = dir.resolve("build.gradle.kts").let { it.writeText(it.readText() + "\n" + text) }

    private fun writeSpec(paths: String, rest: String = "") =
        dir.resolve("openapi.yaml").writeText(
            "openapi: 3.0.4\nservers: [{ url: 'http://localhost/api' }]\npaths:\n" +
                paths.trimIndent().prependIndent("  ") + "\n" + rest.trimIndent() + "\n",
        )

    private fun runner(vararg arguments: String): GradleRunner =
        GradleRunner.create()
            .withProjectDir(dir.toFile())
            .withPluginClasspath()
            .withArguments(*arguments, "--stacktrace")
            .withEnvironment(mapOf("JAVA_HOME" to sampleJdkHome()))

    private fun sampleJdkHome(): String =
        sequenceOf(System.getenv("JAVA_HOME"), macJavaHome("-v", "17"), macJavaHome("-v", "21"))
            .filterNotNull()
            .firstOrNull { File(it, "bin/java").isFile }
            ?: error("GeneratedCodeTest needs JDK 17+ (set JAVA_HOME or install a JDK reachable via /usr/libexec/java_home)")

    private fun macJavaHome(vararg args: String): String? {
        val launcher = File("/usr/libexec/java_home")
        if (!launcher.isFile) return null
        val process = ProcessBuilder(launcher.absolutePath, *args).redirectErrorStream(true).start()
        return process.inputStream.bufferedReader().readText().trim().takeIf { it.isNotEmpty() && process.waitFor() == 0 }
    }
}
