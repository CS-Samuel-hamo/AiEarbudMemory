package com.aiearbudmemory

import com.aiearbudmemory.providers.ChatMessage
import com.aiearbudmemory.providers.ChatRequest
import com.aiearbudmemory.providers.MockLlmProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

class MockProvidersTest {
    @Test
    fun mockLlmReturnsShortChineseReply() = runTest {
        val result = MockLlmProvider().complete(
            ChatRequest(
                model = "mock-short-zh",
                messages = listOf(ChatMessage("user", "你好，帮我记一下蓝牙耳机项目"))
            )
        )

        assertTrue(result.text.contains("你好") || result.text.contains("简短"))
        assertTrue(result.text.length <= 40)
    }

    @Test
    fun mockLlmMentionsMemoryWhenContextIsInjected() = runTest {
        val result = MockLlmProvider().complete(
            ChatRequest(
                model = "mock-short-zh",
                messages = listOf(
                    ChatMessage("system", "Relevant user memory:\n- [fact] 用户在做蓝牙耳机项目"),
                    ChatMessage("user", "项目下一步是什么")
                )
            )
        )

        assertTrue(
            "Expected memory-related reply, got: ${result.text}",
            result.text.contains("记忆") || result.text.contains("之前") || result.text.contains("保存")
        )
    }
}

