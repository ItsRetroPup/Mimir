package pup.app.mimir.domain

/** Reads just enough of a CHD file's header to tell which format version it is. */
object ChdHeader {
    private val TAG = "MComprHD".toByteArray(Charsets.US_ASCII)
    private const val VERSION_OFFSET = 12L

    /** The CHD format version (1 to 5 today), or null if this is not a CHD file. */
    fun version(reader: ImageReader, size: Long): Int? {
        if (size < VERSION_OFFSET + 4) return null
        val head = ByteArray(16)
        reader.readFully(0, head, 0, head.size)
        if (!TAG.indices.all { head[it] == TAG[it] }) return null
        val version = ((head[12].toInt() and 0xFF) shl 24) or ((head[13].toInt() and 0xFF) shl 16) or
            ((head[14].toInt() and 0xFF) shl 8) or (head[15].toInt() and 0xFF)
        return version.takeIf { it in 1..5 }
    }
}
