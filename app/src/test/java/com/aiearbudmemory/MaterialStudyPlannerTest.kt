package com.aiearbudmemory

import com.aiearbudmemory.materials.MaterialStudyPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MaterialStudyPlannerTest {
    @Test
    fun buildsMarkdownSummaryAndOpenQuestionsFromImportedMaterial() {
        val plan = MaterialStudyPlanner.buildPlan(
            title = "AI Earbud Market",
            summary = "普通蓝牙耳机可以成为 AI 学习入口，但需要处理语音、记忆和产出闭环。",
            content = """
                Source file: ai-earbud.md

                普通蓝牙耳机的优势是低成本和已有用户习惯。
                风险在于蓝牙麦克风兼容性、后台录音限制和隐私信任。
                产品价值应落在学习资料、长期记忆和可导出成果。
            """.trimIndent(),
            keywords = "蓝牙耳机, AI 学习, 长期记忆",
            topics = "AI耳机, 学习工作台"
        )

        assertEquals("资料摘要：AI Earbud Market", plan.title)
        assertTrue(plan.markdown.contains("## 摘要"))
        assertTrue(plan.markdown.contains("## 关键要点"))
        assertTrue(plan.markdown.contains("## 开放问题"))
        assertTrue(plan.markdown.contains("蓝牙耳机"))
        assertEquals(5, plan.openQuestions.size)
        assertTrue(plan.openQuestions.first().contains("AI耳机"))
    }

    @Test
    fun fallsBackWhenSignalsAreSparse() {
        val plan = MaterialStudyPlanner.buildPlan(
            title = "",
            summary = "",
            content = "Only a short imported note about learning.",
            keywords = "",
            topics = ""
        )

        assertTrue(plan.title.contains("Imported material"))
        assertTrue(plan.markdown.contains("Imported material"))
        assertTrue(plan.openQuestions.isNotEmpty())
    }

    @Test
    fun parsesStructuredLlmMarkdownIntoStudyPlan() {
        val fallback = MaterialStudyPlanner.buildPlan(
            title = "Fallback",
            summary = "fallback summary",
            content = "fallback content",
            keywords = "fallback",
            topics = "fallback"
        )
        val plan = MaterialStudyPlanner.fromLlmMarkdown(
            fallback = fallback,
            markdown = """
                # 资料摘要：LLM Source

                ## 摘要
                This is a long enough generated material study plan with grounded notes.

                ## 关键要点
                - One important point.
                - Another important point.

                ## 开放问题
                - 如何验证这个结论？
                - 下一轮应该追问什么？

                ## 来源
                - source
            """.trimIndent()
        )

        assertTrue(plan != null)
        requireNotNull(plan)
        assertEquals("资料摘要：LLM Source", plan.title)
        assertEquals(2, plan.openQuestions.size)
        assertTrue(plan.openQuestions.first().contains("验证"))
    }
}
