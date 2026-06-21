package com.aiearbudmemory.external

import com.aiearbudmemory.data.OutputArtifactEntity
import com.aiearbudmemory.settings.NotionExportConfig
import com.aiearbudmemory.settings.ProviderConfigException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class NotionExportResult(
    val pageId: String,
    val url: String
)

class NotionExporter {
    suspend fun exportArtifact(
        config: NotionExportConfig,
        artifact: OutputArtifactEntity,
        domainName: String
    ): NotionExportResult =
        withContext(Dispatchers.IO) {
            val body = NotionMarkdownConverter.pageCreateBody(
                parentPageId = config.parentPageId,
                title = artifact.title.ifBlank { "AiEarbudMemory Artifact" },
                markdown = artifact.content,
                metadata = listOf(
                    "Domain" to domainName.ifBlank { artifact.domainId },
                    "Type" to artifact.type,
                    "Status" to artifact.status,
                    "Source sessions" to artifact.sourceSessionIds.ifBlank { "none" },
                    "Source memories" to artifact.sourceMemoryIds.ifBlank { "none" }
                )
            )
            postPage(config, body)
        }

    private fun postPage(config: NotionExportConfig, body: JSONObject): NotionExportResult {
        val connection = (URL("${config.apiBaseUrl.trimEnd('/')}/v1/pages").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 30_000
            readTimeout = 60_000
            doOutput = true
            useCaches = false
            setRequestProperty("Authorization", "Bearer ${config.apiToken}")
            setRequestProperty("Notion-Version", config.notionVersion)
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "AiEarbudMemory/0.1")
        }
        return try {
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val response = if (code in 200..299) {
                connection.inputStream.bufferedReader().use { it.readText() }
            } else {
                connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            }
            if (code !in 200..299) {
                throw ProviderConfigException("Notion export returned HTTP $code: ${response.safeNotionError()}")
            }
            val json = JSONObject(response)
            NotionExportResult(
                pageId = json.optString("id"),
                url = json.optString("url")
            )
        } catch (error: IOException) {
            throw ProviderConfigException("Notion export failed: ${error.message ?: error::class.java.simpleName}", error)
        } finally {
            connection.disconnect()
        }
    }
}

object NotionMarkdownConverter {
    fun pageCreateBody(
        parentPageId: String,
        title: String,
        markdown: String,
        metadata: List<Pair<String, String>> = emptyList()
    ): JSONObject {
        val children = JSONArray()
        if (metadata.isNotEmpty()) {
            children.put(paragraph("AiEarbudMemory export"))
            metadata
                .filter { (_, value) -> value.isNotBlank() }
                .forEach { (key, value) -> children.put(bulleted("$key: $value")) }
        }
        markdownToBlocks(markdown).forEach { block ->
            if (children.length() < MAX_CHILD_BLOCKS) {
                children.put(block)
            }
        }
        if (children.length() >= MAX_CHILD_BLOCKS) {
            children.put(paragraph("Content was truncated because Notion accepts a limited number of child blocks in one request."))
        }
        return JSONObject()
            .put("parent", JSONObject().put("page_id", parentPageId))
            .put(
                "properties",
                JSONObject().put(
                    "title",
                    JSONObject().put("title", richText(title.take(MAX_TITLE_CHARS)))
                )
            )
            .put("children", children)
    }

    fun markdownToBlocks(markdown: String): List<JSONObject> {
        val blocks = mutableListOf<JSONObject>()
        val paragraphLines = mutableListOf<String>()
        var inCode = false
        val codeLines = mutableListOf<String>()

        fun flushParagraph() {
            if (paragraphLines.isNotEmpty()) {
                blocks += paragraph(paragraphLines.joinToString(" ").trim())
                paragraphLines.clear()
            }
        }

        markdown.lineSequence().forEach { rawLine ->
            val line = rawLine.trimEnd()
            val trimmed = line.trim()
            if (trimmed.startsWith("```")) {
                if (inCode) {
                    blocks += code(codeLines.joinToString("\n"))
                    codeLines.clear()
                    inCode = false
                } else {
                    flushParagraph()
                    inCode = true
                }
                return@forEach
            }
            if (inCode) {
                codeLines += line
                return@forEach
            }
            when {
                trimmed.isBlank() -> flushParagraph()
                trimmed.startsWith("### ") -> {
                    flushParagraph()
                    blocks += heading("heading_3", "heading_3", trimmed.removePrefix("### ").trim())
                }
                trimmed.startsWith("## ") -> {
                    flushParagraph()
                    blocks += heading("heading_2", "heading_2", trimmed.removePrefix("## ").trim())
                }
                trimmed.startsWith("# ") -> {
                    flushParagraph()
                    blocks += heading("heading_1", "heading_1", trimmed.removePrefix("# ").trim())
                }
                trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                    flushParagraph()
                    blocks += bulleted(trimmed.drop(2).trim())
                }
                Regex("^\\d+[.)]\\s+.+").matches(trimmed) -> {
                    flushParagraph()
                    blocks += numbered(trimmed.replace(Regex("^\\d+[.)]\\s+"), "").trim())
                }
                else -> paragraphLines += trimmed
            }
        }
        if (inCode && codeLines.isNotEmpty()) blocks += code(codeLines.joinToString("\n"))
        flushParagraph()
        return blocks.take(MAX_CHILD_BLOCKS)
    }

    private fun heading(type: String, key: String, text: String): JSONObject =
        JSONObject().put("object", "block")
            .put("type", type)
            .put(key, JSONObject().put("rich_text", richText(text)))

    private fun paragraph(text: String): JSONObject =
        JSONObject().put("object", "block")
            .put("type", "paragraph")
            .put("paragraph", JSONObject().put("rich_text", richText(text)))

    private fun bulleted(text: String): JSONObject =
        JSONObject().put("object", "block")
            .put("type", "bulleted_list_item")
            .put("bulleted_list_item", JSONObject().put("rich_text", richText(text)))

    private fun numbered(text: String): JSONObject =
        JSONObject().put("object", "block")
            .put("type", "numbered_list_item")
            .put("numbered_list_item", JSONObject().put("rich_text", richText(text)))

    private fun code(text: String): JSONObject =
        JSONObject().put("object", "block")
            .put("type", "code")
            .put(
                "code",
                JSONObject()
                    .put("rich_text", richText(text.take(MAX_RICH_TEXT_CHARS)))
                    .put("language", "plain text")
            )

    private fun richText(text: String): JSONArray {
        val normalized = text.ifBlank { " " }
        val array = JSONArray()
        normalized.chunked(MAX_RICH_TEXT_CHARS).forEach { chunk ->
            array.put(
                JSONObject()
                    .put("type", "text")
                    .put("text", JSONObject().put("content", chunk))
            )
        }
        return array
    }

    private const val MAX_TITLE_CHARS = 120
    private const val MAX_RICH_TEXT_CHARS = 1_900
    private const val MAX_CHILD_BLOCKS = 90
}

private fun String.safeNotionError(): String =
    take(500)
        .replace(Regex("(?i)(secret_|ntn_)[A-Za-z0-9_-]+"), "<notion-token-redacted>")
        .replace(Regex("(?i)(authorization|token)[^,}\\n]*"), "$1=<redacted>")
