package io.github.novr.kawarimi.gradle.internal

import com.android.build.api.variant.AndroidComponentsExtension
import io.github.novr.kawarimi.gradle.GenerateKawarimiSpecTask
import io.github.novr.kawarimi.gradle.KawarimiExtension
import io.github.novr.kawarimi.gradle.KawarimiGradlePlugin
import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.UnresolvedDependencyResult
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

/** Kept apart from the plugin class so that AGP types are only loaded in Android projects. */
internal object AndroidSupport {
    fun configure(project: Project, extension: KawarimiExtension) {
        val verifyAll =
            if (project.tasks.names.contains("verifyReleaseHasNoKawarimi")) {
                project.tasks.named("verifyReleaseHasNoKawarimi")
            } else {
                project.tasks.register("verifyReleaseHasNoKawarimi") { task ->
                    task.group = "verification"
                    task.description = "Fails if kawarimi is on any non-kawarimi variant classpath"
                }
            }
        val checkedVariants = project.objects.listProperty(String::class.java)
        verifyAll.configure { task ->
            task.doLast {
                check(checkedVariants.get().isNotEmpty()) { "No variant to verify: kawarimi.buildTypes covers every enabled build type" }
            }
        }
        val components = project.extensions.getByType(AndroidComponentsExtension::class.java)
        components.onVariants(components.selector().all()) { variant ->
            val capName = variant.name.replaceFirstChar { it.uppercase() }
            if (variant.buildType in extension.buildTypes.get()) {
                val name = "generate${capName}KawarimiSpec"
                val task = KawarimiGradlePlugin.registerGenerateTask(project, extension, name)
                // The kotlin-android plugin, unlike AGP's built-in Kotlin, only compiles generated directories of the Java sources.
                val sources =
                    if (project.pluginManager.hasPlugin("org.jetbrains.kotlin.android")) variant.sources.java else variant.sources.kotlin
                checkNotNull(sources) { "Kotlin is not enabled for variant ${variant.name}" }
                    .addGeneratedSourceDirectory(task, GenerateKawarimiSpecTask::outputDir)
            } else {
                val verifyTask =
                    project.tasks.register("verify${capName}VariantHasNoKawarimi", VerifyNoKawarimiTask::class.java) { task ->
                        task.group = "verification"
                        task.description = "Fails if kawarimi is on ${variant.name} classpaths"
                        task.variantName.set(variant.name)
                        task.violations.set(
                            project.provider {
                                listOf(variant.compileConfiguration, variant.runtimeConfiguration).flatMap(::findViolations)
                            },
                        )
                    }
                checkedVariants.add(variant.name)
                verifyAll.configure { it.dependsOn(verifyTask) }
            }
        }
    }

    private fun findViolations(configuration: Configuration): List<String> {
        val result = configuration.incoming.resolutionResult
        val unresolved = result.allDependencies.filterIsInstance<UnresolvedDependencyResult>()
        val errors = mutableListOf<String>()
        if (unresolved.isNotEmpty()) {
            errors += "unresolved on ${configuration.name}: $unresolved"
        }
        // moduleVersion also covers included builds, whose component id is a project, not a module.
        val found =
            result.allComponents
                .mapNotNull(ResolvedComponentResult::getModuleVersion)
                .filter { it.group == "io.github.novr.kawarimi" }
        if (found.isNotEmpty()) {
            errors += "kawarimi detected on ${configuration.name}: $found"
        }
        return errors
    }
}

@DisableCachingByDefault(because = "Verification task with no outputs")
internal abstract class VerifyNoKawarimiTask : DefaultTask() {
    @get:Input
    abstract val variantName: Property<String>

    @get:Input
    abstract val violations: ListProperty<String>

    @TaskAction
    fun verify() {
        val found = violations.get()
        check(found.isEmpty()) { found.joinToString("\n") }
    }
}
