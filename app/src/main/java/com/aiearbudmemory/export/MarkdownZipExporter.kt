package com.aiearbudmemory.export

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object MarkdownZipExporter {
    fun buildZip(files: Map<String, String>): ByteArray {
        require(files.isNotEmpty()) { "ZIP export needs at least one file" }
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            files.toSortedMap().forEach { (relativePath, content) ->
                val path = relativePath.normalizedZipPath()
                zip.putNextEntry(ZipEntry(path))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }

    fun safeZipFileName(rawName: String): String {
        val base = rawName
            .removeSuffix(".zip")
            .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "-")
            .trim('-')
            .ifBlank { "aiearbudmemory-export" }
            .take(90)
        return "$base.zip"
    }

    private fun String.normalizedZipPath(): String {
        val normalized = replace('\\', '/')
        require(!normalized.startsWith("/")) { "ZIP path must be relative" }
        val path = normalized.trim('/')
        require(path.isNotBlank()) { "ZIP path is blank" }
        require(path.split('/').none { it == ".." || it.isBlank() }) { "ZIP path cannot contain unsafe segments" }
        return path
    }
}
