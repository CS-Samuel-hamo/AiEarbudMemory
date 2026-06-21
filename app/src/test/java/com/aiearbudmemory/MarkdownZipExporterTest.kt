package com.aiearbudmemory

import com.aiearbudmemory.export.MarkdownZipExporter
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownZipExporterTest {
    @Test
    fun buildsZipWithUtf8MarkdownFiles() {
        val bytes = MarkdownZipExporter.buildZip(
            mapOf(
                "index.md" to "# AI 耳机",
                "memories/001-蓝牙.md" to "蓝牙耳机入口"
            )
        )

        val entries = unzip(bytes)

        assertEquals("# AI 耳机", entries["index.md"])
        assertEquals("蓝牙耳机入口", entries["memories/001-蓝牙.md"])
    }

    @Test
    fun rejectsUnsafeZipPaths() {
        val result = runCatching {
            MarkdownZipExporter.buildZip(mapOf("../secret.md" to "nope"))
        }

        assertTrue(result.isFailure)

        val absolutePathResult = runCatching {
            MarkdownZipExporter.buildZip(mapOf("/secret.md" to "nope"))
        }

        assertTrue(absolutePathResult.isFailure)
    }

    @Test
    fun safeZipFileNameAlwaysEndsWithZip() {
        assertEquals("AI-耳机.zip", MarkdownZipExporter.safeZipFileName("AI 耳机.zip"))
        assertEquals("aiearbudmemory-export.zip", MarkdownZipExporter.safeZipFileName("   "))
    }

    private fun unzip(bytes: ByteArray): Map<String, String> {
        val entries = linkedMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                entries[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return entries
    }
}
