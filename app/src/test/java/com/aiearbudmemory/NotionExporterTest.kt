package com.aiearbudmemory

import com.aiearbudmemory.external.NotionMarkdownConverter
import com.aiearbudmemory.settings.ExternalExportSettings
import com.aiearbudmemory.settings.normalizedNotionId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotionExporterTest {
    @Test
    fun notionPageIdIsNormalizedFromPlainUuidOrUrl() {
        val plain = "123456781234123412341234567890ab"
        assertEquals(
            "12345678-1234-1234-1234-1234567890ab",
            plain.normalizedNotionId()
        )
        assertEquals(
            "12345678-1234-1234-1234-1234567890ab",
            "https://www.notion.so/workspace/123456781234123412341234567890ab?pvs=4".normalizedNotionId()
        )
    }

    @Test
    fun notionSettingsRequireTokenAndParentWhenEnabled() {
        val errors = ExternalExportSettings(notionEnabled = true).validationErrors()

        assertTrue(errors.any { it.field == "NOTION_API_TOKEN" })
        assertTrue(errors.any { it.field == "NOTION_PARENT_PAGE_ID" })
    }

    @Test
    fun markdownIsConvertedToNotionBlocks() {
        val blocks = NotionMarkdownConverter.markdownToBlocks(
            """
                # Learning Note

                ## Key points
                - Bluetooth earbuds are the input.
                1. Keep memory user-confirmed.

                ```
                source code
                ```
            """.trimIndent()
        )

        assertEquals("heading_1", blocks[0].getString("type"))
        assertEquals("heading_2", blocks[1].getString("type"))
        assertEquals("bulleted_list_item", blocks[2].getString("type"))
        assertEquals("numbered_list_item", blocks[3].getString("type"))
        assertEquals("code", blocks[4].getString("type"))
    }

    @Test
    fun pageCreateBodyUsesParentPageAndTitle() {
        val body = NotionMarkdownConverter.pageCreateBody(
            parentPageId = "12345678-1234-1234-1234-1234567890ab",
            title = "AI Earbud Notes",
            markdown = "# Summary\n\nA useful artifact.",
            metadata = listOf("Domain" to "AI Earbud")
        )

        assertEquals(
            "12345678-1234-1234-1234-1234567890ab",
            body.getJSONObject("parent").getString("page_id")
        )
        assertTrue(body.getJSONObject("properties").has("title"))
        assertTrue(body.getJSONArray("children").length() >= 2)
    }
}
