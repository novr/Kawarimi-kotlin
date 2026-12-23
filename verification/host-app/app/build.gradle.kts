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
        create("beta") { matchingFallbacks += "release" }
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
        debugImplementation("io.github.novr.kawarimi:kawarimi-henge")
    }
    testImplementation("io.github.novr.kawarimi:kawarimi-test-kit")
    testImplementation(libs.okhttp.mockwebserver3)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<Test> {
    useJUnitPlatform()
}
