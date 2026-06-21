package com.aiearbudmemory.diagnostics

import android.content.Context
import com.aiearbudmemory.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CrashReportSummary(
    val hasCrash: Boolean = false,
    val count: Int = 0,
    val latestAt: Long? = null,
    val latestThread: String = "",
    val latestException: String = "",
    val latestMessage: String = "",
    val latestVersionName: String = "",
    val latestVersionCode: Int? = null,
    val currentVersionName: String = "",
    val currentVersionCode: Int? = null,
    val currentVersionCrashCount: Int = 0,
    val distinctVersionCount: Int = 0
) {
    fun label(): String =
        if (!hasCrash) {
            "无本地崩溃记录"
        } else {
            val currentText = if (currentVersionCrashCount > 0) {
                "；当前版本 $currentVersionCrashCount 条"
            } else {
                ""
            }
            "$count 条$currentText；最近 ${latestException.ifBlank { "Throwable" }}: ${latestMessage.take(80)}"
        }
}

class LocalCrashReporter internal constructor(
    private val reportDir: File,
    private val appVersionName: String,
    private val appVersionCode: Int,
    private val clock: () -> Long
) {
    constructor(context: Context) : this(
        reportDir = File(context.filesDir, CRASH_REPORT_DIR_NAME),
        appVersionName = BuildConfig.VERSION_NAME,
        appVersionCode = BuildConfig.VERSION_CODE,
        clock = { System.currentTimeMillis() }
    )

    private var installed = false
    private var previousHandler: Thread.UncaughtExceptionHandler? = null

    @Synchronized
    fun install() {
        if (installed) return
        previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { recordCrash(thread.name, throwable) }
            previousHandler?.uncaughtException(thread, throwable)
        }
        installed = true
    }

    @Synchronized
    fun recordCrash(
        threadName: String,
        throwable: Throwable,
        timestamp: Long = clock()
    ): File {
        reportDir.mkdirs()
        val file = File(reportDir, "crash-$timestamp.txt")
        file.writeText(formatCrash(threadName, throwable, timestamp), Charsets.UTF_8)
        trimOldReports()
        return file
    }

    fun latestSummary(): CrashReportSummary {
        val reports = listReports()
        val latest = reports.firstOrNull() ?: return CrashReportSummary(
            currentVersionName = appVersionName,
            currentVersionCode = appVersionCode
        )
        val text = latest.readText(Charsets.UTF_8)
        val reportTexts = reports.map { it.readText(Charsets.UTF_8) }
        val currentVersionCrashCount = reportTexts.count { reportText ->
            reportText.lineValue("version_name") == appVersionName &&
                reportText.lineValue("version_code").toIntOrNull() == appVersionCode
        }
        val distinctVersionCount = reportTexts
            .map { reportText ->
                "${reportText.lineValue("version_name")}#${reportText.lineValue("version_code")}"
            }
            .filterNot { it == "#" }
            .distinct()
            .size
        return CrashReportSummary(
            hasCrash = true,
            count = reports.size,
            latestAt = latest.name.removePrefix("crash-").removeSuffix(".txt").toLongOrNull(),
            latestThread = text.lineValue("thread"),
            latestException = text.lineValue("exception"),
            latestMessage = text.lineValue("message"),
            latestVersionName = text.lineValue("version_name"),
            latestVersionCode = text.lineValue("version_code").toIntOrNull(),
            currentVersionName = appVersionName,
            currentVersionCode = appVersionCode,
            currentVersionCrashCount = currentVersionCrashCount,
            distinctVersionCount = distinctVersionCount
        )
    }

    fun exportText(maxReports: Int = MAX_REPORTS): String =
        buildString {
            appendLine("AiEarbudMemory local crash reports")
            appendLine("generated_at=${clock()}")
            appendLine("reports=${listReports().size}")
            appendLine("share_note=User-initiated local crash export. Review before sharing.")
            listReports().take(maxReports).forEachIndexed { index, file ->
                appendLine()
                appendLine("[crash_${index + 1}]")
                appendLine(file.readText(Charsets.UTF_8).redactedForCrashExport())
            }
        }

    fun clearReports() {
        listReports().forEach { it.delete() }
    }

    private fun formatCrash(threadName: String, throwable: Throwable, timestamp: Long): String =
        buildString {
            appendLine("timestamp=$timestamp")
            appendLine("time=${timestamp.humanTime()}")
            appendLine("version_name=$appVersionName")
            appendLine("version_code=$appVersionCode")
            appendLine("thread=${threadName.take(120)}")
            appendLine("exception=${throwable::class.java.name}")
            appendLine("message=${throwable.message.orEmpty().redactedForCrashExport().take(500)}")
            appendLine()
            appendLine("[stacktrace]")
            appendLine(throwable.stackTraceText().redactedForCrashExport().take(MAX_STACKTRACE_CHARS))
        }

    private fun listReports(): List<File> =
        reportDir.listFiles { file -> file.isFile && file.name.startsWith("crash-") && file.name.endsWith(".txt") }
            ?.sortedByDescending { it.name.removePrefix("crash-").removeSuffix(".txt").toLongOrNull() ?: 0L }
            .orEmpty()

    private fun trimOldReports() {
        listReports().drop(MAX_REPORTS).forEach { it.delete() }
    }

    private fun Throwable.stackTraceText(): String {
        val writer = StringWriter()
        printStackTrace(PrintWriter(writer))
        return writer.toString()
    }

    private fun Long.humanTime(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(Date(this))

    private fun String.lineValue(key: String): String =
        lineSequence()
            .firstOrNull { it.startsWith("$key=") }
            ?.substringAfter("=")
            .orEmpty()

    private fun String.redactedForCrashExport(): String =
        replace(Regex("(?i)(bearer\\s+)[^\\s,}\\n]+"), "$1<redacted>")
            .replace(Regex("(?i)(api[_-]?key|authorization|token)\\s*[:=]\\s*[^,}\\n\\s]+"), "$1=<redacted>")
            .replace(Regex("sk-[A-Za-z0-9_-]+"), "sk-<redacted>")
            .replace(Regex("tvly-[A-Za-z0-9_-]+"), "tvly-<redacted>")

    companion object {
        private const val CRASH_REPORT_DIR_NAME = "crash-reports"
        private const val MAX_REPORTS = 5
        private const val MAX_STACKTRACE_CHARS = 12_000
    }
}
