package io.github.novr.kawarimi.testkit

import java.nio.file.Path

public class ScenarioLoadException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

public fun interface ScenarioLoader {
    public fun load(path: Path): ScenarioDocument
}