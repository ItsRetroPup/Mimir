package pup.app.mimir.desktop

import pup.app.mimir.domain.*
import java.nio.file.*

/** The desktop [RomStore]: the ROM folder is an ordinary folder, and every path goes through the symlink checks in [SafeFiles]. */
class LocalRomStore : RomStore {
    private fun path(value: String) = SafeFiles.checked(Path.of(value))
    override fun localPath(path: String): Path = path(path)
    override fun createWorkspace(target: String): Path {
        val parent = path(target).parent
        Files.createDirectories(parent)
        return Files.createTempDirectory(parent, ".mimir-")
    }
    override fun stamp(path: String) = SafeFiles.stamp(Path.of(path))
    override fun recheck(stamps: Map<String, Stamp>) = SafeFiles.recheck(stamps)
    override fun exists(path: String) = Files.exists(path(path), LinkOption.NOFOLLOW_LINKS)
    override fun isFile(path: String) = Files.isRegularFile(path(path), LinkOption.NOFOLLOW_LINKS)
    override fun freeSpace(path: String): Long {
        val parent = path(path).parent
        Files.createDirectories(parent)
        return Files.getFileStore(parent).usableSpace
    }
    override fun publish(temp: Path, target: String, expected: Stamp?, token: StopToken) = SafeFiles.publish(temp, path(target), expected, token)
    override fun delete(path: String) = Files.delete(path(path))
    override fun createDirectory(path: String) { Files.createDirectory(path(path)) }
    override fun move(from: String, to: String) { Files.move(path(from), path(to)) }
    override fun writeText(path: String, text: String) { Files.writeString(path(path), text, StandardOpenOption.CREATE_NEW) }
}
