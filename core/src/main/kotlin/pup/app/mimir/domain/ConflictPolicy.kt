package pup.app.mimir.domain

import kotlinx.serialization.Serializable

/** What to do when a tool's output already exists. The user picks one in Settings or on the tool screen. */
@Serializable
enum class ConflictPolicy(val label: String, val help: String) {
    Ask("Ask each time", "Existing outputs are listed and left unticked. Tick the ones you want to replace."),
    Skip("Skip", "Games whose output already exists are left out of the preview."),
    Overwrite("Overwrite", "Existing outputs are ticked and replaced after the new file is verified. The old file is kept as a backup until then."),
    KeepBoth("Keep both", "The new file gets a number, such as \"Game (2).chd\", and the old one is not touched.");

    companion object {
        /**
         * The first name that is free: "Game.chd" becomes "Game (2).chd", then "Game (3).chd".
         * [isFolder] matters because a folder called "Game v1.2" has no extension to keep at the end.
         * [taken] says whether a name is already in use (on disk, or planned by this scan).
         */
        fun keepBothName(fileName: String, isFolder: Boolean, taken: (String) -> Boolean): String {
            val dot = fileName.lastIndexOf('.')
            val hasExtension = !isFolder && dot > 0
            val stem = if (hasExtension) fileName.substring(0, dot) else fileName
            val extension = if (hasExtension) fileName.substring(dot) else ""
            var number = 2
            while (true) {
                val candidate = "$stem ($number)$extension"
                if (!taken(candidate)) return candidate
                number++
            }
        }
    }
}
