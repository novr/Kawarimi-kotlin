import kotlinx.validation.KotlinApiBuildTask
import kotlinx.validation.KotlinApiCompareTask
import org.gradle.api.artifacts.result.UnresolvedDependencyResult
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    alias(libs.plugins.android.library)
}

group = "io.github.novr.kawarimi"

android {
    namespace = "io.github.novr.kawarimi.okhttp"
    compileSdk = 37

    defaultConfig {
        minSdk = 24
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    explicitApi()
}

dependencies {
    api(project(":kawarimi-core"))
    compileOnly(libs.okhttp)

    testImplementation(libs.okhttp)
    testImplementation(libs.okhttp.mockwebserver3)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<Test> {
    useJUnitPlatform()
}

tasks.register("verifyOkHttpNotPublished") {
    group = "verification"
    description = "Fails if consumers of kawarimi-okhttp would receive OkHttp transitively"
    doLast {
        listOf("debugRuntimeClasspath", "releaseRuntimeClasspath").forEach { name ->
            val result = configurations.getByName(name).incoming.resolutionResult
            val unresolved = result.allDependencies.filterIsInstance<UnresolvedDependencyResult>()
            check(unresolved.isEmpty()) { "verifyOkHttpNotPublished: unresolved on $name: $unresolved" }
            val found = result.allComponents.mapNotNull { it.moduleVersion }.filter { it.group == "com.squareup.okhttp3" }
            check(found.isEmpty()) { "verifyOkHttpNotPublished: OkHttp on $name: $found" }
        }
        // compileOnlyApi reaches consumers through apiElements only.
        listOf("debugApiElements", "releaseApiElements").forEach { name ->
            val found = configurations.getByName(name).allDependencies.filter { it.group == "com.squareup.okhttp3" }
            check(found.isEmpty()) { "verifyOkHttpNotPublished: OkHttp on $name: $found" }
        }
    }
}

// The binary-compatibility-validator plugin does not detect AGP's built-in Kotlin, so its tasks are wired by hand.
val apiToolClasspath = configurations.create("apiToolClasspath") {
    isCanBeConsumed = false
}

dependencies {
    apiToolClasspath(libs.asm)
    apiToolClasspath(libs.asm.tree)
    apiToolClasspath(libs.kotlin.metadata.jvm)
}

val apiBuild = tasks.register<KotlinApiBuildTask>("apiBuild") {
    inputClassesDirs.from(tasks.named<KotlinCompile>("compileReleaseKotlin").flatMap { it.destinationDirectory })
    outputApiFile.set(layout.buildDirectory.file("api/kawarimi-okhttp.api"))
    runtimeClasspath.from(apiToolClasspath)
}

tasks.register<KotlinApiCompareTask>("apiCheck") {
    group = "verification"
    projectApiFile.set(layout.projectDirectory.file("api/kawarimi-okhttp.api"))
    generatedApiFile.set(apiBuild.flatMap { it.outputApiFile })
}

tasks.register<Copy>("apiDump") {
    from(apiBuild)
    into("api")
}
