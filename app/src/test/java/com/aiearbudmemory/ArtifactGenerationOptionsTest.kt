package com.aiearbudmemory

import com.aiearbudmemory.conversation.ArtifactGenerationOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtifactGenerationOptionsTest {
    @Test
    fun defaultsAreStandardLearningWithReasoningSections() {
        val options = ArtifactGenerationOptions()

        assertEquals(ArtifactGenerationOptions.DEPTH_STANDARD, options.normalizedDepth)
        assertEquals(ArtifactGenerationOptions.PURPOSE_LEARNING, options.normalizedPurpose)
        assertTrue(options.includeContrarian)
        assertTrue(options.includeActions)
    }

    @Test
    fun invalidValuesFallBackToSafeDefaults() {
        val options = ArtifactGenerationOptions(depth = "maximal", purpose = "viral")

        assertEquals(ArtifactGenerationOptions.DEPTH_STANDARD, options.normalizedDepth)
        assertEquals(ArtifactGenerationOptions.PURPOSE_LEARNING, options.normalizedPurpose)
    }

    @Test
    fun promptTextDescribesOutputConstraints() {
        val options = ArtifactGenerationOptions(
            depth = ArtifactGenerationOptions.DEPTH_DETAILED,
            purpose = ArtifactGenerationOptions.PURPOSE_RESEARCH,
            includeContrarian = false,
            includeActions = true
        )
        val prompt = options.promptText()

        assertTrue(prompt.contains("detailed and source-rich"))
        assertTrue(prompt.contains("research and analysis"))
        assertTrue(prompt.contains("counterargument or risk section: no"))
        assertTrue(prompt.contains("concrete next actions: yes"))
    }
}
