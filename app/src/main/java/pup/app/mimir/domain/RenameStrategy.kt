package pup.app.mimir.domain

/** Decides which library moves can be a cheap in-place rename instead of copy, verify and delete. */
internal object RenameStrategy {
    /**
     * True when both paths are in the same folder and only the file name changes. Folder names are
     * compared exactly: a differently-cased folder would be a different move on some providers.
     * Case-only name changes are not renames here either; the caller rejects those separately.
     */
    fun isSameFolderRename(source: String, target: String): Boolean =
        RelativePaths.parentOf(source) == RelativePaths.parentOf(target) &&
            RelativePaths.nameOf(source) != RelativePaths.nameOf(target) &&
            RelativePaths.nameOf(target).isNotBlank()
}
