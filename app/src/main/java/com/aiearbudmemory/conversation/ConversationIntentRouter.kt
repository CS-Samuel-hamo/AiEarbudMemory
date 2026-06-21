package com.aiearbudmemory.conversation

enum class ConversationWorkflowAction {
    SummarizeSession,
    ContinueLast,
    GenerateArtifact,
    ExportLatestArtifact
}

data class ConversationWorkflowIntent(
    val action: ConversationWorkflowAction,
    val displayName: String,
    val artifactType: String? = null
)

object ConversationIntentRouter {
    fun route(text: String): ConversationWorkflowIntent? {
        val normalized = text.trim().lowercase()
            .replace(Regex("\\s+"), "")
        if (normalized.isBlank()) return null
        if (normalized.contains("记住") || normalized.contains("保存")) return null

        return when {
            normalized.containsAny("继续上次", "接着上次", "恢复上次") ->
                ConversationWorkflowIntent(ConversationWorkflowAction.ContinueLast, "继续上次")

            normalized.containsAny("总结本轮", "总结一下", "本轮摘要", "复盘本轮", "结束本轮") ->
                ConversationWorkflowIntent(ConversationWorkflowAction.SummarizeSession, "总结本轮")

            normalized.containsAny("周复盘", "本周复盘", "生成复盘", "生成周报", "本周周报") ->
                ConversationWorkflowIntent(ConversationWorkflowAction.GenerateArtifact, "生成周复盘", "weekly_review")

            normalized.containsAny("行动计划", "执行计划", "下一步计划") ->
                ConversationWorkflowIntent(ConversationWorkflowAction.GenerateArtifact, "生成行动计划", "action_plan")

            normalized.containsAny("决策备忘", "决策memo", "决策memo", "决策备忘录") ->
                ConversationWorkflowIntent(ConversationWorkflowAction.GenerateArtifact, "生成决策备忘录", "decision_memo")

            normalized.containsAny("问题树", "问题地图", "问题清单") ->
                ConversationWorkflowIntent(ConversationWorkflowAction.GenerateArtifact, "生成问题树", "question_tree")

            normalized.containsAny("行业地图", "产业地图", "产业链地图", "领域地图") ->
                ConversationWorkflowIntent(ConversationWorkflowAction.GenerateArtifact, "生成行业地图", "industry_map")

            normalized.containsAny("文章草稿", "报告草稿", "写成文章", "整理成文章", "整理成报告") ->
                ConversationWorkflowIntent(ConversationWorkflowAction.GenerateArtifact, "生成文章草稿", "article_draft")

            normalized.containsAny("学习笔记", "整理成笔记", "做成笔记", "生成笔记") ->
                ConversationWorkflowIntent(ConversationWorkflowAction.GenerateArtifact, "生成学习笔记", "study_note")

            normalized.containsAny(
                "导出markdown",
                "导出md",
                "导出成果",
                "导出最新成果",
                "导出最近成果",
                "保存成markdown",
                "保存成md",
                "输出markdown"
            ) ->
                ConversationWorkflowIntent(ConversationWorkflowAction.ExportLatestArtifact, "导出成果")

            else -> null
        }
    }
}

private fun String.containsAny(vararg candidates: String): Boolean =
    candidates.any { contains(it) }
