package pup.app.mimir.domain

/** SerialStation's exported catalogue, retaining regional releases as distinct IDs. */
data class Ps4Title(val id: String, val region: String, val title: String) {
    init {
        require(Regex("CUSA[0-9]{5}").matches(id)) { "Enter a CUSA ID followed by five digits." }
        require(title.isNotBlank()) { "Enter a game title." }
    }
    val contents: String get() = "[ps4_game_id]$id"
    val fileName: String get() = title.replace(Regex("[\\p{Cntrl}<>:\"/\\\\|?*]"), " ")
        .replace(Regex("\\s+"), " ").trim().trimEnd('.').ifBlank { id } + " [$id].dpt"
}

object Ps4Catalog {
    fun read(csv: String): List<Ps4Title> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        while (i < csv.length) {
            val c = csv[i++]
            when {
                c == '"' && quoted && i < csv.length && csv[i] == '"' -> { field.append('"'); i++ }
                c == '"' -> quoted = !quoted
                !quoted && (c == ',' || c == '\n') -> {
                    row.add(field.toString().trimEnd('\r')); field.setLength(0)
                    if (c == '\n') { rows.add(row); row = mutableListOf() }
                }
                else -> field.append(c)
            }
        }
        require(!quoted) { "Unterminated CSV field." }
        if (field.isNotEmpty() || row.isNotEmpty()) { row.add(field.toString().trimEnd('\r')); rows.add(row) }
        require(rows.firstOrNull()?.map { it.removePrefix("\uFEFF") } == listOf("Title ID", "Region", "name_default")) { "Unexpected PS4 catalogue columns." }
        return rows.drop(1).filter { it.any(String::isNotBlank) }.map {
            require(it.size == 3) { "Invalid PS4 catalogue row." }
            Ps4Title(it[0].trim(), it[1].trim(), it[2].trim())
        }.distinctBy { it.id }
    }
}
