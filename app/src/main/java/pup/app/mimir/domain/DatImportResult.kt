package pup.app.mimir.domain

/** What a folder import did: new DATs, DATs that replaced an existing one, and files that could not be used. */
internal data class DatImportResult(val added: Int = 0, val replaced: Int = 0, val rejected: Int = 0) {
    operator fun plus(other: DatImportResult) = DatImportResult(added + other.added, replaced + other.replaced, rejected + other.rejected)
    fun summary(): String = "DATs added: $added, replaced: $replaced, rejected: $rejected"
}
