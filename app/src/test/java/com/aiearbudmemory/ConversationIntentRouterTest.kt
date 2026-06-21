package com.aiearbudmemory

import com.aiearbudmemory.conversation.ConversationIntentRouter
import com.aiearbudmemory.conversation.ConversationWorkflowAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConversationIntentRouterTest {
    @Test
    fun routesCoreLearningWorkflowCommands() {
        assertEquals(
            ConversationWorkflowAction.SummarizeSession,
            ConversationIntentRouter.route("总结本轮")?.action
        )
        assertEquals(
            "question_tree",
            ConversationIntentRouter.route("把刚才内容生成问题树")?.artifactType
        )
        assertEquals(
            "decision_memo",
            ConversationIntentRouter.route("整理成决策备忘录")?.artifactType
        )
        assertEquals(
            "action_plan",
            ConversationIntentRouter.route("生成行动计划")?.artifactType
        )
        assertEquals(
            "weekly_review",
            ConversationIntentRouter.route("生成周复盘")?.artifactType
        )
        assertEquals(
            "industry_map",
            ConversationIntentRouter.route("生成行业地图")?.artifactType
        )
        assertEquals(
            "article_draft",
            ConversationIntentRouter.route("整理成文章草稿")?.artifactType
        )
    }

    @Test
    fun leavesMemorySaveCommandsToVoiceCommandParser() {
        assertNull(ConversationIntentRouter.route("记住这个"))
        assertNull(ConversationIntentRouter.route("保存刚才这段"))
    }
}
