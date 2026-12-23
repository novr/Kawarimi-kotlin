package io.github.novr.kawarimi.gradle

import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty

public abstract class KawarimiExtension {
    /** OpenAPI 3.0 / 3.1 document in YAML or JSON. */
    public abstract val openApiFile: RegularFileProperty

    public abstract val packageName: Property<String>

    public abstract val objectName: Property<String>

    /** Required when the document's `servers` have different base paths. */
    public abstract val basePath: Property<String>

    /** Android build types that receive the generated code. Contains `debug` unless replaced with `set`. */
    public abstract val buildTypes: SetProperty<String>

    /** Kotlin/JVM source set that receives the generated code. Defaults to `test`, so that it is not shipped. */
    public abstract val sourceSet: Property<String>
}
