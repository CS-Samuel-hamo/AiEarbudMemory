package com.aiearbudmemory

import com.aiearbudmemory.data.DomainEntity
import com.aiearbudmemory.ui.DEFAULT_HOME_STATUS
import com.aiearbudmemory.ui.MainUiState
import com.aiearbudmemory.ui.headerSubtitle
import org.junit.Assert.assertEquals
import org.junit.Test

class HeaderCopyTest {
    @Test
    fun defaultStateUsesUserFacingNextStep() {
        assertEquals(DEFAULT_HOME_STATUS, MainUiState().headerSubtitle())
    }

    @Test
    fun legacyEngineeringStatusFallsBackToActiveDomain() {
        val state = MainUiState(
            status = "Phase A 已启用模拟模式",
            activeDomainId = DOMAIN_ID,
            domains = listOf(domain())
        )

        assertEquals("当前领域：AI 耳机", state.headerSubtitle())
    }

    @Test
    fun operationFeedbackStillShowsInHeader() {
        val state = MainUiState(
            status = "正在总结本轮学习",
            activeDomainId = DOMAIN_ID,
            domains = listOf(domain())
        )

        assertEquals("正在总结本轮学习", state.headerSubtitle())
    }

    private fun domain() = DomainEntity(
        id = DOMAIN_ID,
        name = "AI 耳机",
        description = "",
        learningGoal = "形成可导出的领域资产",
        currentQuestion = "",
        keywords = "AI 耳机",
        status = "active",
        createdAt = 1L,
        updatedAt = 1L,
        lastActiveAt = 1L
    )

    private companion object {
        const val DOMAIN_ID = "domain-ai-earbud"
    }
}
