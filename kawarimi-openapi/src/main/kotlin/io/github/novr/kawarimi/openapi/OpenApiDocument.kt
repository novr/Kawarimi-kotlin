package io.github.novr.kawarimi.openapi

import io.github.novr.kawarimi.core.HttpMethod
import java.net.URLDecoder
import java.nio.file.Path
import kotlin.io.path.name

public class OpenApiDocumentException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/** An operation as written in the document; [path] excludes the base path. */
public class DocumentOperation internal constructor(
    public val method: HttpMethod,
    public val path: String,
    public val definition: Map<String, Any?>,
) {
    public val responses: Map<String, Any?> =
        definition["responses"].asObject().orEmpty().mapKeys { (key, _) -> key.uppercase() }
}

/** OpenAPI 3.0 / 3.1 document reduced to plain maps, lists and scalars. */
public class OpenApiDocument private constructor(
    private val root: Map<String, Any?>,
    public val basePaths: List<String>,
    public val operations: List<DocumentOperation>,
    /** Paths with operations that are left out: behind a path item `$ref`, with their own `servers`, or using TRACE. */
    public val unsupportedPaths: Set<String>,
) {
    /** Follows local references. Returns null if [node] is not an object or a reference cannot be resolved. */
    public fun resolve(node: Any?): Map<String, Any?>? {
        val seen = mutableSetOf<String>()
        var current = node.asObject()
        while (current != null) {
            val ref = current["\$ref"] as? String ?: return current
            current = if (seen.add(ref)) lookup(ref).asObject() else null
        }
        return null
    }

    /** Returns the node behind a local reference such as `#/components/schemas/Item`, or null. */
    public fun lookup(ref: String): Any? {
        if (!ref.startsWith("#/")) return null
        return ref.removePrefix("#/").split('/').fold(root as Any?) { node, token ->
            val key = URLDecoder.decode(token.replace("+", "%2B"), Charsets.UTF_8).replace("~1", "/").replace("~0", "~")
            when (node) {
                is Map<*, *> -> node[key]
                is List<*> -> key.toIntOrNull()?.let(node::getOrNull)
                else -> null
            }
        }
    }

    public companion object {
        private val supportedVersion = Regex("""3\.[01](\..*)?""")

        /** @throws OpenApiDocumentException if the file is not a readable OpenAPI 3.0 / 3.1 document. */
        public fun read(path: Path): OpenApiDocument {
            val root = DocumentReader.read(path)
            val version = root["openapi"]?.toString() ?: throw OpenApiDocumentException("Missing openapi version (${path.name})")
            if (!supportedVersion.matches(version)) {
                throw OpenApiDocumentException("Unsupported OpenAPI version: $version (${path.name})")
            }
            val paths = root["paths"].asObject() ?: throw OpenApiDocumentException("Missing paths (${path.name})")
            val unsupported = linkedSetOf<String>()
            val operations = mutableListOf<DocumentOperation>()
            paths.filterKeys { it.startsWith("/") }.forEach { (key, value) ->
                val item = value.asObject() ?: return@forEach
                if ("\$ref" in item || "servers" in item) {
                    unsupported += key
                    return@forEach
                }
                item.forEach { (name, node) ->
                    val method = HttpMethod.parseOrNull(name)
                    val definition = node.asObject()
                    when {
                        name == "trace" -> unsupported += key
                        method == null || definition == null -> Unit
                        "servers" in definition -> unsupported += key
                        else -> operations += DocumentOperation(method, key, definition)
                    }
                }
            }
            return OpenApiDocument(root, BasePaths.fromServers(root["servers"]), operations, unsupported)
        }
    }
}

@Suppress("UNCHECKED_CAST")
internal fun Any?.asObject(): Map<String, Any?>? = this as? Map<String, Any?>
