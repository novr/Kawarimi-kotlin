plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.binary.compatibility.validator)
    `java-gradle-plugin`
    `maven-publish`
}

description = "Generates default mock responses from an OpenAPI document"

kotlin {
    explicitApi()
}

gradlePlugin {
    plugins {
        create("kawarimi") {
            id = "io.github.novr.kawarimi"
            displayName = "kawarimi"
            description = project.description
            implementationClass = "io.github.novr.kawarimi.gradle.KawarimiGradlePlugin"
        }
    }
}

dependencies {
    compileOnly(libs.android.gradle.api)
    implementation(project(":kawarimi-openapi"))
    implementation(libs.kotlinx.serialization.json)

    testImplementation(gradleTestKit())
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
    systemProperty("kotlinVersion", libs.versions.kotlin.asProvider().get())
}
