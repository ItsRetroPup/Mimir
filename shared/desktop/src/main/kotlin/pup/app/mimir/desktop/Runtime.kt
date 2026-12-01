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

class RuntimeBundle(root: Path = defaultRoot()) {
    val root: Path = SafeFiles.checked(root)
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
    fun executable(name: String): Path {
        val suffix = if (System.getProperty("os.name").lowercase().contains("win")) ".exe" else ""
        return SafeFiles.inside(root, "bin/$name$suffix")
    }
    fun python(): Path = SafeFiles.inside(root, if (System.getProperty("os.name").lowercase().contains("win")) "python/python.exe" else "python/bin/python3")
    fun required(tool: DesktopTool): List<Path> = when (tool) {
        DesktopTool.Chd -> listOf(executable("chdman"))
        DesktopTool.Rvz -> listOf(executable("dolphin-tool"))
        DesktopTool.Zcci -> listOf(executable("azahar-compress"))
        DesktopTool.Nsz, DesktopTool.Nsp, DesktopTool.Verify, DesktopTool.Extract, DesktopTool.Create -> listOf(python(), root.resolve("worker/nsz_worker.py"))
        else -> emptyList()
    }
    fun availability(tool: DesktopTool): String? {
        val missing = required(tool).filterNot { Files.isRegularFile(it) }
        return if (missing.isEmpty()) null else "${tool.title} can't run: part of it is missing from this copy of Mimir. Reinstall Mimir, or download the latest version."
    }
    fun validate(tool: DesktopTool, token: StopToken) {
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

class ProcessRunner {
    fun run(command: List<String>, directory: Path, token: StopToken, progress: (Float?, String) -> Unit, env: Map<String, String> = emptyMap(), input: String? = null): String {
        token.check()
        val builder = ProcessBuilder(command).directory(directory.toFile()).redirectErrorStream(true)
        builder.environment().putAll(env)
        val process = builder.start()
        process.outputStream.bufferedWriter().use { if (input != null) { it.write(input); it.newLine() } }
        val log = StringBuilder()
        val reader = thread(isDaemon = true, name = "converter-output") {
            // Character chunks handle both newline and carriage-return progress without unbounded lines.
            process.inputStream.reader().use { input ->
                val buffer = CharArray(2048)
                var pending = ""
                while (true) {
                    val n = input.read(buffer); if (n < 0) break
                    val chunk = String(buffer, 0, n)
                    synchronized(log) { log.append(chunk); if (log.length > 16384) log.delete(0, log.length - 16384) }
                    pending = (pending + chunk).takeLast(8192)
                    val lines = pending.split('\r', '\n'); pending = lines.last()
                    for (line in lines.dropLast(1)) {
                        val event = runCatching { Json.parseToJsonElement(line).jsonObject }.getOrNull()
                        if (event?.get("event")?.jsonPrimitive?.content == "progress") {
                            progress(event["value"]?.jsonPrimitive?.floatOrNull, "Converting")
                        } else {
                            Regex("""(\d+(?:\.\d+)?)%""").find(line)?.groupValues?.get(1)?.toFloatOrNull()?.let { progress((it / 100).coerceIn(0f, 1f), "Converting") }
                        }
                    }
                }
            }
        }
        try {
            while (!process.waitFor(100, TimeUnit.MILLISECONDS)) token.check()
            token.check(); reader.join(3000)
            val output = synchronized(log) { log.toString() }
            require(process.exitValue() == 0) { "Converter exited with code ${process.exitValue()}.\n${output.takeLast(4000)}" }
            return output
        } finally {
            val children = if (process.isAlive) runCatching { process.descendants().toList().reversed() }.getOrDefault(emptyList()) else emptyList()
            children.forEach { it.destroyForcibly() }
            if (process.isAlive) { process.destroy(); if (!process.waitFor(500, TimeUnit.MILLISECONDS)) process.destroyForcibly() }
            process.inputStream.close()
            reader.join(1000)
        }
    }
}
