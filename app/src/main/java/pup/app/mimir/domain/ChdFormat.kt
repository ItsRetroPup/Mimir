package pup.app.mimir.domain

import java.nio.ByteBuffer
import java.nio.ByteOrder

internal enum class ChdKind { Cd, Dvd, Other }

/** What a CHD v5 file says about itself, read straight from its header and metadata chain. */
internal data class ChdInfo(val logicalBytes: Long, val kind: ChdKind)

/**
 * Reads the CHD v5 header and walks its metadata list, instead of searching CHDMan's printed report
 * for tag names. The file format is stable; the report text is not. Each metadata entry is a 4-byte
 * tag, a 4-byte flags-and-length word, and the 8-byte offset of the next entry, then its data.
 */
internal object ChdFormat {
    private const val HEADER_BYTES = 124
    private const val ENTRY_BYTES = 16
    private const val MAX_ENTRIES = 4096
    private val cdTags = setOf("CHCD", "CHTR", "CHT2", "CHGT", "CHGD")
    private const val DVD_TAG = "DVD "

    /** Throws IllegalArgumentException when [reader] is not a readable CHD v5 image. */
    fun inspect(reader: ImageReader, fileSize: Long): ChdInfo {
        require(fileSize >= HEADER_BYTES) { "Deep scans support CHD v5 images." }
        val header = ByteArray(HEADER_BYTES)
        reader.readFully(0, header, 0, header.size)
        val buffer = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
        require(String(header, 0, 8, Charsets.ISO_8859_1) == "MComprHD" && buffer.getInt(12) == 5) { "Deep scans support CHD v5 images." }
        val logicalBytes = buffer.getLong(32)
        require(logicalBytes > 0) { "Invalid CHD header." }
        var offset = buffer.getLong(48)
        var cd = false
        var dvd = false
        var seen = 0
        val entry = ByteArray(ENTRY_BYTES)
        while (offset != 0L) {
            require(++seen <= MAX_ENTRIES && offset > 0 && offset <= fileSize - ENTRY_BYTES) { "Invalid CHD metadata." }
            reader.readFully(offset, entry, 0, entry.size)
            val tag = String(entry, 0, 4, Charsets.ISO_8859_1)
            if (tag in cdTags) cd = true
            if (tag == DVD_TAG) dvd = true
            offset = ByteBuffer.wrap(entry).order(ByteOrder.BIG_ENDIAN).getLong(8)
        }
        return ChdInfo(logicalBytes, if (cd) ChdKind.Cd else if (dvd) ChdKind.Dvd else ChdKind.Other)
    }
}
