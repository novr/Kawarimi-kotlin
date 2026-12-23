import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinBaseExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.binary.compatibility.validator) apply false
}

val oldestKotlin = libs.versions.kotlin.min.get()

subprojects {
    group = "io.github.novr.kawarimi"

    // Gradle 9 and AGP 8 both need Java 17, so only the plugin can require it.
    val javaVersion = if (name == "kawarimi-gradle-plugin") "17" else "11"

    tasks.withType<KotlinCompile>().configureEach {
        compilerOptions {
            allWarningsAsErrors.set(true)
            jvmTarget.set(JvmTarget.fromTarget(javaVersion))
            languageVersion.set(KotlinVersion.fromVersion(oldestKotlin.substringBeforeLast('.')))
            apiVersion.set(languageVersion)
            freeCompilerArgs.add("-Xsuppress-version-warnings")
        }
    }

    pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
        extensions.configure<KotlinBaseExtension> { coreLibrariesVersion = oldestKotlin }
        extensions.configure<JavaPluginExtension> {
            sourceCompatibility = JavaVersion.toVersion(javaVersion)
            targetCompatibility = JavaVersion.toVersion(javaVersion)
            withSourcesJar()
            withJavadocJar()
        }
        tasks.withType<KotlinCompile>().configureEach {
            compilerOptions.freeCompilerArgs.add("-Xjdk-release=$javaVersion")
        }
        pluginManager.withPlugin("maven-publish") {
            // java-gradle-plugin creates its own publications.
            if (!pluginManager.hasPlugin("java-gradle-plugin")) {
                extensions.configure<PublishingExtension> {
                    publications.create<MavenPublication>("maven") { from(components["java"]) }
                }
            }
        }
    }

    pluginManager.withPlugin("maven-publish") {
        pluginManager.apply("signing")
        extensions.configure<PublishingExtension> {
            repositories.maven {
                name = "staging"
                url = uri(rootProject.layout.buildDirectory.dir("staging-repo"))
            }
            publications.withType<MavenPublication>().configureEach {
                pom {
                    name.set(project.name)
                    description.set(provider { project.description })
                    url.set("https://github.com/novr/Kawarimi-kotlin")
                    licenses {
                        license {
                            name.set("Apache-2.0")
                            url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                        }
                    }
                    developers {
                        developer {
                            id.set("novr")
                            name.set("novr")
                            url.set("https://github.com/novr")
                        }
                    }
                    scm {
                        url.set("https://github.com/novr/Kawarimi-kotlin")
                        connection.set("scm:git:https://github.com/novr/Kawarimi-kotlin.git")
                        developerConnection.set("scm:git:ssh://git@github.com/novr/Kawarimi-kotlin.git")
                    }
                }
            }
        }
        val signingKey = providers.gradleProperty("signingKey").orNull
        extensions.configure<SigningExtension> {
            isRequired = signingKey != null
            if (signingKey != null) {
                useInMemoryPgpKeys(signingKey, providers.gradleProperty("signingPassword").orNull.orEmpty())
                sign(extensions.getByType<PublishingExtension>().publications)
            }
        }
    }
}
