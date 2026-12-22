package io.github.novr.kawarimi.gradle

import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class KawarimiExtensionTest {
    private val extension =
        ProjectBuilder.builder().build().run {
            pluginManager.apply(KawarimiGradlePlugin::class.java)
            extensions.getByType(KawarimiExtension::class.java)
        }

    @Test
    fun addedBuildTypeKeepsDebug() {
        extension.buildTypes.add("staging")
        assertEquals(setOf("debug", "staging"), extension.buildTypes.get())
    }

    @Test
    fun buildTypesCanBeReplaced() {
        extension.buildTypes.set(setOf("staging"))
        assertEquals(setOf("staging"), extension.buildTypes.get())
    }
}
