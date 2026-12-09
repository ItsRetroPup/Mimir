package pup.app.mimir.domain

import kotlinx.serialization.json.*
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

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
