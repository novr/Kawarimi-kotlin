pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "kawarimi-kotlin"

include(":kawarimi-core")
include(":kawarimi-okhttp")
include(":kawarimi-openapi")
include(":kawarimi-test-kit")
include(":kawarimi-gradle-plugin")
include(":kawarimi-henge")