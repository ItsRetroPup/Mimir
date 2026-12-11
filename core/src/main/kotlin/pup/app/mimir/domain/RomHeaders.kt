package pup.app.mimir.domain

import java.nio.file.Files
import java.nio.file.Path

/**
 * Some cartridge dumps start with an extra header that isn't part of the game (an iNES header on NES ROMs, a copier
 * header on SNES ROMs, and so on). No-Intro DATs list the hashes without it, so to check such a file against a DAT
 * we hash it again with the header skipped. The file itself is never changed here.
 */
object RomHeaders {
    /** How many bytes at the start of the file are a header, or 0 if there is none we know of. [start] is the first 128 bytes. */
    fun headerSize(start: ByteArray, fileSize: Long): Int {
        fun has(at: Int, text: String) = start.size >= at + text.length && text.indices.all { start[at + it] == text[it].code.toByte() }
        return when {
            has(0, "NES\u001A") -> 16
            has(0, "FDS\u001A") -> 16
            has(0, "LYNX") -> 64
            has(1, "ATARI7800") -> 128
            fileSize > 512 && fileSize % 1024 == 512L -> 512   // SNES and other copier headers
            else -> 0
        }
    }

    /** The fingerprint of the file without its header, or null if it has no header we know of. */
    fun headerlessFingerprint(path: Path, token: StopToken = StopToken()): RomFingerprint? {
        val size = Files.size(path)
        val start = Files.newInputStream(path).use { it.readNBytes(128) }
        val header = headerSize(start, size)
        if (header == 0 || header >= size) return null
        return Files.newInputStream(path).use { input ->
            input.skipNBytes(header.toLong())
            RomFingerprint.read(input) { token.check() }
        }
    }
}
