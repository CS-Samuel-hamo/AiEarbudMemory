package com.aiearbudmemory.conversation

import com.aiearbudmemory.memory.MemoryRepository
import com.aiearbudmemory.data.OpenQuestionDao
import com.aiearbudmemory.data.OutputArtifactEntity
import com.aiearbudmemory.data.SessionDao
import com.aiearbudmemory.data.SessionSummaryDao
import com.aiearbudmemory.data.SessionSummaryEntity
import com.aiearbudmemory.rag.toSnippets

/**
 * Handles conversation workflow intents (summarize, continue-last, generate artifact, export).
 */
class WorkflowHandler(
    private val sessionDao: SessionDao,
    private val sessionSummaryDao: SessionSummaryDao?,
    private val openQuestionDao: OpenQuestionDao?,
    private val memoryRepository: MemoryRepository,
    private val summarizeSession: suspend (String) -> SessionSummaryEntity?,
    private val generateOutputArtifact: suspend (String, String) -> OutputArtifactEntity?,
    private val generateWeeklyReviewArtifact: suspend (String) -> OutputArtifactEntity?
) {
    data class WorkflowResult(
        val text: String,
        val injectedMemorySnippets: List<String> = emptyList(),
        val generatedArtifact: OutputArtifactEntity? = null
    )

    suspend fun handle(
        sessionId: String,
        domainId: String,
        intent: ConversationWorkflowIntent
    ): WorkflowResult {
        return when (intent.action) {
            ConversationWorkflowAction.SummarizeSession -> {
                val summary = summarizeSession(sessionId)
                if (summary == null) WorkflowResult("摘要生成失败。")
                else WorkflowResult(
                    text = "已生成本轮摘要：${summary.title}。它会用于「继续上次」，不会自动写入长期记忆。",
                    injectedMemorySnippets = listOf(summary.summary)
                )
            }

            ConversationWorkflowAction.ContinueLast -> {
                val summary = sessionSummaryDao?.latestForDomain(domainId)
                if (summary == null) {
                    WorkflowResult("当前还没有可恢复的摘要。你可以先开始一轮学习，结束后说「总结本轮」。")
                } else {
                    val activeQuestions = openQuestionDao?.listAll()
                        .orEmpty()
                        .filter { it.domainId == domainId && it.status != "archived" && it.status != "resolved" }
                        .take(5)
                    val sourceMemories = memoryRepository.hybridSearch(
                        query = buildContinueLastQuery(summary, activeQuestions, domainId),
                        limit = 3,
                        domainId = domainId
                    )
                    memoryRepository.markUsed(sourceMemories.map { it.id })
                    WorkflowResult(
                        text = buildString {
                            append("已找到上次摘要：${summary.title}。")
                            append("\n${summary.summary.take(220)}")
                            if (summary.nextQuestions.isNotBlank()) {
                                append("\n下一步可以问：${summary.nextQuestions.take(220)}")
                            }
                            if (activeQuestions.isNotEmpty()) {
                                append("\n待深挖问题：")
                                append(activeQuestions.take(3).joinToString(" / ") { it.question.take(60) })
                            }
                            if (sourceMemories.isNotEmpty()) {
                                append("\n相关记忆：")
                                append(sourceMemories.take(3).joinToString(" / ") { it.title.take(32) })
                            }
                        },
                        injectedMemorySnippets = listOf(summary.toRestoreSnippet()) +
                            activeQuestions.take(5).map { "${openQuestionRestoreStatus(it.status)}：${it.question}" } +
                            sourceMemories.toSnippets()
                    )
                }
            }

            ConversationWorkflowAction.GenerateArtifact -> {
                val artifactType = intent.artifactType ?: "study_note"
                val artifact = if (artifactType.normalizeArtifactType() == "weekly_review") {
                    generateWeeklyReviewArtifact(sessionId)
                } else {
                    generateOutputArtifact(sessionId, artifactType)
                }
                if (artifact == null) WorkflowResult("成果生成失败。")
                else WorkflowResult(
                    text = "已生成${artifactTypeLabel(artifact.type)}整理草稿：${artifact.title}。你可以继续编辑、复制或导出 Markdown。",
                    generatedArtifact = artifact
                )
            }

            ConversationWorkflowAction.ExportLatestArtifact ->
                WorkflowResult("我会导出最近的整理草稿；完成后状态栏会显示 Markdown 文件路径。")
        }
    }
}
