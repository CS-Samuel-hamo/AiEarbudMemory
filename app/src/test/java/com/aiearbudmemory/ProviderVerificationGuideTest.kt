package com.aiearbudmemory

import com.aiearbudmemory.data.BetaEventEntity
import com.aiearbudmemory.settings.ProviderSettings
import com.aiearbudmemory.ui.MainUiState
import com.aiearbudmemory.ui.providerVerificationGuide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderVerificationGuideTest {
    @Test
    fun mockModeRequiresRealLlmBeforeProviderValidation() {
        val guide = MainUiState(
            providerSettings = ProviderSettings()
        ).providerVerificationGuide()

        assertEquals("Mock 模式，未验证真实 LLM", guide.llmStatus)
        assertFalse(guide.readyForRealProviderTest)
        assertTrue(guide.nextAction.contains("DeepSeek"))
    }

    @Test
    fun realModeWithoutSelfTestAsksForLlmSelfTest() {
        val guide = MainUiState(
            mockMode = false,
            providerSettings = ProviderSettings(
                mockMode = false,
                llmBaseUrl = ProviderSettings.DEEPSEEK_OPENAI_BASE_URL,
                llmApiKey = "secret",
                llmModel = ProviderSettings.DEEPSEEK_RECOMMENDED_MODEL
            ),
            providerConfigErrors = emptyList()
        ).providerVerificationGuide()

        assertEquals("真实 LLM 待自测", guide.llmStatus)
        assertFalse(guide.readyForRealProviderTest)
        assertTrue(guide.nextAction.contains("保存并测试 LLM"))
    }

    @Test
    fun searchEnabledRequiresSearchSelfTestAfterLlmPasses() {
        val settings = ProviderSettings(
            mockMode = false,
            llmBaseUrl = ProviderSettings.DEEPSEEK_OPENAI_BASE_URL,
            llmApiKey = "secret",
            llmModel = ProviderSettings.DEEPSEEK_RECOMMENDED_MODEL
        ).withFreeDuckDuckGoSearch()
        val guide = MainUiState(
            mockMode = false,
            providerSettings = settings,
            providerConfigErrors = emptyList(),
            betaEvents = listOf(event("llm_self_test_passed", 10L))
        ).providerVerificationGuide()

        assertEquals("真实 LLM 已通过", guide.llmStatus)
        assertEquals("搜索待自测", guide.searchStatus)
        assertFalse(guide.readyForRealProviderTest)
        assertTrue(guide.nextAction.contains("保存并测试搜索"))
    }

    @Test
    fun latestFailureOverridesOlderPass() {
        val settings = ProviderSettings(
            mockMode = false,
            llmBaseUrl = ProviderSettings.DEEPSEEK_OPENAI_BASE_URL,
            llmApiKey = "secret",
            llmModel = ProviderSettings.DEEPSEEK_RECOMMENDED_MODEL
        )
        val guide = MainUiState(
            mockMode = false,
            providerSettings = settings,
            providerConfigErrors = emptyList(),
            betaEvents = listOf(
                event("llm_self_test_passed", 10L),
                event("llm_self_test_failed", 20L)
            )
        ).providerVerificationGuide()

        assertEquals("真实 LLM 测试失败", guide.llmStatus)
        assertFalse(guide.readyForRealProviderTest)
    }

    @Test
    fun allRequiredProviderSelfTestsCanPass() {
        val settings = ProviderSettings(
            mockMode = false,
            llmBaseUrl = ProviderSettings.DEEPSEEK_OPENAI_BASE_URL,
            llmApiKey = "secret",
            llmModel = ProviderSettings.DEEPSEEK_RECOMMENDED_MODEL
        ).withFreeDuckDuckGoSearch()
        val guide = MainUiState(
            mockMode = false,
            providerSettings = settings,
            providerConfigErrors = emptyList(),
            betaEvents = listOf(
                event("llm_self_test_passed", 10L),
                event("web_search_self_test_passed", 11L)
            )
        ).providerVerificationGuide()

        assertEquals("真实 LLM 已通过", guide.llmStatus)
        assertEquals("搜索已通过", guide.searchStatus)
        assertTrue(guide.readyForRealProviderTest)
        assertTrue(guide.nextAction.contains("10 分钟首个成果"))
    }

    private fun event(name: String, createdAt: Long) = BetaEventEntity(
        id = "event-$name-$createdAt",
        name = name,
        domainId = null,
        sessionId = null,
        metadata = "",
        createdAt = createdAt
    )
}
