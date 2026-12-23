package io.github.novr.kawarimi.gradle

import io.github.novr.kawarimi.gradle.internal.SpecCodeGenerator
import io.github.novr.kawarimi.gradle.internal.SpecModelFactory
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.ProjectLayout
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

@CacheableTask
public abstract class GenerateKawarimiSpecTask : DefaultTask() {
    // The file extension selects the format.
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    public abstract val openApiFile: RegularFileProperty

    @get:Input
    public abstract val packageName: Property<String>

    @get:Input
    public abstract val objectName: Property<String>

    @get:Input
    @get:Optional
    public abstract val basePath: Property<String>

    /** Must be inside the build directory, because its previous contents are deleted. */
    @get:OutputDirectory
    public abstract val outputDir: DirectoryProperty

    @get:Inject
    protected abstract val layout: ProjectLayout

    @TaskAction
    public fun generate() {
        val output = outputDir.get().asFile.canonicalFile
        val buildDir = layout.buildDirectory.get().asFile.canonicalFile
        require(output != buildDir && output.startsWith(buildDir)) { "outputDir must be inside $buildDir: $output" }

        val model = SpecModelFactory.create(openApiFile.get().asFile.toPath(), basePath.orNull)
        val code = SpecCodeGenerator.generate(packageName.get(), objectName.get(), model)
        model.warnings.forEach { logger.warn("kawarimi: $it") }

        output.deleteRecursively()
        val file = output.resolve(packageName.get().replace('.', '/')).resolve("${objectName.get()}.kt")
        file.parentFile.mkdirs()
        file.writeText(code)
    }
}
