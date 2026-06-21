package com.aiearbudmemory.materials

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.ByteArrayInputStream
import java.util.Locale
import java.util.zip.ZipInputStream

data class ImportedMaterialDocument(
    val displayName: String,
    val text: String,
    val truncated: Boolean,
    val format: String
)

class UnsupportedMaterialFormatException(message: String) : IllegalArgumentException(message)

object DocumentMaterialReader {
    fun initializePdf(context: Context) {
        PDFBoxResourceLoader.init(context.applicationContext)
    }

    fun read(
        displayName: String,
        mimeType: String?,
        bytes: ByteArray,
        truncated: Boolean = false
    ): ImportedMaterialDocument {
        val format = materialFormat(displayName, mimeType)
        val text = when (format) {
            MaterialFormat.Text,
            MaterialFormat.Markdown,
            MaterialFormat.Json,
            MaterialFormat.Xml -> decodeText(bytes)
            MaterialFormat.Html -> htmlToText(decodeText(bytes))
            MaterialFormat.Docx -> extractOpenXmlText(
                bytes = bytes,
                entryPrefixes = listOf("word/"),
                textTagNames = listOf("w:t")
            )
            MaterialFormat.Pptx -> extractOpenXmlText(
                bytes = bytes,
                entryPrefixes = listOf("ppt/slides/", "ppt/notesSlides/"),
                textTagNames = listOf("a:t")
            )
            MaterialFormat.Xlsx -> extractOpenXmlText(
                bytes = bytes,
                entryPrefixes = listOf("xl/sharedStrings.xml", "xl/worksheets/"),
                textTagNames = listOf("t")
            )
            MaterialFormat.Pdf -> extractPdfText(bytes)
            MaterialFormat.Unknown -> decodeText(bytes).takeIf { looksLikePlainText(it) }
                ?: throw UnsupportedMaterialFormatException(
                    "Unsupported material format. Import TXT, Markdown, HTML, PDF, DOCX, PPTX, or XLSX."
                )
        }.normalizeMaterialText()

        if (text.isBlank()) {
            throw UnsupportedMaterialFormatException("No readable text was found in this material.")
        }
        return ImportedMaterialDocument(
            displayName = displayName,
            text = text,
            truncated = truncated,
            format = format.label
        )
    }

    fun supportedMimeTypes(): Array<String> = arrayOf(
        "text/plain",
        "text/markdown",
        "text/html",
        "application/json",
        "application/xml",
        "application/xhtml+xml",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "application/pdf",
        "application/octet-stream"
    )

    private fun materialFormat(displayName: String, mimeType: String?): MaterialFormat {
        val extension = displayName.substringAfterLast('.', missingDelimiterValue = "")
            .lowercase(Locale.US)
        val normalizedMime = mimeType.orEmpty().lowercase(Locale.US)
        return when {
            extension in setOf("md", "markdown") || normalizedMime == "text/markdown" -> MaterialFormat.Markdown
            extension in setOf("txt", "text", "csv", "log") || normalizedMime.startsWith("text/plain") -> MaterialFormat.Text
            extension in setOf("html", "htm") || normalizedMime in setOf("text/html", "application/xhtml+xml") -> MaterialFormat.Html
            extension == "json" || normalizedMime == "application/json" -> MaterialFormat.Json
            extension == "xml" || normalizedMime.endsWith("/xml") || normalizedMime.endsWith("+xml") -> MaterialFormat.Xml
            extension == "docx" || normalizedMime.contains("wordprocessingml.document") -> MaterialFormat.Docx
            extension == "pptx" || normalizedMime.contains("presentationml.presentation") -> MaterialFormat.Pptx
            extension == "xlsx" || normalizedMime.contains("spreadsheetml.sheet") -> MaterialFormat.Xlsx
            extension == "pdf" || normalizedMime == "application/pdf" -> MaterialFormat.Pdf
            else -> MaterialFormat.Unknown
        }
    }

    private fun decodeText(bytes: ByteArray): String =
        bytes.toString(Charsets.UTF_8)
            .removePrefix("\uFEFF")

    private fun extractOpenXmlText(
        bytes: ByteArray,
        entryPrefixes: List<String>,
        textTagNames: List<String>
    ): String {
        val builder = StringBuilder()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name.replace('\\', '/')
                val shouldRead = !entry.isDirectory && entryPrefixes.any { prefix ->
                    name == prefix || name.startsWith(prefix)
                } && name.endsWith(".xml")
                if (shouldRead) {
                    val xml = zip.readBytes().toString(Charsets.UTF_8)
                    val extracted = extractXmlText(xml, textTagNames)
                    if (extracted.isNotBlank()) {
                        if (builder.isNotEmpty()) builder.appendLine().appendLine()
                        builder.append(extracted)
                    }
                }
                zip.closeEntry()
            }
        }
        if (builder.isBlank()) {
            throw UnsupportedMaterialFormatException("No readable Office text was found in this material.")
        }
        return builder.toString()
    }

    private fun extractPdfText(bytes: ByteArray): String {
        val text = runCatching {
            PDDocument.load(bytes).use { document ->
                PDFTextStripper().getText(document)
            }
        }.getOrElse { throwable ->
            throw UnsupportedMaterialFormatException(
                "Unable to extract readable PDF text: ${throwable.message ?: throwable::class.java.simpleName}"
            )
        }
        if (text.isBlank()) {
            throw UnsupportedMaterialFormatException(
                "No selectable PDF text was found. Scanned PDFs need OCR, which is not enabled in this build."
            )
        }
        return text
    }

    private fun extractXmlText(xml: String, textTagNames: List<String>): String {
        val paragraphAware = xml
            .replace(Regex("</(?:w:p|a:p|row|si)>", RegexOption.IGNORE_CASE), "\n")
        val pattern = Regex(
            "<(?:${textTagNames.joinToString("|")})(?:\\s[^>]*)?>(.*?)</(?:${textTagNames.joinToString("|")})>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        return pattern.findAll(paragraphAware)
            .joinToString(separator = " ") { match -> decodeEntities(match.groupValues[1]) }
            .normalizeMaterialText()
    }

    private fun htmlToText(html: String): String =
        html
            .replace(Regex("<script\\b[^>]*>.*?</script>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
            .replace(Regex("<style\\b[^>]*>.*?</style>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
            .replace(Regex("</?(p|div|br|li|tr|td|th|h[1-6]|section|article|blockquote)\\b[^>]*>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), " ")
            .let(::decodeEntities)
            .normalizeMaterialText()

    private fun decodeEntities(text: String): String =
        text.replace(Regex("&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);")) { match ->
            when (val entity = match.groupValues[1]) {
                "amp" -> "&"
                "lt" -> "<"
                "gt" -> ">"
                "quot" -> "\""
                "apos" -> "'"
                "nbsp" -> " "
                else -> decodeNumericEntity(entity) ?: match.value
            }
        }

    private fun decodeNumericEntity(entity: String): String? {
        val value = when {
            entity.startsWith("#x", ignoreCase = true) -> entity.drop(2).toIntOrNull(16)
            entity.startsWith("#") -> entity.drop(1).toIntOrNull()
            else -> null
        } ?: return null
        return runCatching { String(Character.toChars(value)) }.getOrNull()
    }

    private fun looksLikePlainText(text: String): Boolean {
        if (text.isBlank()) return false
        val controlCount = text.count { it.code < 32 && it !in setOf('\n', '\r', '\t') }
        val replacementCount = text.count { it == '\uFFFD' }
        val length = text.length.coerceAtLeast(1)
        return controlCount.toFloat() / length < 0.02f && replacementCount.toFloat() / length < 0.02f
    }

    private fun String.normalizeMaterialText(): String =
        replace("\u0000", "")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .lines()
            .joinToString("\n") { line ->
                line.replace(Regex("[\\t ]+"), " ").trim()
            }
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()

    private enum class MaterialFormat(val label: String) {
        Text("text"),
        Markdown("markdown"),
        Html("html"),
        Json("json"),
        Xml("xml"),
        Docx("docx"),
        Pptx("pptx"),
        Xlsx("xlsx"),
        Pdf("pdf"),
        Unknown("unknown")
    }
}
