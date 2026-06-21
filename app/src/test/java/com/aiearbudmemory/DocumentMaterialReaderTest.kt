package com.aiearbudmemory

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.aiearbudmemory.materials.DocumentMaterialReader
import com.aiearbudmemory.materials.UnsupportedMaterialFormatException
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DocumentMaterialReaderTest {
    @Before
    fun setUp() {
        DocumentMaterialReader.initializePdf(ApplicationProvider.getApplicationContext<Context>())
    }

    @Test
    fun htmlMaterialIsConvertedToReadableText() {
        val document = DocumentMaterialReader.read(
            displayName = "ai-earbud.html",
            mimeType = "text/html",
            bytes = """
                <html><head><style>.x{}</style></head>
                <body><h1>AI Earbud</h1><p>Bluetooth &amp; memory workflow.</p></body></html>
            """.trimIndent().toByteArray()
        )

        assertEquals("html", document.format)
        assertTrue(document.text.contains("AI Earbud"))
        assertTrue(document.text.contains("Bluetooth & memory workflow."))
        assertTrue(!document.text.contains("<p>"))
    }

    @Test
    fun docxMaterialExtractsWordText() {
        val document = DocumentMaterialReader.read(
            displayName = "learning.docx",
            mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            bytes = officeZip(
                "word/document.xml" to """
                    <w:document><w:body>
                      <w:p><w:r><w:t>Domain learning</w:t></w:r></w:p>
                      <w:p><w:r><w:t>Memory cards should be user confirmed.</w:t></w:r></w:p>
                    </w:body></w:document>
                """.trimIndent()
            )
        )

        assertEquals("docx", document.format)
        assertTrue(document.text.contains("Domain learning"))
        assertTrue(document.text.contains("Memory cards should be user confirmed."))
    }

    @Test
    fun pptxMaterialExtractsSlideText() {
        val document = DocumentMaterialReader.read(
            displayName = "deck.pptx",
            mimeType = "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            bytes = officeZip(
                "ppt/slides/slide1.xml" to """
                    <p:sld><p:cSld><p:spTree>
                      <a:p><a:r><a:t>Industry map</a:t></a:r></a:p>
                      <a:p><a:r><a:t>Questions and outputs</a:t></a:r></a:p>
                    </p:spTree></p:cSld></p:sld>
                """.trimIndent()
            )
        )

        assertEquals("pptx", document.format)
        assertTrue(document.text.contains("Industry map"))
        assertTrue(document.text.contains("Questions and outputs"))
    }

    @Test
    fun pdfMaterialExtractsSelectableText() {
        val document = DocumentMaterialReader.read(
            displayName = "paper.pdf",
            mimeType = "application/pdf",
            bytes = pdfWithText("AI earbud learning memory")
        )

        assertEquals("pdf", document.format)
        assertTrue(document.text.contains("AI earbud learning memory"))
    }

    @Test(expected = UnsupportedMaterialFormatException::class)
    fun blankPdfReportsNoSelectableText() {
        DocumentMaterialReader.read(
            displayName = "scan.pdf",
            mimeType = "application/pdf",
            bytes = blankPdf()
        )
    }

    private fun officeZip(vararg entries: Pair<String, String>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }

    private fun pdfWithText(text: String): ByteArray {
        val output = ByteArrayOutputStream()
        PDDocument().use { document ->
            val page = PDPage()
            document.addPage(page)
            PDPageContentStream(document, page).use { content ->
                content.beginText()
                content.setFont(PDType1Font.HELVETICA, 12f)
                content.newLineAtOffset(72f, 720f)
                content.showText(text)
                content.endText()
            }
            document.save(output)
        }
        return output.toByteArray()
    }

    private fun blankPdf(): ByteArray {
        val output = ByteArrayOutputStream()
        PDDocument().use { document ->
            document.addPage(PDPage())
            document.save(output)
        }
        return output.toByteArray()
    }
}
