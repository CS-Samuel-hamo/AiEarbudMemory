package com.aiearbudmemory

import com.aiearbudmemory.diagnostics.LocalCrashReporter
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalCrashReporterTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun recordsLatestCrashSummary() {
        val reporter = reporter()

        reporter.recordCrash("main", IllegalStateException("boom sk-secret"), timestamp = 1000L)
        reporter.recordCrash("worker", RuntimeException("later"), timestamp = 2000L)

        val summary = reporter.latestSummary()

        assertTrue(summary.hasCrash)
        assertEquals(2, summary.count)
        assertEquals(2000L, summary.latestAt)
        assertEquals("worker", summary.latestThread)
        assertEquals(RuntimeException::class.java.name, summary.latestException)
        assertEquals("later", summary.latestMessage)
        assertEquals("test", summary.latestVersionName)
        assertEquals(1, summary.latestVersionCode)
        assertEquals("test", summary.currentVersionName)
        assertEquals(1, summary.currentVersionCode)
        assertEquals(2, summary.currentVersionCrashCount)
        assertEquals(1, summary.distinctVersionCount)
    }

    @Test
    fun countsCrashesForCurrentVersionOnly() {
        val oldReporter = reporter(versionName = "old", versionCode = 1)
        oldReporter.recordCrash("main", IllegalStateException("old"), timestamp = 1000L)
        val currentReporter = reporter(versionName = "new", versionCode = 2)
        currentReporter.recordCrash("main", IllegalStateException("new"), timestamp = 2000L)
        oldReporter.recordCrash("main", IllegalStateException("old-again"), timestamp = 3000L)

        val summary = currentReporter.latestSummary()

        assertEquals(3, summary.count)
        assertEquals("old", summary.latestVersionName)
        assertEquals(1, summary.latestVersionCode)
        assertEquals("new", summary.currentVersionName)
        assertEquals(2, summary.currentVersionCode)
        assertEquals(1, summary.currentVersionCrashCount)
        assertEquals(2, summary.distinctVersionCount)
    }

    @Test
    fun exportRedactsCommonSecrets() {
        val reporter = reporter()

        reporter.recordCrash("main", IllegalArgumentException("api_key=abc123 token=secret sk-test tvly-test"), timestamp = 1000L)

        val export = reporter.exportText()

        assertTrue(export.contains("AiEarbudMemory local crash reports"))
        assertFalse(export.contains("abc123"))
        assertFalse(export.contains("sk-test"))
        assertFalse(export.contains("tvly-test"))
        assertTrue(export.contains("<redacted>"))
    }

    @Test
    fun keepsOnlyLatestFiveReportsAndCanClear() {
        val reporter = reporter()

        repeat(7) { index ->
            reporter.recordCrash("main", RuntimeException("crash-$index"), timestamp = (index + 1).toLong())
        }

        val summary = reporter.latestSummary()
        assertEquals(5, summary.count)
        assertEquals(7L, summary.latestAt)

        reporter.clearReports()

        assertFalse(reporter.latestSummary().hasCrash)
        assertEquals(0, File(temporaryFolder.root, "crash-reports").listFiles()?.size ?: 0)
    }

    private fun reporter() = LocalCrashReporter(
        reportDir = File(temporaryFolder.root, "crash-reports"),
        appVersionName = "test",
        appVersionCode = 1,
        clock = { 1234L }
    )

    private fun reporter(
        versionName: String,
        versionCode: Int
    ) = LocalCrashReporter(
        reportDir = File(temporaryFolder.root, "crash-reports"),
        appVersionName = versionName,
        appVersionCode = versionCode,
        clock = { 1234L }
    )
}
