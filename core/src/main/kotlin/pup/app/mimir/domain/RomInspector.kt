package pup.app.mimir.domain

/** What a ROM's own header says about it. [fields] are shown in order; [warnings] are things that look wrong. */
data class RomInfo(val system: String, val title: String, val fields: List<Pair<String, String>>, val warnings: List<String>)

/**
 * Reads the header of a cartridge ROM (Game Boy, Game Boy Advance, NES, SNES, Nintendo 64, Mega Drive) and
 * reports what it says, including whether the header's own checksum agrees. It only needs the first
 * [HEADER_BYTES] bytes of the file. It decides by what is inside the file, not by its name.
 */
object RomInspector {
    /** Enough for every header we read, including a SNES HiROM header behind a 512-byte copier header. */
    const val HEADER_BYTES = 0x10200

    fun inspect(header: ByteArray, fileSize: Long): RomInfo? =
        nes(header, fileSize) ?: n64(header, fileSize) ?: gba(header, fileSize) ?: gameBoy(header, fileSize) ?: megaDrive(header, fileSize) ?: snes(header, fileSize)

    private fun u8(b: ByteArray, i: Int) = if (i < b.size) b[i].toInt() and 0xff else 0
    private fun u16le(b: ByteArray, i: Int) = u8(b, i) or (u8(b, i + 1) shl 8)
    private fun text(b: ByteArray, start: Int, length: Int): String =
        String(CharArray(length) { val c = u8(b, start + it); if (c in 32..126) c.toChar() else ' ' }).trim()
    private fun has(b: ByteArray, start: Int, vararg bytes: Int) = bytes.indices.all { u8(b, start + it) == bytes[it] }
    private fun kib(bytes: Long) = if (bytes >= 1024 * 1024) "${bytes / 1024 / 1024} MiB" else "${bytes / 1024} KiB"

    private fun gameBoy(b: ByteArray, size: Long): RomInfo? {
        if (!has(b, 0x104, 0xCE, 0xED, 0x66, 0x66)) return null
        val cgbFlag = u8(b, 0x143)
        val color = cgbFlag == 0x80 || cgbFlag == 0xC0
        val title = text(b, 0x134, if (color) 15 else 16)
        var sum = 0
        for (i in 0x134..0x14C) sum = sum - u8(b, i) - 1
        val checksumOk = (sum and 0xff) == u8(b, 0x14D)
        val declared = 32L * 1024 shl u8(b, 0x148)
        val warnings = buildList {
            if (!checksumOk) add("The header checksum is wrong, so this ROM is damaged or edited.")
            if (declared != size) add("The header says ${kib(declared)} but the file is ${kib(size)}.")
        }
        return RomInfo(if (color) "Game Boy Color" else "Game Boy", title, listOf(
            "Title" to title, "Size" to kib(size), "Cartridge type" to "0x%02X".format(u8(b, 0x147)),
            "Region" to if (u8(b, 0x14A) == 0) "Japan" else "Outside Japan", "Super Game Boy" to if (u8(b, 0x146) == 3) "Supported" else "No",
            "Header checksum" to if (checksumOk) "Correct" else "Wrong",
        ), warnings)
    }

    private fun gba(b: ByteArray, size: Long): RomInfo? {
        if (!has(b, 0x04, 0x24, 0xFF, 0xAE, 0x51) || u8(b, 0xB2) != 0x96) return null
        var sum = 0
        for (i in 0xA0..0xBC) sum += u8(b, i)
        val checksumOk = ((-(sum + 0x19)) and 0xff) == u8(b, 0xBD)
        val code = text(b, 0xAC, 4)
        val region = when (code.lastOrNull()) { 'J' -> "Japan"; 'E' -> "USA"; 'P' -> "Europe"; 'D' -> "Germany"; 'F' -> "France"; 'I' -> "Italy"; 'S' -> "Spain"; 'U' -> "Australia"; 'K' -> "Korea"; 'C' -> "China"; else -> "Unknown" }
        val title = text(b, 0xA0, 12)
        return RomInfo("Game Boy Advance", title, listOf(
            "Title" to title, "Game code" to code, "Region" to region, "Maker code" to text(b, 0xB0, 2), "Version" to u8(b, 0xBC).toString(),
            "Size" to kib(size), "Header checksum" to if (checksumOk) "Correct" else "Wrong",
        ), if (checksumOk) emptyList() else listOf("The header checksum is wrong, so this ROM is damaged or edited."))
    }

    private fun nes(b: ByteArray, size: Long): RomInfo? {
        if (!has(b, 0, 0x4E, 0x45, 0x53, 0x1A)) return null
        val flags6 = u8(b, 6); val flags7 = u8(b, 7)
        val nes2 = (flags7 and 0x0C) == 0x08
        val mapper = (flags6 shr 4) or (flags7 and 0xF0)
        val prg = u8(b, 4) * 16L * 1024; val chr = u8(b, 5) * 8L * 1024
        val expected = 16L + (if (flags6 and 4 != 0) 512 else 0) + prg + chr
        return RomInfo("NES", "", listOf(
            "Format" to if (nes2) "NES 2.0" else "iNES", "Mapper" to mapper.toString(), "Program size" to kib(prg), "Graphics size" to if (chr == 0L) "None (uses RAM)" else kib(chr),
            "Mirroring" to if (flags6 and 1 != 0) "Vertical" else "Horizontal", "Battery save" to if (flags6 and 2 != 0) "Yes" else "No", "Size" to kib(size),
        ), if (size < expected) listOf("The file is smaller than its header says (${kib(expected)}). It may be cut off.") else emptyList())
    }

    private fun n64(b: ByteArray, size: Long): RomInfo? {
        val order = when {
            has(b, 0, 0x80, 0x37, 0x12, 0x40) -> "Big endian (.z64)"
            has(b, 0, 0x37, 0x80, 0x40, 0x12) -> "Byte-swapped (.v64)"
            has(b, 0, 0x40, 0x12, 0x37, 0x80) -> "Little endian (.n64)"
            else -> return null
        }
        val n = b.copyOf(0x40)
        when {
            order.startsWith("Byte") -> for (i in 0 until 0x40 step 2) { val t = n[i]; n[i] = n[i + 1]; n[i + 1] = t }
            order.startsWith("Little") -> for (i in 0 until 0x40 step 4) { n.reverse(i, i + 4) }
        }
        val title = text(n, 0x20, 20)
        val code = text(n, 0x3B, 4)
        val region = when (code.lastOrNull()) { 'J' -> "Japan"; 'E' -> "USA"; 'P' -> "Europe"; 'D' -> "Germany"; 'F' -> "France"; 'U' -> "Australia"; else -> "Unknown" }
        return RomInfo("Nintendo 64", title, listOf("Title" to title, "Game code" to code, "Region" to region, "Byte order" to order, "Size" to kib(size)), emptyList())
    }

    private fun megaDrive(b: ByteArray, size: Long): RomInfo? {
        val console = text(b, 0x100, 16)
        if (!console.startsWith("SEGA")) return null
        val overseas = text(b, 0x150, 48).ifBlank { text(b, 0x120, 48) }
        return RomInfo(if (console.contains("32X")) "Sega 32X" else "Mega Drive / Genesis", overseas, listOf(
            "Title" to overseas, "Japanese title" to text(b, 0x120, 48), "Serial" to text(b, 0x180, 14), "Regions" to text(b, 0x1F0, 3), "Size" to kib(size),
        ), emptyList())
    }

    private fun snes(b: ByteArray, size: Long): RomInfo? {
        val copier = if (size % 1024 == 512L) 512 else 0
        for ((offset, layout) in listOf(0x7FC0 to "LoROM", 0xFFC0 to "HiROM")) {
            val h = offset + copier
            if (h + 0x20 > b.size) continue
            val complement = u16le(b, h + 0x1C); val checksum = u16le(b, h + 0x1E)
            if ((complement xor checksum) != 0xFFFF) continue
            val title = text(b, h, 21)
            if (title.isBlank()) continue
            val region = when (u8(b, h + 0x19)) { 0 -> "Japan"; 1 -> "USA"; 2 -> "Europe"; 3 -> "Sweden"; 4 -> "Finland"; 5 -> "Denmark"; 6 -> "France"; 7 -> "Netherlands"; 8 -> "Spain"; 9 -> "Germany"; 10 -> "Italy"; 11 -> "China"; 13 -> "Korea"; 15 -> "Canada"; 16 -> "Brazil"; 17 -> "Australia"; else -> "Unknown" }
            return RomInfo("Super Nintendo", title, listOf(
                "Title" to title, "Layout" to layout, "Region" to region, "Declared size" to kib(1024L shl u8(b, h + 0x17)), "Size" to kib(size - copier),
                "Copier header" to if (copier > 0) "Yes (512 bytes, not part of the game)" else "No", "Header checksum" to "Valid",
            ), emptyList())
        }
        return null
    }
}
