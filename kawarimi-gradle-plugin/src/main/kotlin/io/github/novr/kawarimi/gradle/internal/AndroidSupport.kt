package io.github.novr.kawarimi.gradle.internal

import com.android.build.api.variant.AndroidComponentsExtension
import io.github.novr.kawarimi.gradle.GenerateKawarimiSpecTask
import io.github.novr.kawarimi.gradle.KawarimiExtension
import io.github.novr.kawarimi.gradle.KawarimiGradlePlugin
import org.gradle.api.Project
import org.gradle.api.artifacts.result.UnresolvedDependencyResult

/** Kept apart from the plugin class so that AGP types are only loaded in Android projects. */
internal object AndroidSupport {
    fun configure(project: Project, extension: KawarimiExtension) {
        val components = project.extensions.getByType(AndroidComponentsExtension::class.java)
        components.onVariants(components.selector().all()) { variant ->
            if (variant.buildType !in extension.buildTypes.get()) return@onVariants
            val name = "generate${variant.name.replaceFirstChar { it.uppercase() }}KawarimiSpec"
            val task = KawarimiGradlePlugin.registerGenerateTask(project, extension, name)
            // The kotlin-android plugin, unlike AGP's built-in Kotlin, only compiles generated directories of the Java sources.
            val sources =
                if (project.pluginManager.hasPlugin("org.jetbrains.kotlin.android")) variant.sources.java else variant.sources.kotlin
            checkNotNull(sources) { "Kotlin is not enabled for variant ${variant.name}" }
                .addGeneratedSourceDirectory(task, GenerateKawarimiSpecTask::outputDir)
        }
        registerReleaseVerificationTask(project)
    }

    private fun registerReleaseVerificationTask(project: Project) {
        if (project.tasks.names.contains("verifyReleaseHasNoKawarimi")) return
        project.tasks.register("verifyReleaseHasNoKawarimi") { task ->
            task.group = "verification"
            task.description = "Fails if kawarimi is on a release classpath"
            task.doLast {
                val names =
                    listOf("releaseCompileClasspath", "releaseRuntimeClasspath")
                        .filter { project.configurations.findByName(it) != null }
                check(names.isNotEmpty()) { "No release classpath configurations found in ${project.path}" }
                names.forEach { name ->
                    val result = project.configurations.getByName(name).incoming.resolutionResult
                    val unresolved = result.allDependencies.filterIsInstance<UnresolvedDependencyResult>()
                    check(unresolved.isEmpty()) { "unresolved on $name: $unresolved" }
                    // moduleVersion also covers included builds, whose component id is a project, not a module.
                    val found =
                        result.allComponents
                            .mapNotNull { it.moduleVersion }
                            .filter { it.group == "io.github.novr.kawarimi" }
                    check(found.isEmpty()) { "kawarimi detected on $name: $found" }
                }
            }
        }
    }
}
