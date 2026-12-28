package pup.app.mimir.desktop

import pup.app.mimir.domain.*

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.nio.file.*
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

@Serializable
data class RuntimeManifest(val schema: Int = 1, val platform: String, val files: Map<String, String>, val revisions: Map<String, String> = emptyMap())

class RuntimeBundle(root: Path = defaultRoot()) : ToolLocator {
    override val root: Path = SafeFiles.checked(root)
    companion object {
        fun platform(): String {
            val os = System.getProperty("os.name").lowercase()
            val arch = if (System.getProperty("os.arch").lowercase() in setOf("aarch64", "arm64")) "arm64" else "x64"
            return "${if (os.contains("win")) "windows" else if (os.contains("mac")) "macos" else "linux"}-$arch"
        }
        fun defaultRoot(): Path = System.getenv("MIMIR_RUNTIME")?.let { Path.of(it) }
            ?: System.getProperty("compose.application.resources.dir")?.let { Path.of(it) }
            ?: Path.of("runtime/bundles", platform())
    }
    override fun executable(name: String): Path {
        val suffix = if (System.getProperty("os.name").lowercase().contains("win")) ".exe" else ""
        return SafeFiles.inside(root, "bin/$name$suffix")
    }
    override fun python(): Path = SafeFiles.inside(root, if (System.getProperty("os.name").lowercase().contains("win")) "python/python.exe" else "python/bin/python3")
    fun required(tool: DesktopTool): List<Path> = when (tool) {
        DesktopTool.Chd, DesktopTool.ChdExtract, DesktopTool.ChdUpgrade -> listOf(executable("chdman"))
        DesktopTool.Rvz, DesktopTool.RvzRestore -> listOf(executable("dolphin-tool"))
        DesktopTool.Zcci -> listOf(executable("azahar-compress"))
        DesktopTool.Nsz, DesktopTool.Nsp, DesktopTool.Verify, DesktopTool.Extract, DesktopTool.Create -> listOf(python(), root.resolve("worker/nsz_worker.py"))
        else -> emptyList()
    }
    override fun availability(tool: DesktopTool): String? {
        if ((tool == DesktopTool.Rvz || tool == DesktopTool.RvzRestore) && platform().startsWith("windows")) {
            return "${tool.title} isn't available in the Windows version of Mimir yet."
        }
        val missing = required(tool).filterNot { Files.isRegularFile(it) }
        return if (missing.isEmpty()) null else "${tool.title} can't run: part of it is missing from this copy of Mimir. Reinstall Mimir, or download the latest version."
    }
    override fun validate(tool: DesktopTool, token: StopToken) {
        require(availability(tool) == null) { availability(tool).orEmpty() }
        if (required(tool).isEmpty()) return
        val manifestPath = root.resolve("manifest.json")
        require(Files.isRegularFile(manifestPath)) { "Mimir's bundled tools are incomplete. Reinstall Mimir, or download the latest version." }
        val manifest = Json.decodeFromString<RuntimeManifest>(Files.readString(manifestPath))
        require(manifest.schema == 1 && manifest.platform == platform()) { "This copy of Mimir was built for a different kind of computer. Download the version for yours." }
        for ((relative, hash) in manifest.files) {
            token.check(); val path = SafeFiles.inside(root, relative)
            require(SafeFiles.digest(path, token) == hash) { "A bundled tool failed its safety check ($relative). Reinstall Mimir to restore it." }
        }
        require(required(tool).all { root.relativize(it).toString().replace('\\', '/') in manifest.files }) { "Runtime manifest does not cover this converter." }
    }
}

