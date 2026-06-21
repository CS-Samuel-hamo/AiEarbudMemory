package com.aiearbudmemory.license

import com.aiearbudmemory.data.OutputArtifactEntity

data class ArtifactExportPayload(
    val fileContent: String,
    val watermarked: Boolean,
    val tierLabel: String,
    val userMessage: String
)

object ArtifactExportPolicy {
    private const val FREE_WATERMARK = """

---

Generated with AiEarbudMemory Free.
Pro removes this footer and unlocks unlimited local domains, memories, sessions, and artifacts.
AiEarbudMemory does not include model credits or cloud sync in the local Pro license.
"""

    fun payloadFor(
        artifact: OutputArtifactEntity,
        licenseState: LicenseState
    ): ArtifactExportPayload {
        if (licenseState.isPro) {
            return ArtifactExportPayload(
                fileContent = artifact.content,
                watermarked = false,
                tierLabel = licenseState.displayName(),
                userMessage = "已导出 Pro 纯净 Markdown：${artifact.title}"
            )
        }

        return ArtifactExportPayload(
            fileContent = artifact.content.trimEnd() + FREE_WATERMARK,
            watermarked = true,
            tierLabel = licenseState.displayName(),
            userMessage = "已导出 Free Markdown：${artifact.title}；文件尾部包含 Free 版说明。"
        )
    }

    fun freeWatermarkSummary(): String =
        "Free 可手动导出 Markdown，但文件尾部会包含 AiEarbudMemory Free 说明；Pro 导出不加尾注。"
}
