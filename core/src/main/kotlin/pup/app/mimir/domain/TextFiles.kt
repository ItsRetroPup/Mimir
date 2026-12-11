package pup.app.mimir.domain

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/** Reads small text files (CUE, GDI, M3U) whose encoding isn't stated: UTF-8 if the bytes are valid UTF-8, otherwise Latin-1. */
object TextFiles {
    fun decode(bytes: ByteArray): String {
        val withoutBom = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) bytes.copyOfRange(3, bytes.size) else bytes
        return try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(withoutBom)).toString()
        } catch (_: CharacterCodingException) {
            String(withoutBom, Charsets.ISO_8859_1)
        }
    }
}
