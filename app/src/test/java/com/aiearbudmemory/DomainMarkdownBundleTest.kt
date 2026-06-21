package com.aiearbudmemory

import com.aiearbudmemory.data.DomainEntity
import com.aiearbudmemory.data.MemoryCardEntity
import com.aiearbudmemory.data.OpenQuestionEntity
import com.aiearbudmemory.data.OutputArtifactEntity
import com.aiearbudmemory.data.SessionSummaryEntity
import com.aiearbudmemory.ui.MainUiState
import com.aiearbudmemory.ui.toDomainMarkdownBundle
import com.aiearbudmemory.ui.toObsidianMarkdownFolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainMarkdownBundleTest {
    @Test
    fun exportsOnlyActiveDomainAssets() {
        val state = MainUiState(
            activeDomainId = "domain-ai",
            domains = listOf(domain("domain-ai", "AI 耳机"), domain("domain-macro", "宏观")),
            allMemories = listOf(
                memory("memory-ai", "domain-ai", "蓝牙耳机入口"),
                memory("memory-macro", "domain-macro", "利率周期")
            ),
            sessionSummaries = listOf(
                summary("summary-ai", "domain-ai", "本轮围绕 AI 耳机学习。"),
                summary("summary-macro", "domain-macro", "本轮围绕宏观学习。")
            ),
            openQuestions = listOf(
                question("question-ai", "domain-ai", "蓝牙耳机麦克风链路怎么验证？"),
                question("question-macro", "domain-macro", "利率路径如何演化？")
            ),
            outputArtifacts = listOf(
                artifact("artifact-ai", "domain-ai", "AI 耳机问题树"),
                artifact("artifact-macro", "domain-macro", "宏观笔记")
            )
        )

        val bundle = state.toDomainMarkdownBundle(nowMillis = 123L)

        assertEquals("domain-ai", bundle.domainId)
        assertEquals(1, bundle.memoryCount)
        assertEquals(1, bundle.summaryCount)
        assertEquals(1, bundle.questionCount)
        assertEquals(1, bundle.artifactCount)
        assertTrue(bundle.fileName.startsWith("aiearbudmemory-domain-AI-耳机-123"))
        assertTrue(bundle.content.contains("蓝牙耳机入口"))
        assertTrue(bundle.content.contains("本轮围绕 AI 耳机学习。"))
        assertTrue(bundle.content.contains("蓝牙耳机麦克风链路怎么验证？"))
        assertTrue(bundle.content.contains("AI 耳机问题树"))
        assertFalse(bundle.content.contains("利率周期"))
        assertFalse(bundle.content.contains("本轮围绕宏观学习。"))
        assertFalse(bundle.content.contains("宏观笔记"))
    }

    @Test
    fun redactsCommonSecrets() {
        val state = MainUiState(
            activeDomainId = "domain-ai",
            domains = listOf(domain("domain-ai", "AI 耳机")),
            allMemories = listOf(
                memory(
                    id = "memory-secret",
                    domainId = "domain-ai",
                    title = "Provider 设置",
                    content = "api_key=secret123\nAuthorization: Bearer secret-token\nBearer standalone-secret\nLLM key sk-test-secret"
                )
            )
        )

        val content = state.toDomainMarkdownBundle(nowMillis = 456L).content

        assertTrue(content.contains("api_key=<redacted>"))
        assertTrue(content.contains("Authorization=<redacted>"))
        assertTrue(content.contains("Bearer <redacted>"))
        assertTrue(content.contains("sk-<redacted>"))
        assertFalse(content.contains("secret123"))
        assertFalse(content.contains("secret-token"))
        assertFalse(content.contains("standalone-secret"))
        assertFalse(content.contains("sk-test-secret"))
    }

    @Test
    fun emptyDomainStillExportsUsefulSections() {
        val state = MainUiState(
            activeDomainId = "domain-empty",
            domains = listOf(domain("domain-empty", "空领域"))
        )

        val content = state.toDomainMarkdownBundle(nowMillis = 789L).content

        assertTrue(content.contains("# 空领域 - AiEarbudMemory 领域资产包"))
        assertTrue(content.contains("当前领域还没有长期记忆。"))
        assertTrue(content.contains("当前领域还没有会话摘要。"))
        assertTrue(content.contains("当前领域还没有开放问题。"))
        assertTrue(content.contains("当前领域还没有产出物。"))
    }

    @Test
    fun obsidianFolderExportsSplitFilesForActiveDomainOnly() {
        val state = MainUiState(
            activeDomainId = "domain-ai",
            domains = listOf(domain("domain-ai", "AI 耳机"), domain("domain-macro", "宏观")),
            allMemories = listOf(
                memory("memory-ai", "domain-ai", "蓝牙耳机入口"),
                memory("memory-macro", "domain-macro", "利率周期")
            ),
            sessionSummaries = listOf(
                summary("summary-ai", "domain-ai", "本轮围绕 AI 耳机学习。"),
                summary("summary-macro", "domain-macro", "本轮围绕宏观学习。")
            ),
            openQuestions = listOf(
                question("question-ai", "domain-ai", "蓝牙耳机麦克风链路怎么验证？"),
                question("question-macro", "domain-macro", "利率路径如何演化？")
            ),
            outputArtifacts = listOf(
                artifact("artifact-ai", "domain-ai", "AI 耳机问题树"),
                artifact("artifact-macro", "domain-macro", "宏观笔记")
            )
        )

        val folder = state.toObsidianMarkdownFolder(nowMillis = 321L)
        val files = folder.files.associateBy { it.relativePath }
        val allContent = folder.files.joinToString("\n") { it.content }

        assertEquals("domain-ai", folder.domainId)
        assertTrue(folder.directoryName.startsWith("aiearbudmemory-domain-AI-耳机-obsidian-321"))
        assertTrue(files.containsKey("index.md"))
        assertTrue(files.keys.any { it.startsWith("memories/") })
        assertTrue(files.keys.any { it.startsWith("summaries/") })
        assertTrue(files.keys.any { it.startsWith("questions/") })
        assertTrue(files.keys.any { it.startsWith("artifacts/") })
        assertTrue(files.getValue("index.md").content.contains("[[memories/001-蓝牙耳机入口|蓝牙耳机入口]]"))
        assertTrue(allContent.contains("本轮围绕 AI 耳机学习。"))
        assertTrue(allContent.contains("蓝牙耳机麦克风链路怎么验证？"))
        assertTrue(allContent.contains("AI 耳机问题树"))
        assertFalse(allContent.contains("利率周期"))
        assertFalse(allContent.contains("本轮围绕宏观学习。"))
        assertFalse(allContent.contains("宏观笔记"))
    }

    @Test
    fun obsidianFolderRedactsSecretsInSplitFiles() {
        val state = MainUiState(
            activeDomainId = "domain-ai",
            domains = listOf(domain("domain-ai", "AI 耳机")),
            allMemories = listOf(
                memory(
                    id = "memory-secret",
                    domainId = "domain-ai",
                    title = "Provider 设置",
                    content = "token=secret-token\nBearer standalone-secret\nsk-test-secret"
                )
            )
        )

        val allContent = state.toObsidianMarkdownFolder(nowMillis = 654L)
            .files
            .joinToString("\n") { it.content }

        assertTrue(allContent.contains("token=<redacted>"))
        assertTrue(allContent.contains("Bearer <redacted>"))
        assertTrue(allContent.contains("sk-<redacted>"))
        assertFalse(allContent.contains("secret-token"))
        assertFalse(allContent.contains("standalone-secret"))
        assertFalse(allContent.contains("sk-test-secret"))
    }

    private fun domain(id: String, name: String) = DomainEntity(
        id = id,
        name = name,
        description = "描述 $name",
        learningGoal = "学习目标 $name",
        currentQuestion = "主问题 $name",
        keywords = "AI, earbud",
        status = "active",
        createdAt = 1L,
        updatedAt = 2L,
        lastActiveAt = 3L
    )

    private fun memory(
        id: String,
        domainId: String,
        title: String,
        content: String = "这是一条长期记忆。"
    ) = MemoryCardEntity(
        id = id,
        domainId = domainId,
        type = "concept",
        title = title,
        summary = content,
        content = content,
        keywords = "蓝牙, AI",
        topics = "耳机",
        entities = "GM1910",
        projectTag = null,
        embeddingStatus = "ready",
        sourceSessionId = "session-1",
        sourceTurnId = "turn-1",
        sourceTurnIds = "turn-1,turn-2",
        confidence = 0.9f,
        userPinned = false,
        isArchived = false,
        createdAt = 1L,
        updatedAt = 2L,
        lastUsedAt = null
    )

    private fun summary(id: String, domainId: String, body: String) = SessionSummaryEntity(
        id = id,
        sessionId = "session-$id",
        domainId = domainId,
        title = "摘要 $id",
        summary = body,
        keyTakeaways = "- 关键收获",
        openQuestions = "- 开放问题",
        nextQuestions = "- 下一步问题",
        nextActions = "- 下一步行动",
        sourceTurnIds = "turn-1",
        createdAt = 1L,
        updatedAt = 2L
    )

    private fun question(id: String, domainId: String, text: String) = OpenQuestionEntity(
        id = id,
        domainId = domainId,
        sessionId = "session-1",
        summaryId = "summary-1",
        question = text,
        status = "open",
        sourceTurnIds = "turn-1",
        createdAt = 1L,
        updatedAt = 2L
    )

    private fun artifact(id: String, domainId: String, title: String) = OutputArtifactEntity(
        id = id,
        domainId = domainId,
        type = "question_tree",
        title = title,
        content = "# $title\n\n正文",
        sourceSessionIds = "session-1",
        sourceMemoryIds = "memory-1",
        status = "draft",
        createdAt = 1L,
        updatedAt = 2L
    )
}
