pluginManagement {
    repositories {
        maven("../../build/staging-repo")
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven("../../build/staging-repo")
        google()
        mavenCentral()
    }
    versionCatalogs {
        create("libs") {
            from(files("../../gradle/libs.versions.toml"))
            val properties = java.util.Properties()
            file("../../gradle.properties").inputStream().use(properties::load)
            version("kawarimi", providers.gradleProperty("kawarimiVersion").orNull ?: properties.getProperty("version"))
            plugin("kawarimi", "io.github.novr.kawarimi").versionRef("kawarimi")
            plugin("android-application-min", "com.android.application").versionRef("agp-min")
            plugin("kotlin-android-min", "org.jetbrains.kotlin.android").versionRef("kotlin-min")
            plugin("kotlin-jvm-min", "org.jetbrains.kotlin.jvm").versionRef("kotlin-min")
            library("kawarimi-okhttp", "io.github.novr.kawarimi", "kawarimi-okhttp").versionRef("kawarimi")
            library("kawarimi-henge", "io.github.novr.kawarimi", "kawarimi-henge").versionRef("kawarimi")
            library("kawarimi-test-kit", "io.github.novr.kawarimi", "kawarimi-test-kit").versionRef("kawarimi")
            library("okhttp-mockwebserver-min", "com.squareup.okhttp3", "mockwebserver").versionRef("okhttp-min")
        }
    }
}

rootProject.name = "kawarimi-compat-app-fixture"

include(":app")
include(":contract")
