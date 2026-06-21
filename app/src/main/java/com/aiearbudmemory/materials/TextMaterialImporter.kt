package com.aiearbudmemory.materials

import com.aiearbudmemory.memory.MemoryIndexBuilder

data class ImportedMaterialDraft(
    val title: String,
    val summary: String,
    val content: String,
    val keywords: String,
    val topics: String
)

object TextMaterialImporter {
    fun buildDraft(
        displayName: String,
        text: String,
        sourceFormat: String = "text",
        truncated: Boolean = false
    ): ImportedMaterialDraft? {
        val cleanText = text
            .replace("\u0000", "")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .trim()
            .take(MAX_IMPORT_CHARS)
        if (cleanText.isBlank()) return null

        val title = firstMarkdownTitle(cleanText)
            ?: displayName.fileBaseName()
            ?: cleanText.lines().firstOrNull { it.trim().isNotBlank() }?.plainLine()?.take(TITLE_LIMIT)
            ?: "Imported material"
        val summary = cleanText.lines()
            .asSequence()
            .map { it.plainLine() }
            .filter { it.isNotBlank() }
            .filterNot { it == title }
            .take(6)
            .joinToString(separator = " ")
            .take(SUMMARY_LIMIT)
            .ifBlank { cleanText.plainLine().take(SUMMARY_LIMIT) }
        val content = buildString {
            appendLine("Source file: ${displayName.ifBlank { "unknown" }}")
            appendLine("Source format: ${sourceFormat.ifBlank { "unknown" }}")
            appendLine()
            append(cleanText)
            if (truncated || text.length > MAX_IMPORT_CHARS) {
                appendLine()
                appendLine()
                appendLine("[Import truncated to ${MAX_IMPORT_CHARS} characters for local indexing.]")
            }
        }
        val index = MemoryIndexBuilder.build(
            title = title,
            content = "$summary\n$content",
            type = "source",
            projectTag = "import"
        )
        return ImportedMaterialDraft(
            title = title,
            summary = summary,
            content = content,
            keywords = index.keywords,
            topics = index.topics
        )
    }

    private fun firstMarkdownTitle(text: String): String? =
        text.lines()
            .firstOrNull { it.trimStart().startsWith("# ") }
            ?.trim()
            ?.removePrefix("#")
            ?.trim()
            ?.take(TITLE_LIMIT)
            ?.ifBlank { null }

    private fun String.fileBaseName(): String? =
        substringAfterLast('/').substringAfterLast('\\')
            .substringBeforeLast('.', missingDelimiterValue = this)
            .trim()
            .take(TITLE_LIMIT)
            .ifBlank { null }

    private fun String.plainLine(): String =
        trim()
            .removePrefix("#")
            .trim()
            .replace(Regex("[*_`>\\[\\]()]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private const val TITLE_LIMIT = 80
    private const val SUMMARY_LIMIT = 500
    const val MAX_IMPORT_CHARS = 60_000
}
