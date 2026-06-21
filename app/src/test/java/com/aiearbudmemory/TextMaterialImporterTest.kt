package com.aiearbudmemory

import com.aiearbudmemory.materials.TextMaterialImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextMaterialImporterTest {
    @Test
    fun markdownHeadingBecomesTitleAndContentIsSourceMaterial() {
        val draft = TextMaterialImporter.buildDraft(
            displayName = "ai-earbud.md",
            text = """
                # AI Earbud Market

                Bluetooth earbuds can become an AI learning input.
                Local memory should remain user-confirmed.
            """.trimIndent()
        )

        assertNotNull(draft)
        requireNotNull(draft)
        assertEquals("AI Earbud Market", draft.title)
        assertTrue(draft.summary.contains("Bluetooth earbuds"))
        assertTrue(draft.content.contains("Source file: ai-earbud.md"))
        assertTrue(draft.content.contains("Source format: text"))
        assertTrue(draft.keywords.contains("AI"))
        assertTrue(draft.topics.isNotBlank())
    }

    @Test
    fun sourceFormatIsIncludedInImportedContent() {
        val draft = TextMaterialImporter.buildDraft(
            displayName = "market.docx",
            text = "AI earbud product notes.",
            sourceFormat = "docx"
        )

        assertNotNull(draft)
        requireNotNull(draft)
        assertTrue(draft.content.contains("Source file: market.docx"))
        assertTrue(draft.content.contains("Source format: docx"))
    }

    @Test
    fun fileNameIsUsedWhenMarkdownTitleIsMissing() {
        val draft = TextMaterialImporter.buildDraft(
            displayName = "semiconductor-notes.txt",
            text = "Advanced packaging is a bottleneck for AI accelerators."
        )

        assertNotNull(draft)
        requireNotNull(draft)
        assertEquals("semiconductor-notes", draft.title)
    }

    @Test
    fun blankTextIsSkipped() {
        assertNull(TextMaterialImporter.buildDraft(displayName = "empty.md", text = "   \n\t"))
    }

    @Test
    fun longTextIsCappedForLocalIndexing() {
        val text = "AI ".repeat(TextMaterialImporter.MAX_IMPORT_CHARS)
        val draft = TextMaterialImporter.buildDraft(
            displayName = "large.md",
            text = text,
            truncated = true
        )

        assertNotNull(draft)
        requireNotNull(draft)
        assertTrue(draft.content.contains("Import truncated"))
        assertTrue(draft.content.length < TextMaterialImporter.MAX_IMPORT_CHARS + 200)
    }
}
