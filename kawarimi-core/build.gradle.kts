import org.gradle.api.artifacts.result.UnresolvedDependencyResult


plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.binary.compatibility.validator)
}

group = "io.github.novr.kawarimi"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    explicitApi()
}

dependencies {
    implementation(libs.kotlin.stdlib)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
}

// Registered here, not in the root project: Gradle only allows a project to resolve its own configurations.
tasks.register("verifyCorePurity") {
    group = "verification"
    description = "Fails if kawarimi-core depends on anything but the Kotlin stdlib"
    doLast {
        listOf("compileClasspath", "runtimeClasspath").forEach { name ->
            val result = configurations.getByName(name).incoming.resolutionResult
            val unresolved = result.allDependencies.filterIsInstance<UnresolvedDependencyResult>()
            check(unresolved.isEmpty()) { "verifyCorePurity: unresolved on $name: $unresolved" }
            val unexpected =
                result.allComponents.filter { it != result.root }.mapNotNull { it.moduleVersion }.filterNot {
                    (it.group == "org.jetbrains.kotlin" && it.name.startsWith("kotlin-stdlib")) ||
                        (it.group == "org.jetbrains" && it.name == "annotations")
                }
            check(unexpected.isEmpty()) { "verifyCorePurity: unexpected on $name: $unexpected" }
        }
    }
}
