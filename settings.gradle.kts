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

// Shared domain code (planners, scanner, patchers, work queue) used by both apps.
include(":core")
// The desktop app (Compose Desktop for macOS, Windows and Linux).
include(":desktop")
