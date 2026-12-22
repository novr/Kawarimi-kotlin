package io.github.novr.kawarimi.testkit

import io.github.novr.kawarimi.openapi.OpenApiDocument
import io.github.novr.kawarimi.openapi.OpenApiDocumentException
import java.nio.file.Path

public class DefaultOpenApiSpecParser : OpenApiSpecParser {
    override fun parse(path: Path): OpenApiSpec {
        val document =
            try {
                OpenApiDocument.read(path)
            } catch (e: OpenApiDocumentException) {
                throw OpenApiParseException(e.message.orEmpty(), e)
            }
        return OpenApiSpec(
            basePaths = document.basePaths,
            operations = document.operations.map { OpenApiOperation(Endpoint(it.method, it.path), it.responses.keys) },
            unsupportedPaths = document.unsupportedPaths,
        )
    }
}
