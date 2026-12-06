package pup.app.mimir.domain

/**
 * Decides the file name a stored DAT lives under.
 *
 * The name used to be just the system, so a Redump DAT and a No-Intro DAT for the same system
 * (or any second DAT for it) replaced each other. The name now is provider + system: different
 * providers sit side by side, while a newer DAT from the same provider still replaces the old one.
 */
internal object DatStorageKey {
    /** "redump", "no-intro" or "other", judged from the DAT's own header first and the source label second. */
    fun provider(head: ByteArray, source: String): String {
        val text = (String(head, 0, minOf(head.size, 4096), Charsets.UTF_8) + " " + source).lowercase()
        return when {
            "redump" in text -> "redump"
            "no-intro" in text || "datomatic" in text -> "no-intro"
            else -> "other"
        }
    }

    /** File name without extension, e.g. "redump - Sony - PlayStation". */
    fun stem(provider: String, system: String): String = "$provider - ${LibraryNaming.safeName(system)}".take(120)

    /** The name DATs were stored under before providers were part of it. */
    fun legacyStem(system: String): String = LibraryNaming.safeName(system).take(120)
}
