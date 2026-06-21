package com.aiearbudmemory

import com.aiearbudmemory.ui.ArtifactTemplateCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtifactTemplateCatalogTest {
    @Test
    fun defaultTemplateIsStudyNote() {
        val preset = ArtifactTemplateCatalog.find(null)

        assertEquals("study_note", preset.type)
        assertEquals("学习笔记", preset.label)
    }

    @Test
    fun presetsHaveUniqueTypesAndUsefulDescriptions() {
        val presets = ArtifactTemplateCatalog.presets
        val types = presets.map { it.type }

        assertEquals(types.distinct(), types)
        assertTrue(presets.all { it.label.isNotBlank() })
        assertTrue(presets.all { it.description.length >= 12 })
        assertTrue(presets.all { it.outputValue.isNotBlank() })
    }

    @Test
    fun includesCommerciallyRelevantOutputTemplates() {
        val types = ArtifactTemplateCatalog.presets.map { it.type }.toSet()

        assertTrue(types.contains("study_note"))
        assertTrue(types.contains("question_tree"))
        assertTrue(types.contains("weekly_review"))
        assertTrue(types.contains("industry_map"))
        assertTrue(types.contains("decision_memo"))
        assertTrue(types.contains("action_plan"))
        assertTrue(types.contains("article_draft"))
        assertFalse(ArtifactTemplateCatalog.isKnown("unknown_template"))
    }
}
