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

rootProject.name = "Mimir"
include(":app")

// Shared domain code (planners, scanner, patchers) lives in the Mimir-Desktop repo, pulled in as a git submodule.
include(":core")
project(":core").projectDir = file("shared/core")
