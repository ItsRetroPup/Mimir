package pup.app.mimir.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class ThreeDsRomTest {
    @Test
    fun decryptedCartridgeCanBeCompressed() {
        val rom = cartridge(noCrypto = true)
        assertEquals(ThreeDsRomState.Decrypted, ThreeDsRom.inspect(rom.reader(), rom.size.toLong()))
    }

    @Test
    fun encryptedCartridgeIsReported() {
        val rom = cartridge(noCrypto = false)
        assertEquals(ThreeDsRomState.Encrypted, ThreeDsRom.inspect(rom.reader(), rom.size.toLong()))
    }

    @Test
    fun z3dsImageWithA3dsNameIsAlreadyCompressed() {
        val rom = ByteArray(0x400).also { "Z3DS".toByteArray().copyInto(it, 0) }
        assertEquals(ThreeDsRomState.AlreadyCompressed, ThreeDsRom.inspect(rom.reader(), rom.size.toLong()))
    }

    @Test
    fun otherFilesAreNotRoms() {
        val junk = ByteArray(0x8000)
        assertEquals(ThreeDsRomState.NotA3dsRom, ThreeDsRom.inspect(junk.reader(), junk.size.toLong()))
        val tiny = ByteArray(16)
        assertEquals(ThreeDsRomState.NotA3dsRom, ThreeDsRom.inspect(tiny.reader(), tiny.size.toLong()))
    }

    @Test
    fun partitionPastTheEndOfTheFileIsNotARom() {
        val rom = cartridge(noCrypto = true).copyOf(0x1000)
        assertEquals(ThreeDsRomState.NotA3dsRom, ThreeDsRom.inspect(rom.reader(), rom.size.toLong()))
    }

    /** A minimal NCSD image whose first partition starts at 0x4000, as retail cartridges do. */
    private fun cartridge(noCrypto: Boolean): ByteArray {
        val partitionOffset = 0x4000
        val rom = ByteArray(partitionOffset + ThreeDsRom.HEADER_SIZE)
        "NCSD".toByteArray().copyInto(rom, ThreeDsRom.MAGIC_OFFSET)
        val units = partitionOffset / ThreeDsRom.MEDIA_UNIT_SIZE.toInt()
        rom[ThreeDsRom.PARTITION_TABLE_OFFSET] = (units and 0xFF).toByte()
        rom[ThreeDsRom.PARTITION_TABLE_OFFSET + 1] = (units shr 8).toByte()
        "NCCH".toByteArray().copyInto(rom, partitionOffset + ThreeDsRom.MAGIC_OFFSET)
        if (noCrypto) rom[partitionOffset + ThreeDsRom.NCCH_CRYPTO_FLAGS_OFFSET] = ThreeDsRom.NO_CRYPTO_BIT.toByte()
        return rom
    }

    private fun ByteArray.reader() = ImageReader { position, buffer, offset, length ->
        require(position + length <= size)
        copyInto(buffer, offset, position.toInt(), position.toInt() + length)
    }
}
