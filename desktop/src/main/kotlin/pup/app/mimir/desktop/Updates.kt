package pup.app.mimir.desktop

import kotlinx.serialization.json.*
import java.net.URI
import java.net.http.*
import java.time.Duration

data class AvailableUpdate(val version: String, val notes: String, val url: String)
object Updates {
    const val VERSION = "0.1.0"
    fun check(repository: String, skipped: String): AvailableUpdate? {
        require(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+").matches(repository))
        val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build()
        val request = HttpRequest.newBuilder(URI("https://api.github.com/repos/$repository/releases/latest"))
            .timeout(Duration.ofSeconds(12)).header("Accept", "application/vnd.github+json").header("User-Agent", "Mimir-Desktop/$VERSION").GET().build()
        val response = client.send(request, HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() == 404) return null
        require(response.statusCode() == 200) { "Update check could not reach GitHub (${response.statusCode()})." }
        val release = Json.parseToJsonElement(response.body()).jsonObject
        val version = release.getValue("tag_name").jsonPrimitive.content.removePrefix("v")
        if (version == skipped || !newer(version, VERSION)) return null
        val platform = RuntimeBundle.platform()
        val asset = release["assets"]?.jsonArray?.firstOrNull {
            val name = it.jsonObject["name"]?.jsonPrimitive?.content.orEmpty().lowercase()
            platform in name && (name.endsWith(".dmg") || name.endsWith(".msi") || name.endsWith(".tar.gz"))
        }?.jsonObject?.get("browser_download_url")?.jsonPrimitive?.content
        return AvailableUpdate(version, release["body"]?.jsonPrimitive?.content.orEmpty(), asset ?: release.getValue("html_url").jsonPrimitive.content)
    }
    internal fun newer(candidate: String, current: String): Boolean {
        if (!Regex("\\d+\\.\\d+\\.\\d+").matches(candidate)) return false
        return candidate.split('.').map { it.toInt() }.zip(current.split('.').map { it.toInt() }).firstOrNull { it.first != it.second }?.let { it.first > it.second } ?: false
    }
}
