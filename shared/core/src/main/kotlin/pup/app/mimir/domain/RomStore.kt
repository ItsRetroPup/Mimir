package pup.app.mimir.domain

import java.nio.file.Path

/**
 * Everything the engine needs to ask about, or do to, the user's ROM folder.
 *
 * Desktop answers these with ordinary files. Android will answer them through its storage access
 * framework, where a "path" is really a document inside a folder the user picked. Keeping the
 * engine behind this interface is what lets one engine run on both.
 *
 * Paths are plain strings so saved job history keeps working. Whoever implements this decides
 * what a string means (a file path on desktop).
 */
interface RomStore {
    /**
     * A real file on this computer for [path], for converters that need an ordinary file. Desktop: the
     * file itself, after a safety check that it does not pass through a symbolic link. Android will
     * copy the document into its cache and return the copy.
     */
    fun localPath(path: String): Path
    /** Make a private scratch folder next to [target] (or wherever suits the platform) for one job's temporary files. */
    fun createWorkspace(target: String): Path
    /** Size, modified time and identity of a file; fails if it is missing or not a regular file. */
    fun stamp(path: String): Stamp
    /** Fails with a clear message if any file changed since [stamps] was taken. */
    fun recheck(stamps: Map<String, Stamp>)
    fun exists(path: String): Boolean
    fun isFile(path: String): Boolean
    /** Free bytes on the storage holding [path]. Creates the parent folder first if needed. */
    fun freeSpace(path: String): Long
    /**
     * Put a finished file at [target]. If [expected] is null nothing may already be there; otherwise
     * the existing file must still match it and is only replaced once the new one is in place.
     */
    fun publish(temp: Path, target: String, expected: Stamp?, token: StopToken)
    fun delete(path: String)
    // Used by the organiser. Each step must fail rather than overwrite something that exists.
    fun createDirectory(path: String)
    fun move(from: String, to: String)
    fun writeText(path: String, text: String)
}
