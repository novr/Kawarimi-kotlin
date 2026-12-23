package io.github.novr.kawarimi.gradle

import io.github.novr.kawarimi.gradle.internal.AndroidSupport
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.SourceDirectorySet
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.TaskProvider

public class KawarimiGradlePlugin : Plugin<Project> {
    override fun apply(target: Project) {
        val extension = target.extensions.create("kawarimi", KawarimiExtension::class.java)
        extension.packageName.convention("io.github.novr.kawarimi.generated")
        extension.objectName.convention("KawarimiSpec")
        extension.sourceSet.convention("test")
        // A convention would be discarded by buildTypes.add().
        extension.buildTypes.set(setOf("debug"))

        target.pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
            val task = registerGenerateTask(target, extension, "generateKawarimiSpec")
            task.configure { it.outputDir.convention(target.layout.buildDirectory.dir("generated/kawarimi/kotlin")) }
            target.afterEvaluate {
                val name = extension.sourceSet.get()
                val sourceSet = target.extensions.getByType(SourceSetContainer::class.java).getByName(name)
                (sourceSet.extensions.getByName("kotlin") as SourceDirectorySet).srcDir(task.flatMap { it.outputDir })
            }
        }
        listOf("com.android.application", "com.android.library").forEach { id ->
            target.pluginManager.withPlugin(id) { AndroidSupport.configure(target, extension) }
        }
    }

    internal companion object {
        fun registerGenerateTask(
            project: Project,
            extension: KawarimiExtension,
            name: String,
        ): TaskProvider<GenerateKawarimiSpecTask> =
            project.tasks.register(name, GenerateKawarimiSpecTask::class.java) { task ->
                task.group = "kawarimi"
                task.description = "Generates ${extension.objectName.get()} from the OpenAPI document"
                task.openApiFile.set(extension.openApiFile)
                task.packageName.set(extension.packageName)
                task.objectName.set(extension.objectName)
                task.basePath.set(extension.basePath)
            }
    }
}
