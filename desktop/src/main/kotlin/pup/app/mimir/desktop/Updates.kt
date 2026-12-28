package pup.app.mimir.desktop

import kotlinx.serialization.json.*
import java.net.URI
import java.net.http.*
import java.time.Duration

data class AvailableUpdate(val version: String, val notes: String, val url: String)
object Updates {
    /** Shared with Android: Gradle writes `mimirVersion` into version.properties at build time. */
    val VERSION: String = Updates::class.java.getResourceAsStream("/version.properties")
        ?.use { java.util.Properties().apply { load(it) }.getProperty("version") } ?: "0.0.0"
    const val TAG_PREFIX = "v"
    fun check(repository: String, skipped: String): AvailableUpdate? {
        require(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+").matches(repository))
        val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build()
        val request = HttpRequest.newBuilder(URI("https://api.github.com/repos/$repository/releases?per_page=30"))
            .timeout(Duration.ofSeconds(12)).header("Accept", "application/vnd.github+json").header("User-Agent", "Mimir-Desktop/$VERSION").GET().build()
        val response = client.send(request, HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() == 404) return null
        require(response.statusCode() == 200) { "Update check could not reach GitHub (${response.statusCode()})." }
        // One release (tag vX.Y.Z) holds the Android APK and every desktop installer. Older releases only
        // have an APK, so take the newest published release that has an installer for this platform.
        val platform = RuntimeBundle.platform()
        fun installer(release: JsonObject) = release["assets"]?.jsonArray?.firstOrNull {
            isInstaller(it.jsonObject["name"]?.jsonPrimitive?.content.orEmpty(), platform)
        }?.jsonObject?.get("browser_download_url")?.jsonPrimitive?.content
        val release = Json.parseToJsonElement(response.body()).jsonArray.map { it.jsonObject }.firstOrNull {
            it["draft"]?.jsonPrimitive?.boolean != true && it["prerelease"]?.jsonPrimitive?.boolean != true &&
                it.getValue("tag_name").jsonPrimitive.content.startsWith(TAG_PREFIX) && installer(it) != null
        } ?: return null
        val version = release.getValue("tag_name").jsonPrimitive.content.removePrefix(TAG_PREFIX)
        if (version == skipped || !newer(version, VERSION)) return null
        val asset = installer(release)
        return AvailableUpdate(version, release["body"]?.jsonPrimitive?.content.orEmpty(), asset ?: release.getValue("html_url").jsonPrimitive.content)
    }
    /** Releases also hold source code archives named after each platform, so the name must start with "Mimir-". */
    internal fun isInstaller(fileName: String, platform: String): Boolean {
        val name = fileName.lowercase()
        return name.startsWith("mimir-") && platform in name && (name.endsWith(".dmg") || name.endsWith(".msi") || name.endsWith(".tar.gz"))
    }
    internal fun newer(candidate: String, current: String): Boolean {
        if (!Regex("\\d+\\.\\d+\\.\\d+").matches(candidate)) return false
        return candidate.split('.').map { it.toInt() }.zip(current.split('.').map { it.toInt() }).firstOrNull { it.first != it.second }?.let { it.first > it.second } ?: false
    }
}
