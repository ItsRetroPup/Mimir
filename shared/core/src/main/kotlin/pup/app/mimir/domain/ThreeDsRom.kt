package pup.app.mimir.domain

/** What a .3ds or .cci file's header says about whether Azahar can compress it. */
enum class ThreeDsRomState {
    /** A decrypted cartridge image: Azahar can compress it to .zcci. */
    Decrypted,

    /** Still encrypted, as most dumps named after No-Intro are. Azahar no longer reads these. */
    Encrypted,

    /** Already a Z3DS-compressed image that only carries a .3ds or .cci name. */
    AlreadyCompressed,

    /** Too short, or not a 3DS cartridge image at all. */
    NotA3dsRom,
}

/**
 * Reads the few header bytes Azahar checks before it compresses a 3DS cartridge image, so Mimir can
 * say why a ROM would fail instead of showing Azahar's "Failed to get compress info" error.
 *
 * A cartridge image (.3ds or .cci) is an NCSD container. Its header names where its first NCCH
 * partition starts, and that partition's header holds a flag that says whether its contents are
 * encrypted. Azahar's loader refuses any NCCH without the "no crypto" flag.
 */
object ThreeDsRom {
    fun inspect(reader: ImageReader, imageSize: Long): ThreeDsRomState {
        if (imageSize < HEADER_SIZE) return ThreeDsRomState.NotA3dsRom
        val ncsd = ByteArray(HEADER_SIZE)
        reader.readFully(0, ncsd, 0, HEADER_SIZE)
        if (ncsd.hasMagic(0, Z3DS_MAGIC)) return ThreeDsRomState.AlreadyCompressed
        if (!ncsd.hasMagic(MAGIC_OFFSET, NCSD_MAGIC)) return ThreeDsRomState.NotA3dsRom

        // The partition table's first entry is the game itself; offsets count 0x200-byte media units.
        val partitionOffset = ncsd.u32(PARTITION_TABLE_OFFSET) * MEDIA_UNIT_SIZE
        if (partitionOffset == 0L || partitionOffset + HEADER_SIZE > imageSize) return ThreeDsRomState.NotA3dsRom
        val ncch = ByteArray(HEADER_SIZE)
        reader.readFully(partitionOffset, ncch, 0, HEADER_SIZE)
        if (!ncch.hasMagic(MAGIC_OFFSET, NCCH_MAGIC)) return ThreeDsRomState.NotA3dsRom

        val noCrypto = ncch[NCCH_CRYPTO_FLAGS_OFFSET].toInt() and NO_CRYPTO_BIT != 0
        return if (noCrypto) ThreeDsRomState.Decrypted else ThreeDsRomState.Encrypted
    }

    private fun ByteArray.hasMagic(offset: Int, magic: String): Boolean =
        magic.indices.all { this[offset + it] == magic[it].code.toByte() }

    /** Reads a little-endian unsigned 32-bit number. */
    private fun ByteArray.u32(offset: Int): Long =
        (0 until 4).fold(0L) { value, index -> value or ((this[offset + index].toLong() and 0xFF) shl (8 * index)) }

    internal const val HEADER_SIZE = 0x200
    internal const val MAGIC_OFFSET = 0x100
    internal const val PARTITION_TABLE_OFFSET = 0x120
    internal const val MEDIA_UNIT_SIZE = 0x200L

    /** The last of the NCCH header's eight flag bytes; bit 2 is "no crypto". */
    internal const val NCCH_CRYPTO_FLAGS_OFFSET = 0x18F
    internal const val NO_CRYPTO_BIT = 0x04
    private const val NCSD_MAGIC = "NCSD"
    private const val NCCH_MAGIC = "NCCH"
    private const val Z3DS_MAGIC = "Z3DS"
}
