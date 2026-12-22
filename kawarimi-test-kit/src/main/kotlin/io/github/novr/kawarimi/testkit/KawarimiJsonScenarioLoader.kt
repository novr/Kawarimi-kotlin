package io.github.novr.kawarimi.testkit

import io.github.novr.kawarimi.testkit.internal.ScenarioFileDto
import io.github.novr.kawarimi.testkit.internal.ScenarioJsonMapper
import java.io.IOException
import java.nio.file.Path
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlinx.serialization.json.Json

public class KawarimiJsonScenarioLoader : ScenarioLoader {
    override fun load(path: Path): ScenarioDocument =
        try {
            val dto = Json.decodeFromString<ScenarioFileDto>(path.readText())
            require(dto.schemaVersion == 1) { "Unsupported schemaVersion ${dto.schemaVersion}" }
            ScenarioJsonMapper.toDocument(dto) { readBodyFile(path, it) }
        } catch (e: IOException) {
            throw ScenarioLoadException("Cannot read scenario (${path.name}): $e", e)
        } catch (e: IllegalArgumentException) {
            // SerializationException is an IllegalArgumentException.
            throw ScenarioLoadException("Invalid scenario (${path.name}): ${e.message}", e)
        }

    private fun readBodyFile(scenario: Path, bodyFile: String): ByteArray {
        // Real paths, so that symbolic links cannot leave the scenario directory.
        val directory = scenario.toRealPath().parent
        val target = directory.resolve(bodyFile).toRealPath()
        require(target.startsWith(directory)) { "bodyFile is outside the scenario directory: $bodyFile" }
        require(target.isRegularFile()) { "bodyFile is not a file: $bodyFile" }
        return target.readBytes()
    }
}
