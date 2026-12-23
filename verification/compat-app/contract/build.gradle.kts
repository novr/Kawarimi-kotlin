plugins {
    alias(libs.plugins.kotlin.jvm.min)
    alias(libs.plugins.kawarimi)
}

java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}

kotlin {
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
}

kawarimi {
    openApiFile.set(rootDir.resolve("../host-app/app/openapi.yaml"))
}

dependencies {
    testImplementation(libs.kawarimi.test.kit)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
    systemProperty("openapi", kawarimi.openApiFile.get().asFile.path)
}
