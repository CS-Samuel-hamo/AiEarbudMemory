package com.aiearbudmemory

import com.aiearbudmemory.data.OutputArtifactEntity
import com.aiearbudmemory.license.ArtifactExportPolicy
import com.aiearbudmemory.license.LicenseState
import com.aiearbudmemory.license.LicenseTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtifactExportPolicyTest {
    @Test
    fun freeExportAddsProductFooter() {
        val payload = ArtifactExportPolicy.payloadFor(
            artifact = artifact(content = "# 学习笔记\n\n正文\n\n"),
            licenseState = LicenseState()
        )

        assertTrue(payload.watermarked)
        assertTrue(payload.fileContent.startsWith("# 学习笔记\n\n正文"))
        assertTrue(payload.fileContent.contains("Generated with AiEarbudMemory Free."))
        assertTrue(payload.fileContent.contains("Pro removes this footer"))
        assertTrue(payload.userMessage.contains("Free Markdown"))
    }

    @Test
    fun proExportKeepsMarkdownClean() {
        val content = "# 学习笔记\n\n正文\n\n"
        val payload = ArtifactExportPolicy.payloadFor(
            artifact = artifact(content = content),
            licenseState = LicenseState(tier = LicenseTier.Pro)
        )

        assertFalse(payload.watermarked)
        assertEquals(content, payload.fileContent)
        assertFalse(payload.fileContent.contains("Generated with AiEarbudMemory Free."))
        assertTrue(payload.userMessage.contains("Pro"))
    }

    @Test
    fun freeWatermarkSummaryNamesFreeAndPro() {
        val summary = ArtifactExportPolicy.freeWatermarkSummary()

        assertTrue(summary.contains("Free"))
        assertTrue(summary.contains("Pro"))
        assertTrue(summary.contains("Markdown"))
    }

    private fun artifact(content: String) = OutputArtifactEntity(
        id = "artifact-1",
        domainId = "domain-1",
        type = "study_note",
        title = "学习笔记",
        content = content,
        sourceSessionIds = "session-1",
        sourceMemoryIds = "",
        status = "draft",
        createdAt = 1L,
        updatedAt = 1L
    )
}
