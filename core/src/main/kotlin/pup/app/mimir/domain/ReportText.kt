package pup.app.mimir.domain

/** Text safety shared by every report, so no report can be tricked by an odd file name. */
object ReportText {
    /**
     * One CSV cell. Cells that start with = + - or @ get a leading apostrophe so Excel won't run them as
     * formulas. Cells holding commas, quotes or line breaks are wrapped in quotes.
     */
    fun csvCell(value: String): String {
        val safe = if (value.firstOrNull() in setOf('=', '+', '-', '@', '\t', '\r')) "'$value" else value
        return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }

    /** Makes a value safe to put inside HTML text or an attribute. */
    fun html(value: String): String = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")
}
