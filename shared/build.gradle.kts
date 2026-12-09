plugins {
    kotlin("jvm") version "2.2.20" apply false
    kotlin("plugin.compose") version "2.2.20" apply false
    kotlin("plugin.serialization") version "2.2.20" apply false
    id("org.jetbrains.compose") version "1.9.1" apply false
}
allprojects { group = "pup.app.mimir"; version = "0.1.0" }
