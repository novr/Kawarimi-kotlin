plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.binary.compatibility.validator)
    `java-gradle-plugin`
}

group = "io.github.novr.kawarimi"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    explicitApi()
}

gradlePlugin {
    plugins {
        create("kawarimi") {
            id = "io.github.novr.kawarimi"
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
}
