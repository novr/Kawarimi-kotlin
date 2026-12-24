import kotlinx.validation.KotlinApiBuildTask
import kotlinx.validation.KotlinApiCompareTask
import org.gradle.api.artifacts.result.UnresolvedDependencyResult
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    alias(libs.plugins.android.library)
    `maven-publish`
}

description = "OkHttp interceptor that answers requests from kawarimi rules"

android {
    namespace = "io.github.novr.kawarimi.okhttp"
    compileSdk = 37

    defaultConfig {
        minSdk = 21
        // No Android API is used; AGP would otherwise require consumers to use our compileSdk.
        aarMetadata.minCompileSdk = 21
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    publishing {
        singleVariant("release") { withSourcesJar() }
    }
}

// Maven Central requires a javadoc jar.
val emptyJavadocJar = tasks.register<Jar>("emptyJavadocJar") {
    archiveClassifier.set("javadoc")
}

publishing {
    publications.create<MavenPublication>("maven") {
        afterEvaluate { from(components["release"]) }
        artifact(emptyJavadocJar)
    }
}

kotlin {
    explicitApi()
    coreLibrariesVersion = libs.versions.kotlin.min.get()
}

dependencies {
    api(project(":kawarimi-core"))
    compileOnly(libs.okhttp.min)
    implementation(libs.kotlinx.serialization.json)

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
            val reader = result.allComponents.mapNotNull { it.moduleVersion }.filter { it.name == "kawarimi-openapi" }
            check(reader.isEmpty()) { "verifyOkHttpNotPublished: the build-time OpenAPI reader is on $name" }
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
