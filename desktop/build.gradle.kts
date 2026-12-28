import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import groovy.json.JsonSlurper
import groovy.json.JsonOutput
import java.security.MessageDigest
plugins {
    kotlin("jvm")
    kotlin("plugin.compose")
    kotlin("plugin.serialization")
    id("org.jetbrains.compose")
}
kotlin { jvmToolchain(17) }
dependencies {
    implementation(project(":core"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("org.tukaani:xz:1.10")
    testImplementation("junit:junit:4.13.2")
}
// Writes the shared version into version.properties so the app can show it and compare it with releases.
tasks.processResources {
    inputs.property("version", project.version.toString())
    filesMatching("version.properties") { expand("version" to project.version.toString()) }
}
compose.desktop {
    application {
        mainClass = "pup.app.mimir.desktop.MainKt"
        jvmArgs += listOf("-Xmx2g")
        nativeDistributions {
            appResourcesRootDir.set(project.file("../runtime/bundles"))
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "Mimir"
            packageVersion = project.version.toString()
            description = "Prepare, organise and compress your ROM library"
            vendor = "RetroPup"
            licenseFile.set(rootProject.file("LICENSE"))
            modules("java.desktop", "java.net.http", "java.management", "jdk.unsupported")
            macOS {
                // Compose's macOS packager requires a positive major version (1.5.0 is fine; 0.x.y would not be).
                packageVersion = project.version.toString()
                iconFile.set(project.file("icons/mimir.icns"))
                bundleID = "pup.app.mimir.desktop"
                signing {
                    sign.set(providers.environmentVariable("MIMIR_MAC_SIGN").map { it == "true" }.orElse(false))
                    identity.set(providers.environmentVariable("MIMIR_MAC_IDENTITY"))
                }
            }
            windows { iconFile.set(project.file("icons/mimir.ico")); menuGroup = "Mimir"; shortcut = true; upgradeUuid = "b0c2de25-1815-4ab3-95c8-98e27fd310b0" }
            linux { iconFile.set(project.file("icons/mimir.png")); packageName = "mimir"; debMaintainer = "ItsRetroPup" }
        }
    }
}

// Include backend changes in installer inputs and finalize the copied runtime, not just the
// source bundle: jpackage changes native signatures and drops resource executable modes.
tasks.matching { it.name in setOf("createDistributable", "createReleaseDistributable") }.configureEach {
    inputs.dir(rootProject.file("runtime/bundles"))
    doLast {
        val os = System.getProperty("os.name").lowercase()
        val variant = if (name == "createReleaseDistributable") "main-release" else "main"
        val appRoot = layout.buildDirectory.dir("compose/binaries/$variant/app").get().asFile
        val image = appRoot.resolve(if (os.contains("mac")) "Mimir.app" else "Mimir")
        val executable = if (os.contains("win")) "chdman.exe" else "chdman"
        val manifest = image.walkTopDown().firstOrNull {
            it.isFile && it.name == "manifest.json" && it.parentFile.resolve("bin/$executable").isFile
        }
        if (manifest != null) {
            val resources = manifest.parentFile
            if (!os.contains("win")) {
                listOf(resources.resolve("bin"), resources.resolve("python/bin")).forEach { directory ->
                    directory.listFiles()?.filter { it.isFile }?.forEach { file ->
                        check(file.setExecutable(true, false)) { "Cannot restore executable permission: $file" }
                    }
                }
            }
            if (os.contains("mac")) {
                // Hash the final packaged bytes, then reseal the app over the new manifest.
                @Suppress("UNCHECKED_CAST")
                val document = JsonSlurper().parse(manifest) as MutableMap<String, Any?>
                val hashes = sortedMapOf<String, String>()
                resources.walkTopDown().filter { it.isFile && it != manifest }.forEach { file ->
                    val digest = MessageDigest.getInstance("SHA-256")
                    file.inputStream().use { input ->
                        val buffer = ByteArray(1024 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            digest.update(buffer, 0, count)
                        }
                    }
                    hashes[file.relativeTo(resources).invariantSeparatorsPath] = digest.digest().joinToString("") { "%02x".format(it) }
                }
                document["files"] = hashes
                manifest.writeText(JsonOutput.prettyPrint(JsonOutput.toJson(document)) + "\n")
                val identity = if (System.getenv("MIMIR_MAC_SIGN") == "true") System.getenv("MIMIR_MAC_IDENTITY") ?: "-" else "-"
                // Gradle 9 removed project.exec, so run codesign directly and fail the build if it fails.
                val codesign = ProcessBuilder("codesign", "--force", "--sign", identity, image.absolutePath)
                    .inheritIO().start().waitFor()
                check(codesign == 0) { "codesign failed with exit code $codesign" }
            }
        }
    }
}

// The Vita and PS4 title lists live with the Android app. Desktop copies them at build time (into the jar's
// "shortcuts" folder) so there is one copy of each list to keep up to date.
val sharedShortcutData = tasks.register<Copy>("sharedShortcutData") {
    from(rootProject.file("app/src/main/assets")) { include("vita_shortcuts.tsv", "ps4_titles.csv") }
    into(layout.buildDirectory.dir("generated/shortcuts/shortcuts"))
}
sourceSets.main { resources.srcDir(layout.buildDirectory.dir("generated/shortcuts")) }
tasks.processResources { dependsOn(sharedShortcutData) }
