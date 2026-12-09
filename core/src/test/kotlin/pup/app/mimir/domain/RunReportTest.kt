package pup.app.mimir.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class RunReportTest {
    private fun job(title: String, tool: DesktopTool, status: JobStatus, input: Long, output: Long, message: String = "") =
        JobRecord(WorkItem(tool = tool, title = title, source = "/roms/$title", target = "/roms/$title.out", stamps = mapOf("/roms/$title" to Stamp(input, 0, "k"))),
            status = status, outputBytes = output, message = message, finishedAt = 1_700_000_000_000)

    private val records = listOf(
        job("Game A.iso", DesktopTool.Chd, JobStatus.Completed, 1000, 400),
        job("Game B.iso", DesktopTool.Chd, JobStatus.Failed, 500, 0, "Not enough space"),
        job("Game C.rvz", DesktopTool.RvzRestore, JobStatus.Completed, 100, 300),   // restoring grows files; not "saved"
        job("Waiting.iso", DesktopTool.Chd, JobStatus.Queued, 1, 0),
    )
    private val report = RunReport.from(records, Instant.parse("2026-12-09T16:00:00Z"))

    @Test fun onlyFinishedJobsCountAndSavingsAreOnlyForShrinkingTools() {
        assertEquals(3, report.summary.jobs); assertEquals(2, report.summary.completed); assertEquals(1, report.summary.failed)
        assertEquals(600, report.summary.savedBytes)
        assertEquals(0, report.jobs.single { it.title == "Game C.rvz" }.savedBytes)
    }

    @Test fun jsonRoundTripsTheNumbers() {
        val root = Json.parseToJsonElement(report.toJson()).jsonObject
        assertEquals(3, root["summary"]!!.jsonObject["jobs"]!!.jsonPrimitive.int)
        assertEquals(600L, root["summary"]!!.jsonObject["savedBytes"]!!.jsonPrimitive.long)
        assertEquals(3, root["jobs"]!!.jsonArray.size)
    }

    @Test fun csvQuotesCommasAndDefusesFormulas() {
        val tricky = RunReport.from(listOf(job("=SUM(A1),\"x\".iso", DesktopTool.Chd, JobStatus.Completed, 10, 5)), Instant.EPOCH)
        val lines = tricky.toCsv().trimEnd().split("\r\n")
        assertEquals(2, lines.size)
        assertTrue(lines[1].startsWith("\"'=SUM(A1),\"\"x\"\".iso\","))
    }

    @Test fun htmlEscapesFileNames() {
        val html = RunReport.from(listOf(job("<script>alert(1)</script>.iso", DesktopTool.Chd, JobStatus.Completed, 10, 5)), Instant.EPOCH).toHtml()
        assertFalse(html.contains("<script>")); assertTrue(html.contains("&lt;script&gt;"))
    }

    @Test fun byteSizesReadNicely() {
        assertEquals("600 B", RunReport.formatBytes(600)); assertEquals("1.5 KiB", RunReport.formatBytes(1536)); assertEquals("-2.0 MiB", RunReport.formatBytes(-2L * 1024 * 1024))
    }
}
