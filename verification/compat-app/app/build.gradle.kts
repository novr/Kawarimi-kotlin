plugins {
    alias(libs.plugins.android.application.min)
    alias(libs.plugins.kotlin.android.min)
    alias(libs.plugins.kawarimi)
}

val hostApp = rootDir.resolve("../host-app/app")

android {
    namespace = "io.github.novr.kawarimi.fixture"
    compileSdk = 35
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "io.github.novr.kawarimi.fixture"
        minSdk = 21
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    sourceSets {
        getByName("main") {
            manifest.srcFile(hostApp.resolve("src/main/AndroidManifest.xml"))
            kotlin.srcDir(hostApp.resolve("src/main/kotlin"))
        }
        getByName("debug").kotlin.srcDir(hostApp.resolve("src/debug/kotlin"))
        getByName("release").kotlin.srcDir(hostApp.resolve("src/release/kotlin"))
    }
}

kotlin {
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
}

kawarimi {
    openApiFile.set(hostApp.resolve("openapi.yaml"))
    packageName.set("io.github.novr.kawarimi.fixture")
}

dependencies {
    implementation(libs.okhttp.min)
    debugImplementation(libs.kawarimi.okhttp)
    debugImplementation(libs.kawarimi.henge)
    testImplementation(libs.okhttp.mockwebserver.min)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<Test> {
    useJUnitPlatform()
}
