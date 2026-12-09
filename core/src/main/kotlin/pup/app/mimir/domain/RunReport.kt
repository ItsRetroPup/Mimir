package pup.app.mimir.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant

/** One job as it appears in a report. */
@Serializable
data class ReportRow(
    val title: String,
    val tool: String,
    val status: String,
    val source: String,
    val output: String,
    val inputBytes: Long,
    val outputBytes: Long,
    /** Input minus output for jobs that shrink files; 0 for everything else. Can be negative if a file grew. */
    val savedBytes: Long,
    val finishedAt: String,
    val message: String,
)

@Serializable
data class ReportSummary(val jobs: Int, val completed: Int, val failed: Int, val cancelled: Int, val savedBytes: Long)

/**
 * A snapshot of finished jobs that you can save as JSON, CSV or a web page. It only reads job records,
 * so making a report never touches your ROMs. Paths are included as they are; check them before sharing a report.
 */
@Serializable
data class RunReport(val generatedAt: String, val summary: ReportSummary, val jobs: List<ReportRow>) {
    fun toJson(): String = pretty.encodeToString(this)

    /** Spreadsheet-friendly. Cells that start with = + - or @ get a leading apostrophe so Excel won't run them as formulas. */
    fun toCsv(): String {
        fun cell(value: String): String {
            val safe = if (value.firstOrNull() in setOf('=', '+', '-', '@', '\t', '\r')) "'$value" else value
            return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
        }
        val header = listOf("title", "tool", "status", "source", "output", "inputBytes", "outputBytes", "savedBytes", "finishedAt", "message")
        return (listOf(header.joinToString(",")) + jobs.map { r ->
            listOf(r.title, r.tool, r.status, r.source, r.output, r.inputBytes.toString(), r.outputBytes.toString(), r.savedBytes.toString(), r.finishedAt, r.message).joinToString(",") { cell(it) }
        }).joinToString("\r\n", postfix = "\r\n")
    }

    /** A single self-contained page, with every value escaped so file names can't inject markup. */
    fun toHtml(): String {
        fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")
        val rows = jobs.joinToString("\n") { r ->
            "<tr><td>${esc(r.title)}</td><td>${esc(r.tool)}</td><td>${esc(r.status)}</td><td class=\"n\">${formatBytes(r.inputBytes)}</td><td class=\"n\">${formatBytes(r.outputBytes)}</td><td class=\"n\">${formatBytes(r.savedBytes)}</td><td>${esc(r.finishedAt)}</td><td>${esc(r.message)}</td></tr>"
        }
        return """<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><title>Mimir run report</title>
<style>body{font:14px system-ui,sans-serif;margin:2rem;color:#111}table{border-collapse:collapse;width:100%}th,td{border-bottom:1px solid #ddd;padding:6px 8px;text-align:left}td.n{text-align:right;white-space:nowrap}th{background:#f4f4f4}</style></head>
<body><h1>Mimir run report</h1>
<p>Generated ${esc(generatedAt)}. ${summary.jobs} jobs: ${summary.completed} completed, ${summary.failed} failed, ${summary.cancelled} cancelled. Space saved: ${formatBytes(summary.savedBytes)}.</p>
<table><thead><tr><th>Game</th><th>Tool</th><th>Status</th><th>Before</th><th>After</th><th>Saved</th><th>Finished</th><th>Note</th></tr></thead>
<tbody>
$rows
</tbody></table></body></html>
"""
    }

    companion object {
        private val pretty = Json { prettyPrint = true; encodeDefaults = true }

        /** Builds a report from the job history. Jobs still waiting or running are left out, because they have no result yet. */
        fun from(records: List<JobRecord>, now: Instant = Instant.now()): RunReport {
            val done = records.filter { it.status in setOf(JobStatus.Completed, JobStatus.Failed, JobStatus.Cancelled, JobStatus.Interrupted) }
            val rows = done.map { r ->
                val saved = if (r.status == JobStatus.Completed && r.item.tool.savesSpace) r.item.inputBytes - r.outputBytes else 0L
                ReportRow(r.item.title, r.item.tool.title, r.status.name, r.item.source, r.item.target, r.item.inputBytes, r.outputBytes, saved,
                    r.finishedAt?.let { Instant.ofEpochMilli(it).toString() }.orEmpty(), r.message)
            }
            return RunReport(now.toString(), ReportSummary(rows.size, done.count { it.status == JobStatus.Completed }, done.count { it.status == JobStatus.Failed },
                done.count { it.status == JobStatus.Cancelled }, rows.sumOf { it.savedBytes }), rows)
        }

        fun formatBytes(bytes: Long): String {
            val units = listOf("B", "KiB", "MiB", "GiB", "TiB"); var n = kotlin.math.abs(bytes).toDouble(); var unit = 0
            while (n >= 1024 && unit < units.lastIndex) { n /= 1024; unit++ }
            val sign = if (bytes < 0) "-" else ""
            return if (unit == 0) "$sign${kotlin.math.abs(bytes)} B" else "$sign%.1f %s".format(java.util.Locale.ROOT, n, units[unit])
        }
    }
}
