package com.aiearbudmemory

import com.aiearbudmemory.websearch.WebSearchPlanner
import com.aiearbudmemory.websearch.WebSearchHit
import com.aiearbudmemory.websearch.WebSearchPlan
import com.aiearbudmemory.websearch.WebSearchResult
import com.aiearbudmemory.websearch.WebSearchVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSearchPlannerTest {
    @Test
    fun searchCommandExtractsQueryAndKeywords() {
        val plan = WebSearchPlanner.plan("查一下 Android 蓝牙耳机 通话音频 路由 最新要求")

        assertNotNull(plan)
        requireNotNull(plan)
        assertEquals("Android 蓝牙耳机 通话音频 路由 最新要求", plan.query)
        assertTrue(plan.keywords.any { it.contains("蓝牙") || it.contains("耳机") })
        assertTrue(plan.keywords.any { it.contains("android") })
    }

    @Test
    fun ordinaryConversationDoesNotTriggerSearch() {
        val plan = WebSearchPlanner.plan("我们做一个蓝牙耳机 AI 助手")

        assertEquals(null, plan)
    }

    @Test
    fun inlineLatestQueryKeepsWholeQuestion() {
        val plan = WebSearchPlanner.plan("Android 蓝牙耳机 通话音频 路由 最新要求")

        assertNotNull(plan)
        requireNotNull(plan)
        assertEquals("Android 蓝牙耳机 通话音频 路由 最新要求", plan.query)
    }

    @Test
    fun verifierMarksIndependentSourcesAsCrossVerified() {
        val plan = WebSearchPlan(
            originalText = "查一下 Android 蓝牙耳机",
            query = "Android 蓝牙耳机",
            keywords = listOf("Android", "蓝牙耳机")
        )
        val context = WebSearchVerifier.verify(
            plan = plan,
            result = WebSearchResult(
                query = plan.query,
                hits = listOf(
                    WebSearchHit(
                        title = "Android 蓝牙耳机 通话音频",
                        url = "https://developer.android.com/audio",
                        snippet = "Android 蓝牙耳机 通话音频 路由说明。"
                    ),
                    WebSearchHit(
                        title = "蓝牙耳机 AI 助手",
                        url = "https://example.org/earbud-ai",
                        snippet = "蓝牙耳机 AI 助手需要验证音频路由。"
                    )
                )
            )
        )

        assertTrue(context.crossVerified)
        assertEquals(2, context.independentDomains)
    }
}
