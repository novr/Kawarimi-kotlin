plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.binary.compatibility.validator)
    `maven-publish`
}

description = "JVM checks of kawarimi rules and scenarios against OpenAPI"

kotlin {
    explicitApi()
}

dependencies {
    api(project(":kawarimi-core"))
    implementation(project(":kawarimi-openapi"))
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
}