package pup.app.mimir.domain

import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.CRC32
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.ext.DefaultHandler2

/** Hashes describe the uncompressed ROM, not its archive or disc container. */
data class RomFingerprint(val size: Long, val crc: String, val md5: String, val sha1: String, val sha256: String) {
    companion object {
        fun read(input: InputStream, checkActive: () -> Unit = {}): RomFingerprint {
            val crc = CRC32()
            val digests = listOf("MD5", "SHA-1", "SHA-256").map(MessageDigest::getInstance)
            val buffer = ByteArray(1024 * 1024)
            var size = 0L
            while (true) {
                checkActive()
                val count = input.read(buffer)
                if (count < 0) break
                if (count == 0) continue
                size = Math.addExact(size, count.toLong())
                crc.update(buffer, 0, count)
                digests.forEach { it.update(buffer, 0, count) }
            }
            val hashes = digests.map { digest -> digest.digest().joinToString("") { "%02x".format(it) } }
            return RomFingerprint(size, "%08x".format(crc.value), hashes[0], hashes[1], hashes[2])
        }
    }
}
data class DatRom(val name: String, val size: Long, val crc: String, val md5: String, val sha1: String) {
    fun matches(hash: RomFingerprint): Boolean = size == hash.size && when {
        sha1.isNotBlank() -> sha1.equals(hash.sha1, true)
        md5.isNotBlank() -> md5.equals(hash.md5, true)
        crc.isNotBlank() -> crc.equals(hash.crc, true)
        else -> false
    }
}
data class DatGame(val name: String, val roms: List<DatRom>)
data class DatCatalogue(val system: String, val version: String, val source: String, val games: List<DatGame>)

object DatXml {
    fun read(input: InputStream, source: String): DatCatalogue {
        val bytes = input.readBytes()
        require(bytes.size <= 64 * 1024 * 1024) { "DAT exceeds the 64 MiB limit." }
        val encoding = if (bytes.size >= 2 && ((bytes[0] == 0xff.toByte() && bytes[1] == 0xfe.toByte()) || (bytes[0] == 0xfe.toByte() && bytes[1] == 0xff.toByte()))) Charsets.UTF_16 else Charsets.UTF_8
        val xml = String(bytes, encoding).removePrefix("\uFEFF")
        require(!Regex("<!ENTITY", RegexOption.IGNORE_CASE).containsMatchIn(xml)) { "XML entity declarations are not supported." }
        val games = mutableListOf<DatGame>()
        var system = ""
        var version = ""
        var inHeader = false
        var name = ""
        var roms = mutableListOf<DatRom>()
        val text = StringBuilder()
        val handler = object : DefaultHandler2() {
            override fun internalEntityDecl(name: String?, value: String?) { throw SAXException("XML entity declarations are not supported.") }
            override fun externalEntityDecl(name: String?, publicId: String?, systemId: String?) { throw SAXException("XML entity declarations are not supported.") }
            override fun resolveEntity(name: String?, publicId: String?, baseURI: String?, systemId: String?): InputSource = InputSource(java.io.StringReader(""))
            override fun resolveEntity(publicId: String?, systemId: String?): InputSource = InputSource(java.io.StringReader(""))
            override fun startElement(uri: String?, localName: String?, qName: String, a: Attributes) {
                text.setLength(0)
                when (qName) {
                    "header" -> inHeader = true
                    "game", "machine" -> { name = a.getValue("name").orEmpty(); roms = mutableListOf() }
                    "rom" -> {
                        if (a.getValue("status") == "nodump") return
                        val size = a.getValue("size")?.toLongOrNull() ?: return
                        if (size < 0) return
                        roms += DatRom(a.getValue("name").orEmpty(), size, a.getValue("crc").orEmpty(), a.getValue("md5").orEmpty(), a.getValue("sha1").orEmpty())
                    }
                }
            }
            override fun characters(ch: CharArray, start: Int, length: Int) { if (inHeader) text.append(ch, start, length) }
            override fun endElement(uri: String?, localName: String?, qName: String) {
                when {
                    qName == "header" -> inHeader = false
                    inHeader && qName == "name" -> system = text.toString().trim()
                    inHeader && qName == "version" -> version = text.toString().trim()
                    qName == "game" || qName == "machine" -> if (name.isNotBlank() && roms.isNotEmpty()) games += DatGame(name, roms.toList())
                }
            }
        }
        val reader = SAXParserFactory.newInstance().apply { isNamespaceAware = false }.newSAXParser().xmlReader
        reader.contentHandler = handler
        reader.entityResolver = handler
        reader.setProperty("http://xml.org/sax/properties/lexical-handler", handler)
        reader.parse(InputSource(java.io.StringReader(xml)))
        require(system.isNotBlank() && games.isNotEmpty()) { "No supported ROM records or system name found in this XML DAT." }
        return DatCatalogue(system, version, source, games)
    }
}

data class LibraryContent(val path: String, val hash: RomFingerprint)
data class LibraryGame(
    val path: String,
    /** Actual library files. Contents may instead name extracted tracks or archive members. */
    val files: List<String>,
    val contents: List<LibraryContent>,
    val descriptor: String? = null,
    val warning: String? = null,
)
data class LibraryMatch(val game: LibraryGame, val catalogue: DatCatalogue?, val matched: DatGame?, val reason: String)
data class LibraryRename(val title: String, val moves: Map<String, String>, val primary: String = "")

class DatMatcher(catalogues: List<DatCatalogue>) {
    private val index = mutableMapOf<Pair<Long, String>, MutableList<Pair<DatCatalogue, DatGame>>>()
    init {
        catalogues.forEach { catalogue -> catalogue.games.forEach { game -> game.roms.forEach { rom ->
            val key = rom.size to when { rom.sha1.isNotBlank() -> "s:${rom.sha1.lowercase()}"; rom.md5.isNotBlank() -> "m:${rom.md5.lowercase()}"; else -> "c:${rom.crc.lowercase()}" }
            index.getOrPut(key) { mutableListOf() }.add(catalogue to game)
        } } }
    }
    fun match(game: LibraryGame): LibraryMatch {
        if (game.warning != null || game.contents.isEmpty()) return LibraryMatch(game, null, null, game.warning ?: "No verifiable content")
        val first = game.contents.first().hash
        val candidates = listOf("s:${first.sha1}", "m:${first.md5}", "c:${first.crc}").flatMap { index[first.size to it].orEmpty() }.distinct()
        val matches = candidates.filter { (_, entry) ->
            if (entry.roms.size != game.contents.size) false else {
                val remaining = entry.roms.toMutableList()
                game.contents.all { content -> val i = remaining.indexOfFirst { it.matches(content.hash) }; if (i < 0) false else { remaining.removeAt(i); true } }
            }
        }.distinctBy { it.first.system to it.second.name }
        return if (matches.size == 1) LibraryMatch(game, matches[0].first, matches[0].second, "Verified")
        else LibraryMatch(game, null, null, if (matches.isEmpty()) "No DAT match" else "Ambiguous DAT match")
    }
}

object LibraryNaming {
    fun safeName(name: String): String = name.replace(Regex("[\\p{Cntrl}<>:\"/\\\\|?*]"), " ").replace(Regex("\\s+"), " ").trim().trimEnd('.').also {
        require(it.isNotBlank() && it != "." && it != "..") { "Invalid target name." }
    }
    fun folder(system: String, esDe: Boolean): String {
        if (!esDe) return safeName(system)
        val name = system.lowercase()
        val known = listOf(
            "game boy advance" to "gba", "game boy color" to "gbc", "game boy" to "gb", "super nintendo" to "snes",
            "nintendo entertainment" to "nes", "famicom disk" to "fds", "nintendo 64" to "n64", "nintendo 3ds" to "n3ds", "nintendo ds" to "nds",
            "gamecube" to "gc", "wii" to "wii", "playstation portable" to "psp", "playstation 3" to "ps3", "playstation 2" to "ps2", "playstation" to "psx",
            "dreamcast" to "dreamcast", "saturn" to "saturn", "mega cd" to "segacd", "sega cd" to "segacd", "mega drive" to "megadrive", "genesis" to "genesis",
            "master system" to "mastersystem", "game gear" to "gamegear", "xbox" to "xbox", "pc engine" to "pcengine", "switch" to "switch",
        )
        return known.firstOrNull { name.contains(it.first) }?.second ?: throw IllegalArgumentException("No ES-DE folder mapping for $system. Use the generic preset.")
    }
    fun rename(match: LibraryMatch, sort: Boolean, esDe: Boolean): LibraryRename? {
        val entry = match.matched ?: return null
        val game = match.game
        val parent = if (sort) folder(requireNotNull(match.catalogue).system, esDe) else RelativePaths.parentOf(game.path)
        val extension = game.path.substringAfterLast('.', "").lowercase()
        val moves = linkedMapOf<String, String>()
        fun target(name: String) = RelativePaths.join(parent, safeName(name))
        if (game.files.size == 1) {
            val filename = if (extension in setOf("zip", "chd", "rvz")) "${entry.name}.$extension" else entry.roms.single().name
            moves[game.path] = target(filename)
        } else {
            moves[game.path] = target("${entry.name}.$extension")
            val remaining = entry.roms.toMutableList()
            game.contents.forEach { content ->
                val index = remaining.indexOfFirst { it.matches(content.hash) }
                require(index >= 0)
                moves[content.path] = target(remaining.removeAt(index).name)
            }
        }
        return LibraryRename(entry.name, moves.filter { it.key != it.value }, game.path).takeIf { it.moves.isNotEmpty() }
    }
    /** References are relative to the descriptor/playlist, including after moving it. */
    fun rewriteReferences(path: String, text: String, moves: Map<String, String>): String {
        val oldParent = RelativePaths.parentOf(path)
        val newParent = RelativePaths.parentOf(moves[path] ?: path)
        fun resolve(reference: String): String? {
            if (reference.startsWith('/') || Regex("^[A-Za-z]:").containsMatchIn(reference)) return null
            val stack = oldParent.split('/').filter(String::isNotBlank).toMutableList()
            reference.replace('\\', '/').split('/').forEach { part -> when (part) { ".." -> if (stack.isEmpty()) return null else stack.removeAt(stack.lastIndex); "", "." -> Unit; else -> stack += part } }
            return stack.joinToString("/")
        }
        fun relative(target: String): String {
            val from = newParent.split('/').filter(String::isNotBlank)
            val to = target.split('/').filter(String::isNotBlank)
            val common = from.zip(to).takeWhile { it.first == it.second }.size
            return (List(from.size - common) { ".." } + to.drop(common)).joinToString("/")
        }
        fun rewrite(reference: String): String {
            val resolved = resolve(reference) ?: return reference
            val target = moves[resolved] ?: resolved
            if (target == resolved && oldParent == newParent) return reference
            return relative(target)
        }
        return text.splitToSequence('\n').joinToString("\n") { original ->
            val line = original.removeSuffix("\r")
            val rewritten = when (path.substringAfterLast('.').lowercase()) {
                "m3u" -> if (line.isBlank() || line.trimStart().startsWith('#')) line else rewrite(line.trim())
                "cue" -> Regex("(?i)^(\\s*FILE\\s+)(?:\"([^\"]+)\"|(\\S+))(.*)$").matchEntire(line)?.let {
                    val reference = it.groupValues[2].ifBlank { it.groupValues[3] }
                    val target = rewrite(reference)
                    if (target == reference) line else "${it.groupValues[1]}\"$target\"${it.groupValues[4]}"
                } ?: line
                "gdi" -> Regex("^(\\s*\\d+\\s+\\d+\\s+\\d+\\s+\\d+\\s+)(?:\"([^\"]+)\"|(\\S+))(.*)$").matchEntire(line)?.let { "${it.groupValues[1]}\"${rewrite(it.groupValues[2].ifBlank { it.groupValues[3] })}\"${it.groupValues[4]}" } ?: line
                else -> line
            }
            rewritten + if (original.endsWith('\r')) "\r" else ""
        }
    }
}
