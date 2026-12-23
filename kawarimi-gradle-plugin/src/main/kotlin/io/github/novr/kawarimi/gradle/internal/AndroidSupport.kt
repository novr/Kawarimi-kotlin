package io.github.novr.kawarimi.gradle.internal

import com.android.build.api.variant.AndroidComponentsExtension
import io.github.novr.kawarimi.gradle.GenerateKawarimiSpecTask
import io.github.novr.kawarimi.gradle.KawarimiExtension
import io.github.novr.kawarimi.gradle.KawarimiGradlePlugin
import org.gradle.api.Project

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
    }
}
