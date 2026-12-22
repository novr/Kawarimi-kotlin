import org.gradle.api.artifacts.result.UnresolvedDependencyResult

plugins {
    alias(libs.plugins.android.application)
    id("io.github.novr.kawarimi")
}

android {
    namespace = "io.github.novr.kawarimi.fixture"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.novr.kawarimi.fixture"
        minSdk = 24
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kawarimi {
    openApiFile.set(layout.projectDirectory.file("openapi.yaml"))
    packageName.set("io.github.novr.kawarimi.fixture")
}

val injectKawarimiIntoRelease =
    providers.gradleProperty("injectKawarimiIntoRelease").map { it.toBoolean() }.orElse(false)

dependencies {
    implementation(libs.okhttp)
    if (injectKawarimiIntoRelease.get()) {
        implementation("io.github.novr.kawarimi:kawarimi-okhttp")
    } else {
        debugImplementation("io.github.novr.kawarimi:kawarimi-okhttp")
    }
    testImplementation("io.github.novr.kawarimi:kawarimi-test-kit")
    testImplementation(libs.okhttp.mockwebserver3)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<Test> {
    useJUnitPlatform()
}

tasks.register("verifyReleaseHasNoKawarimi") {
    group = "verification"
    description = "Fails if kawarimi is on a release classpath"
    doLast {
        listOf("releaseCompileClasspath", "releaseRuntimeClasspath").forEach { name ->
            val result = configurations.getByName(name).incoming.resolutionResult
            val unresolved = result.allDependencies.filterIsInstance<UnresolvedDependencyResult>()
            check(unresolved.isEmpty()) { "unresolved on $name: $unresolved" }
            // moduleVersion also covers included builds, whose component id is a project, not a module.
            val found = result.allComponents.mapNotNull { it.moduleVersion }.filter { it.group == "io.github.novr.kawarimi" }
            check(found.isEmpty()) { "kawarimi detected on $name: $found" }
        }
    }
}
