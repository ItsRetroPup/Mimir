plugins {
    id("com.android.application") version "8.13.2" apply false
    id("com.chaquo.python") version "17.0.0" apply false
    id("org.jetbrains.kotlin.android") version "2.2.20" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.20" apply false
    id("org.jetbrains.kotlin.jvm") version "2.2.20" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.2.20" apply false
    id("org.jetbrains.compose") version "1.9.1" apply false
}

// Android and Desktop share one version, set in gradle.properties (mimirVersion).
configure(subprojects.filter { it.name == "core" || it.name == "desktop" }) {
    group = "pup.app.mimir"
    version = property("mimirVersion").toString()
}
