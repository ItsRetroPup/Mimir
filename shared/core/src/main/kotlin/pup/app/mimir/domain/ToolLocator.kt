package pup.app.mimir.domain

import java.nio.file.Path

/**
 * Where the bundled converters (chdman, dolphin-tool, the Python worker...) live and whether they can run.
 * Desktop answers from its runtime bundle; Android will answer from its native library folder.
 */
interface ToolLocator {
    /** Folder holding the bundled tools and the Python worker script. */
    val root: Path
    fun executable(name: String): Path
    fun python(): Path
    /** Null when the tool can run, otherwise a message to show the user. */
    fun availability(tool: DesktopTool): String?
    /** Fails with a clear message if the tool is missing or has been tampered with. */
    fun validate(tool: DesktopTool, token: StopToken)
}
