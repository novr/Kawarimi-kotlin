plugins {
    alias(libs.plugins.kotlin.jvm)
    `maven-publish`
}

description = "Internal OpenAPI reader of kawarimi-kotlin; not a stable API"

kotlin {
    explicitApi()
}

dependencies {
    api(project(":kawarimi-core"))
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.snakeyaml.engine)

    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
}
