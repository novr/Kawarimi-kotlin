import kotlinx.validation.KotlinApiBuildTask
import kotlinx.validation.KotlinApiCompareTask
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    alias(libs.plugins.android.library)
    `maven-publish`
}

description = "In-process admin UI for Kawarimi mock rules"

android {
    namespace = "io.github.novr.kawarimi.henge"
    compileSdk = 37

    defaultConfig {
        minSdk = 21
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
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<Test> {
    useJUnitPlatform()
}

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
    outputApiFile.set(layout.buildDirectory.file("api/kawarimi-henge.api"))
    runtimeClasspath.from(apiToolClasspath)
}

tasks.register<KotlinApiCompareTask>("apiCheck") {
    group = "verification"
    projectApiFile.set(layout.projectDirectory.file("api/kawarimi-henge.api"))
    generatedApiFile.set(apiBuild.flatMap { it.outputApiFile })
}

tasks.register<org.gradle.api.tasks.Copy>("apiDump") {
    from(apiBuild)
    into("api")
}