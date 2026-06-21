package com.aiearbudmemory.ui

import com.aiearbudmemory.data.BetaEventEntity

data class ProviderVerificationGuide(
    val llmStatus: String,
    val searchStatus: String,
    val readyForRealProviderTest: Boolean,
    val nextAction: String
)

internal fun MainUiState.providerVerificationGuide(): ProviderVerificationGuide {
    val llmEvent = betaEvents.latestNamed("llm_self_test_passed", "llm_self_test_failed")
    val searchEvent = betaEvents.latestNamed("web_search_self_test_passed", "web_search_self_test_failed")
    val llmConfigOk = providerConfigErrors.none { it.field.startsWith("LLM") }
    val searchConfigOk = providerConfigErrors.none { it.field.startsWith("WEB_SEARCH") }

    val llmStatus = when {
        providerSettings.mockMode -> "Mock 模式，未验证真实 LLM"
        !llmConfigOk -> "LLM 待配置"
        llmEvent?.name == "llm_self_test_passed" -> "真实 LLM 已通过"
        llmEvent?.name == "llm_self_test_failed" -> "真实 LLM 测试失败"
        else -> "真实 LLM 待自测"
    }

    val searchStatus = when {
        !providerSettings.webSearchEnabled -> "联网搜索关闭"
        providerSettings.mockMode -> "Mock 搜索，未验证真实搜索"
        !searchConfigOk -> "搜索待配置"
        searchEvent?.name == "web_search_self_test_passed" -> "搜索已通过"
        searchEvent?.name == "web_search_self_test_failed" -> "搜索测试失败"
        else -> "搜索待自测"
    }

    val ready = !providerSettings.mockMode &&
        llmConfigOk &&
        llmEvent?.name == "llm_self_test_passed" &&
        (!providerSettings.webSearchEnabled || (searchConfigOk && searchEvent?.name == "web_search_self_test_passed"))

    val nextAction = when {
        providerSettings.mockMode -> "下一步：点“DeepSeek 学习路线”，填 API key 后测试真实 LLM。"
        !llmConfigOk -> "下一步：补齐 LLM base URL、API key 和 model。"
        llmEvent?.name != "llm_self_test_passed" -> "下一步：在设置页点“保存并测试 LLM”。"
        providerSettings.webSearchEnabled && !searchConfigOk -> "下一步：检查 Web Search provider/base URL/API key。"
        providerSettings.webSearchEnabled && searchEvent?.name != "web_search_self_test_passed" ->
            "下一步：点“保存并测试搜索”，确认搜索结果能进入回答上下文。"
        else -> "下一步：回首页跑“10 分钟首个成果”闭环。"
    }

    return ProviderVerificationGuide(
        llmStatus = llmStatus,
        searchStatus = searchStatus,
        readyForRealProviderTest = ready,
        nextAction = nextAction
    )
}

private fun List<BetaEventEntity>.latestNamed(vararg names: String): BetaEventEntity? {
    val wanted = names.toSet()
    return filter { it.name in wanted }.maxByOrNull { it.createdAt }
}
