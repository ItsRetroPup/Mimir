package pup.app.mimir.domain

/** The result of merging a multi-file CUE sheet: the new sheet text and the track files to join, in order. */
class MergedCue(val text: String, val files: List<String>)

/**
 * Joins a CUE sheet that points at one BIN per track into a sheet that points at a single BIN.
 *
 * A CUE sheet says where each track starts, as a time inside its FILE (INDEX 01 00:02:00).
 * When the files are glued end to end, every later file starts further into the new BIN,
 * so each INDEX time must move forward by the size of the files before it. That is all this does.
 * It never touches the disc data itself, so it is pure text work and easy to test.
 */
object CueMerger {
    private const val FRAMES_PER_SECOND = 75
    private val fileLine = Regex("""(?i)^(\s*)FILE\s+(?:"([^"]+)"|(\S+))\s+(\S+)\s*$""")
    private val trackLine = Regex("""(?i)^\s*TRACK\s+\d+\s+(\S+)""")
    private val indexLine = Regex("""(?i)^(\s*INDEX\s+\d+\s+)(\d+):(\d{2}):(\d{2})(\s*)$""")

    /** Bytes per sector for a CUE track mode, or null when the mode is not one we know. */
    fun sectorSize(mode: String): Int? = when (mode.uppercase()) {
        "AUDIO", "MODE1/2352", "MODE2/2352", "CDI/2352" -> 2352
        "MODE1/2048" -> 2048
        "MODE2/2336", "CDI/2336" -> 2336
        else -> null
    }

    /** True when the sheet names more than one file, so merging would change something. */
    fun needsMerge(cueLines: List<String>): Boolean = cueLines.count { fileLine.matches(it) } > 1

    /**
     * Builds the merged sheet. [sizeOf] returns the size in bytes of a track file by the name
     * written in the sheet. Throws IllegalArgumentException with a plain message when the sheet
     * can't be merged safely (wrong file type, mixed sector sizes, a file that isn't whole sectors).
     */
    fun merge(cueLines: List<String>, mergedFileName: String, sizeOf: (String) -> Long): MergedCue {
        val files = mutableListOf<String>()
        val output = mutableListOf<String>()
        var offsetFrames = 0L          // where the current file starts inside the merged BIN
        var sectorSize = 0             // one size for the whole disc, set by the first track
        var currentFile: String? = null
        var sawTrackInFile = false
        var pendingSize = 0L           // size of the current file, added to the offset once it ends

        fun finishFile() {
            val name = currentFile ?: return
            require(sawTrackInFile) { "$name has no TRACK in the CUE sheet." }
            require(pendingSize % sectorSize == 0L) { "$name isn't a whole number of sectors, so it can't be joined safely." }
            offsetFrames += pendingSize / sectorSize
        }

        for (line in cueLines) {
            val file = fileLine.matchEntire(line)
            if (file != null) {
                finishFile()
                val name = file.groupValues[2].ifEmpty { file.groupValues[3] }
                require(file.groupValues[4].equals("BINARY", true)) { "$name is ${file.groupValues[4]}, not BINARY. Only plain BIN tracks can be merged." }
                require(files.none { it.equals(name, true) }) { "$name is used twice in the CUE sheet." }
                files += name; currentFile = name; sawTrackInFile = false; pendingSize = sizeOf(name)
                // Only the first FILE line is kept; the rest are replaced by it.
                if (files.size == 1) output += "${file.groupValues[1]}FILE \"$mergedFileName\" BINARY"
                continue
            }
            val track = trackLine.find(line)
            if (track != null) {
                val size = requireNotNull(sectorSize(track.groupValues[1])) { "Track mode ${track.groupValues[1]} isn't supported." }
                if (sectorSize == 0) sectorSize = size
                require(size == sectorSize) { "This disc mixes sector sizes, so its tracks can't be joined into one BIN." }
                sawTrackInFile = true
                output += line; continue
            }
            val index = indexLine.matchEntire(line)
            if (index != null && currentFile != null) {
                val (head, mm, ss, ff, tail) = index.destructured
                require(sectorSize != 0) { "INDEX appears before any TRACK." }
                val frames = (mm.toLong() * 60 + ss.toLong()) * FRAMES_PER_SECOND + ff.toLong() + offsetFrames
                output += head + "%02d:%02d:%02d".format(frames / (FRAMES_PER_SECOND * 60), frames / FRAMES_PER_SECOND % 60, frames % FRAMES_PER_SECOND) + tail
                continue
            }
            output += line
        }
        finishFile()
        require(files.size > 1) { "This CUE sheet already uses a single file." }
        return MergedCue(output.joinToString("\n", postfix = "\n"), files)
    }
}
