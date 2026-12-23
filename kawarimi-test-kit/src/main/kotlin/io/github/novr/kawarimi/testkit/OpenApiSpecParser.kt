package io.github.novr.kawarimi.testkit

import java.nio.file.Path

public class OpenApiParseException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

public fun interface OpenApiSpecParser {
    public fun parse(path: Path): OpenApiSpec
}