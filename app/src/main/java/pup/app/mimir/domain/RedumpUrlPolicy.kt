package pup.app.mimir.domain

import java.net.URL

/** Which addresses Mimir may fetch DATs from, including every hop of a redirect. */
internal object RedumpUrlPolicy {
    const val MAX_REDIRECTS = 5
    private val hosts = setOf("redump.info", "www.redump.info")

    fun isAllowed(url: URL): Boolean =
        url.protocol == "https" && url.host.lowercase() in hosts && url.userInfo == null && (url.port == -1 || url.port == 443)

    /** The redirect target, or null if the Location header is missing, malformed, or leaves Redump. */
    fun redirectTarget(current: URL, location: String?): URL? {
        if (location.isNullOrBlank()) return null
        val next = runCatching { URL(current, location.trim()) }.getOrNull() ?: return null
        return next.takeIf(::isAllowed)
    }
}
