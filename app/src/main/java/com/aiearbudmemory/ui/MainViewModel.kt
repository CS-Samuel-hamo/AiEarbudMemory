package com.aiearbudmemory.ui

import androidx.lifecycle.ViewModel
import androidx.compose.runtime.Stable
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import android.net.Uri
import android.util.Log
import com.aiearbudmemory.app.AppContainer
import com.aiearbudmemory.audio.AudioDiagnostics
import com.aiearbudmemory.audio.VoiceSoundFeedback
import com.aiearbudmemory.conversation.MemorySavePreview
import com.aiearbudmemory.diagnostics.AiEarbudLog
import com.aiearbudmemory.diagnostics.CrashReportSummary
import com.aiearbudmemory.export.MarkdownZipExporter
import com.aiearbudmemory.materials.TextMaterialImporter
import com.aiearbudmemory.data.BetaEventEntity
import com.aiearbudmemory.data.BuiltInDomains
import com.aiearbudmemory.data.DomainEntity
import com.aiearbudmemory.data.MemoryCardEntity
import com.aiearbudmemory.data.OpenQuestionEntity
import com.aiearbudmemory.data.OutputArtifactEntity
import com.aiearbudmemory.data.RagEventEntity
import com.aiearbudmemory.data.SessionSummaryEntity
import com.aiearbudmemory.data.TurnEntity
import com.aiearbudmemory.license.LicenseState
import com.aiearbudmemory.license.LicensePolicy
import com.aiearbudmemory.conversation.ArtifactGenerationOptions
import com.aiearbudmemory.conversation.ConversationIntentRouter
import com.aiearbudmemory.conversation.ConversationWorkflowAction
import com.aiearbudmemory.conversation.SendTextResult
import com.aiearbudmemory.providers.AudioSource
import com.aiearbudmemory.providers.ChatMessage
import com.aiearbudmemory.providers.ChatRequest
import com.aiearbudmemory.providers.SttRequest
import com.aiearbudmemory.providers.TtsRequest
import com.aiearbudmemory.providers.EmbeddingRequest
import com.aiearbudmemory.providers.effectiveLlmModel
import com.aiearbudmemory.release.AppBuildInfo
import com.aiearbudmemory.release.AppBuildInfoProvider
import com.aiearbudmemory.settings.ProviderConfigError
import com.aiearbudmemory.settings.ProviderSettings
import com.aiearbudmemory.settings.ExternalExportSettings
import com.aiearbudmemory.websearch.WebSearchPlan
import com.aiearbudmemory.websearch.WebSearchRequest
import com.aiearbudmemory.websearch.WebSearchVerifier
import com.aiearbudmemory.voicecommands.VoiceCommandIntent
import com.aiearbudmemory.voicecommands.VoiceCommandParser
import com.aiearbudmemory.voice.TurnAssembler
import com.aiearbudmemory.voice.TurnAssemblyDecision
import com.aiearbudmemory.voice.TurnAssemblyInput
import kotlin.math.sqrt
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AppTab(val label: String) {
    Home("首页"),
    Conversation("对话"),
    Domain("领域"),
    Library("记忆库"),
    Settings("设置")
}

enum class LibraryTab(val label: String) {
    Memories("记忆"),
    Summaries("摘要"),
    Questions("问题"),
    Artifacts("产出")
}

enum class LicenseLimitKind {
    Domain,
    Memory,
    Artifact
}

data class LicenseLimitNotice(
    val kind: LicenseLimitKind,
    val title: String,
    val message: String
)

const val MEMORY_EXPORT_TEMPLATE_RAW = "raw"
const val MEMORY_EXPORT_TEMPLATE_STUDY_NOTE = "study_note"
const val MEMORY_EXPORT_TEMPLATE_QUESTION_TREE = "question_tree"
const val MEMORY_EXPORT_TEMPLATE_ACTION_PLAN = "action_plan"

@Stable
data class MainUiState(
    val selectedTab: AppTab = AppTab.Home,
    val selectedLibraryTab: LibraryTab = LibraryTab.Memories,
    val sessionId: String? = null,
    val conversationInput: String = "",
    val turns: List<TurnEntity> = emptyList(),
    val domains: List<DomainEntity> = emptyList(),
    val activeDomainId: String = BuiltInDomains.DEFAULT_DOMAIN_ID,
    val domainName: String = "",
    val domainDescription: String = "",
    val domainLearningGoal: String = "",
    val domainCurrentQuestion: String = "",
    val domainKeywords: String = "",
    val domainSearchQuery: String = "",
    val sessionSummaries: List<SessionSummaryEntity> = emptyList(),
    val openQuestions: List<OpenQuestionEntity> = emptyList(),
    val outputArtifacts: List<OutputArtifactEntity> = emptyList(),
    val recentArtifacts: List<OutputArtifactEntity> = emptyList(),
    val selectedArtifactId: String? = null,
    val artifactEditContent: String = "",
    val selectedArtifactTemplateType: String = ArtifactTemplateCatalog.DEFAULT_TYPE,
    val artifactDepth: String = ArtifactGenerationOptions.DEPTH_STANDARD,
    val artifactPurpose: String = ArtifactGenerationOptions.PURPOSE_LEARNING,
    val artifactIncludeContrarian: Boolean = true,
    val artifactIncludeActions: Boolean = true,
    val pendingDeleteArtifactId: String? = null,
    val memoryTitle: String = "",
    val memoryContent: String = "",
    val memoryType: String = "note",
    val memoryProjectTag: String = "",
    val editingMemoryId: String? = null,
    val selectedMemoryId: String? = null,
    val activeMemoryId: String? = null,
    val selectedContextMemoryIds: List<String> = emptyList(),
    val pendingMemoryRecallQuery: String? = null,
    val pendingMemoryRecallCandidates: List<MemoryCardEntity> = emptyList(),
    val pendingMemorySaveTargetCandidates: List<MemoryCardEntity> = emptyList(),
    val selectedExportMemoryIds: List<String> = emptyList(),
    val memoryExportTemplate: String = MEMORY_EXPORT_TEMPLATE_RAW,
    val memoryExportIncludeSourceDialogue: Boolean = false,
    val selectedMemorySourceTurns: List<TurnEntity> = emptyList(),
    val pendingDeleteMemoryId: String? = null,
    val memorySearch: String = "",
    val memorySearchAppliedQuery: String = "",
    val visibleMemories: List<MemoryCardEntity> = emptyList(),
    val allMemories: List<MemoryCardEntity> = emptyList(),
    val lastInjectedMemorySnippets: List<String> = emptyList(),
    val lastContextExplanations: List<String> = emptyList(),
    val lastWebSearchSnippets: List<String> = emptyList(),
    val pendingMemorySave: MemorySavePreview? = null,
    val memoryExportResult: String? = null,
    val domainBundleExportResult: String? = null,
    val obsidianFolderExportResult: String? = null,
    val obsidianTreeExportResult: String? = null,
    val obsidianZipShareResult: String? = null,
    val obsidianZipDocumentSaveResult: String? = null,
    val materialImportResult: String? = null,
    val localDataImportResult: String? = null,
    val voiceCorrectionInput: String = "",
    val clearLocalDataArmed: Boolean = false,
    val licenseState: LicenseState = LicenseState(),
    val appBuildInfo: AppBuildInfo = AppBuildInfoProvider.current(),
    val licenseActivationInput: String = "",
    val licenseLimitNotice: LicenseLimitNotice? = null,
    val diagnosticsExportResult: String? = null,
    val problemReportExportResult: String? = null,
    val crashReportExportResult: String? = null,
    val crashReportSummary: CrashReportSummary = CrashReportSummary(),
    val mockMode: Boolean = true,
    val providerSettings: ProviderSettings = ProviderSettings(),
    val providerConfigErrors: List<ProviderConfigError> = emptyList(),
    val externalExportSettings: ExternalExportSettings = ExternalExportSettings(),
    val externalExportConfigErrors: List<ProviderConfigError> = emptyList(),
    val notionExporting: Boolean = false,
    val notionExportResult: String? = null,
    val sending: Boolean = false,
    val status: String = DEFAULT_HOME_STATUS,
    val activeMemoryCount: Int = 0,
    val sessionCount: Int = 0,
    val recentRagEvents: List<RagEventEntity> = emptyList(),
    val betaEvents: List<BetaEventEntity> = emptyList(),
    val audioDiagnostics: AudioDiagnostics = AudioDiagnostics(),
    val supportedCommands: List<String> = VoiceCommandParser.supportedPhrases(),
    val voiceProcessing: Boolean = false,
    val voiceListeningPaused: Boolean = false,
    val continuousVoiceActive: Boolean = false,
    val lastVoiceTranscript: String? = null,
    val lastVoiceReply: String? = null,
    val lastVoiceTtsError: String? = null,
    val lastVoiceCaptureSummary: String? = null,
    val localEmbeddingTesting: Boolean = false,
    val localEmbeddingTestResult: String? = null,
    val localSpeechTesting: Boolean = false,
    val localSpeechTestResult: String? = null,
    val llmTesting: Boolean = false,
    val llmTestResult: String? = null,
    val webSearchTesting: Boolean = false,
    val webSearchTestResult: String? = null
)

class MainViewModel(
    private val container: AppContainer
) : ViewModel() {
    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState

    private var turnsJob: Job? = null
    private var searchJob: Job? = null
    private var providerSettingsSaveJob: Job? = null
    private var providerSettingsDirty = false
    private var holdToTalkActive = false
    private var continuousVoiceRequested = false
    private var autoVoiceLoopJob: Job? = null
    private var manualVoiceRoundJob: Job? = null
    private val turnAssembler = TurnAssembler { VoiceCommandParser.parse(it) != null }

    init {
        ensureDefaultDomain()
        startDebugSession()
        observeSettings()
        observeExternalExportSettings()
        observeDomains()
        observeLearningAssets()
        observeMemories()
        observeDiagnostics()
        refreshCrashReportSummary()
        container.headsetButtonController.start { toggleVoiceSession() }
    }

    fun selectTab(tab: AppTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun selectLibraryTab(tab: LibraryTab) {
        _uiState.update { it.copy(selectedLibraryTab = tab) }
    }

    fun prepareFirstDomainSetup() {
        _uiState.update {
            it.copy(
                selectedTab = AppTab.Library,
                domainName = "",
                domainDescription = "",
                domainLearningGoal = "",
                domainCurrentQuestion = "",
                domainKeywords = "",
                status = "现在以记忆为中心使用；可以先创建一条记忆，或直接开始对话。"
            )
        }
    }

    fun startGuidedTextLearning() {
        recordBetaEvent("guided_text_learning_started")
        startDebugSession(_uiState.value.activeDomainId)
        _uiState.update {
            it.copy(
                selectedTab = AppTab.Conversation,
                conversationInput = it.conversationInput.ifBlank {
                    "我想系统学习这个领域，请先帮我搭一个入门框架，并给我三个最值得继续问的问题。"
                },
                status = "已准备好第一个问题，你可以直接发送或修改后发送"
            )
        }
    }

    fun startLearningDomainGoal() {
        recordBetaEvent("home_goal_selected", "goal=learning_domain")
        _uiState.update {
            it.copy(
                selectedTab = AppTab.Conversation,
                conversationInput = it.conversationInput.ifBlank {
                    "我想围绕一个主题持续学习，请先帮我搭一个入门框架、关键概念和三个最值得继续深挖的问题。"
                },
                status = "已准备好开始学习。后续你可以说“记住这个”保存关键内容。"
            )
        }
    }

    fun startDiscussionCaptureGoal() {
        recordBetaEvent("home_goal_selected", "goal=discussion_capture")
        startDebugSession(_uiState.value.activeDomainId)
        _uiState.update {
            it.copy(
                selectedTab = AppTab.Conversation,
                conversationInput = it.conversationInput.ifBlank {
                    "我想记录一次讨论，请帮我保留关键结论、分歧、待办和开放问题。讨论结束后我会让你总结本轮。"
                },
                status = "已准备好记录讨论，可修改后发送"
            )
        }
    }

    fun startIdeaOrganizingGoal() {
        recordBetaEvent("home_goal_selected", "goal=idea_organizing")
        startDebugSession(_uiState.value.activeDomainId)
        _uiState.update {
            it.copy(
                selectedTab = AppTab.Conversation,
                conversationInput = it.conversationInput.ifBlank {
                    "我有一个想法想整理，请先帮我压缩成目标、约束、主要矛盾、关键变量、风险、最小试错和下一步行动。"
                },
                status = "已准备好整理想法，可修改后发送"
            )
        }
    }

    fun openArtifactLibrary() {
        _uiState.update {
            it.copy(
                selectedTab = AppTab.Library,
                selectedLibraryTab = LibraryTab.Artifacts,
                status = "已打开成果库"
            )
        }
    }

    fun runFirstLoopPrimaryAction(stage: FirstLoopStage) {
        when (stage) {
            FirstLoopStage.Domain -> prepareFirstDomainSetup()
            FirstLoopStage.Conversation -> startGuidedTextLearning()
            FirstLoopStage.Summary -> summarizeCurrentSession()
            FirstLoopStage.Artifact -> generateStudyNote()
            FirstLoopStage.Reuse -> openArtifactLibrary()
        }
    }

    fun updateConversationInput(value: String) {
        _uiState.update { it.copy(conversationInput = value) }
    }

    fun fillConversationPrompt(value: String) {
        _uiState.update {
            it.copy(
                selectedTab = AppTab.Conversation,
                conversationInput = value,
                status = "已填入建议问题，可修改后发送"
            )
        }
    }

    fun requestMemorySaveFromConversation() {
        sendConversationText("记住这个", clearInput = false)
    }

    fun updateDomainName(value: String) {
        _uiState.update { it.copy(domainName = value) }
    }

    fun updateDomainDescription(value: String) {
        _uiState.update { it.copy(domainDescription = value) }
    }

    fun updateDomainLearningGoal(value: String) {
        _uiState.update { it.copy(domainLearningGoal = value) }
    }

    fun updateDomainCurrentQuestion(value: String) {
        _uiState.update { it.copy(domainCurrentQuestion = value) }
    }

    fun updateDomainKeywords(value: String) {
        _uiState.update { it.copy(domainKeywords = value) }
    }

    fun updateDomainSearchQuery(value: String) {
        _uiState.update { it.copy(domainSearchQuery = value) }
    }

    fun clearDomainSearch() {
        _uiState.update {
            it.copy(
                domainSearchQuery = "",
                status = "已清空领域搜索"
            )
        }
    }

    fun createOrUpdateDomain() {
        val state = _uiState.value
        val name = state.domainName.trim()
        if (name.isBlank()) return
        val isEditing = state.domains.any { it.id == state.activeDomainId && it.id != BuiltInDomains.DEFAULT_DOMAIN_ID }
        if (!isEditing && !canCreateDomain()) {
            showLicenseLimit(LicenseLimitKind.Domain)
            return
        }
        viewModelScope.launch {
            val existing = state.domains.firstOrNull { it.id == state.activeDomainId && it.id != BuiltInDomains.DEFAULT_DOMAIN_ID }
            val now = System.currentTimeMillis()
            val domain = DomainEntity(
                id = existing?.id ?: "domain-${now}",
                name = name,
                description = state.domainDescription.trim(),
                learningGoal = state.domainLearningGoal.trim(),
                currentQuestion = state.domainCurrentQuestion.trim(),
                keywords = state.domainKeywords.trim(),
                status = "active",
                createdAt = existing?.createdAt ?: now,
                updatedAt = now,
                lastActiveAt = now
            )
            container.database.domainDao().upsert(domain)
            recordBetaEvent(
                name = if (existing == null) "domain_created" else "domain_updated",
                metadata = "is_new=${existing == null}",
                domainIdOverride = domain.id
            )
            _uiState.update {
                it.copy(
                    activeDomainId = domain.id,
                    selectedTab = AppTab.Domain,
                    status = "已保存领域：${domain.name}"
                )
            }
            startDebugSession(domain.id)
            refreshMemorySearch(_uiState.value.memorySearchAppliedQuery, updateStatus = false)
        }
    }

    fun selectDomain(domain: DomainEntity) {
        viewModelScope.launch {
            container.database.domainDao().markActive(domain.id, System.currentTimeMillis())
            _uiState.update {
                it.copy(
                    activeDomainId = domain.id,
                    domainName = domain.name,
                    domainDescription = domain.description,
                    domainLearningGoal = domain.learningGoal,
                    domainCurrentQuestion = domain.currentQuestion,
                    domainKeywords = domain.keywords,
                    domainSearchQuery = "",
                    status = "已切换领域：${domain.name}"
                )
            }
            startDebugSession(domain.id)
            refreshMemorySearch(_uiState.value.memorySearchAppliedQuery, updateStatus = false)
        }
    }

    fun updateVoiceCorrectionInput(value: String) {
        _uiState.update { it.copy(voiceCorrectionInput = value) }
    }

    fun loadLastTranscriptForCorrection() {
        val transcript = _uiState.value.lastVoiceTranscript.orEmpty()
        if (transcript.isBlank()) return
        _uiState.update {
            it.copy(
                voiceCorrectionInput = transcript,
                status = "已载入最近转写，可修改后重新发送"
            )
        }
    }

    fun sendVoiceCorrection() {
        val sessionId = _uiState.value.sessionId ?: return
        val text = _uiState.value.voiceCorrectionInput.trim()
        if (text.isBlank() || _uiState.value.sending) return
        licenseBlockForConversationText(text)?.let { message ->
            showLicenseLimit(LicenseLimitKind.Artifact, message)
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(sending = true, voiceCorrectionInput = "", status = "正在发送纠正后的文本") }
            runCatching {
                container.conversationRepository.sendText(sessionId, text)
            }.onSuccess { result ->
                val generatedArtifact = result.generatedArtifact
                _uiState.update {
                    it.copy(
                        sending = false,
                        lastVoiceTranscript = text,
                        selectedTab = if (generatedArtifact != null) AppTab.Library else it.selectedTab,
                        selectedLibraryTab = if (generatedArtifact != null) LibraryTab.Artifacts else it.selectedLibraryTab,
                        selectedArtifactId = generatedArtifact?.id ?: it.selectedArtifactId,
                        artifactEditContent = generatedArtifact?.content ?: it.artifactEditContent,
                        status = generatedArtifact?.let { artifact -> "已生成产出：${artifact.title}" }
                            ?: result.workflowIntent?.let { intent -> "已执行：${intent.displayName}" }
                            ?: "已按纠正文本生成回复",
                        lastInjectedMemorySnippets = result.injectedMemorySnippets,
                        lastContextExplanations = result.contextExplanations,
                        lastWebSearchSnippets = result.webSearchSnippets,
                        pendingMemorySave = result.pendingMemorySave,
                        pendingMemoryRecallQuery = result.pendingMemoryRecallQuery
                            ?: it.pendingMemoryRecallQuery.takeIf { result.pendingMemoryRecallCandidates.isEmpty() },
                        pendingMemoryRecallCandidates = result.pendingMemoryRecallCandidates
                            .ifEmpty { if (result.clearsPendingMemoryRecall()) emptyList() else it.pendingMemoryRecallCandidates },
                        pendingMemorySaveTargetCandidates = result.pendingMemorySaveTargetCandidates,
                        selectedContextMemoryIds = result.contextMemoryIds,
                        activeMemoryId = result.contextMemoryIds.toActiveMemoryId(it.activeMemoryId)
                    )
                }
                handleWorkflowSideEffects(result)
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        sending = false,
                        status = "纠正文本发送失败：${error.safeUiMessage()}"
                    )
                }
            }
        }
    }

    fun sendConversationInput() {
        val state = _uiState.value
        val text = state.conversationInput.trim()
        if (text.isBlank() || state.sending) return
        sendConversationText(text, clearInput = true)
    }

    private fun sendConversationText(text: String, clearInput: Boolean) {
        val state = _uiState.value
        val sessionId = state.sessionId ?: return
        licenseBlockForConversationText(text)?.let { message ->
            showLicenseLimit(LicenseLimitKind.Artifact, message)
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    sending = true,
                    conversationInput = if (clearInput) "" else it.conversationInput,
                    lastVoiceReply = null
                )
            }
            runCatching {
                container.conversationRepository.sendText(sessionId, text)
            }.onSuccess { result ->
                val generatedArtifact = result.generatedArtifact
                recordBetaEvent(
                    name = "conversation_sent",
                    metadata = "source=text rag=${result.ragMemoryCount} web=${result.webSearchSummary?.sourceCount ?: 0} artifact=${generatedArtifact?.type.orEmpty()}"
                )
                val status = generatedArtifact?.let { "已生成产出：${it.title}" }
                    ?: result.workflowIntent?.let { "已执行：${it.displayName}" }
                    ?: result.commandIntent?.let { "已识别命令：${it.displayName}" }
                    ?: result.webSearchSummary?.let { summary ->
                        "联网搜索：${summary.query}，${summary.statusText}，来源 ${summary.sourceCount} 条"
                    }
                    ?: "已保存对话，使用背景记忆 ${result.ragMemoryCount} 条"
                _uiState.update {
                    it.copy(
                        sending = false,
                        selectedTab = if (generatedArtifact != null) AppTab.Library else it.selectedTab,
                        selectedLibraryTab = if (generatedArtifact != null) LibraryTab.Artifacts else it.selectedLibraryTab,
                        selectedArtifactId = generatedArtifact?.id ?: it.selectedArtifactId,
                        artifactEditContent = generatedArtifact?.content ?: it.artifactEditContent,
                        status = status,
                        lastInjectedMemorySnippets = result.injectedMemorySnippets,
                        lastContextExplanations = result.contextExplanations,
                        lastWebSearchSnippets = result.webSearchSnippets,
                        pendingMemorySave = result.pendingMemorySave,
                        pendingMemoryRecallQuery = result.pendingMemoryRecallQuery
                            ?: it.pendingMemoryRecallQuery.takeIf { result.pendingMemoryRecallCandidates.isEmpty() },
                        pendingMemoryRecallCandidates = result.pendingMemoryRecallCandidates
                            .ifEmpty { if (result.clearsPendingMemoryRecall()) emptyList() else it.pendingMemoryRecallCandidates },
                        pendingMemorySaveTargetCandidates = result.pendingMemorySaveTargetCandidates,
                        selectedContextMemoryIds = result.contextMemoryIds,
                        activeMemoryId = result.contextMemoryIds.toActiveMemoryId(it.activeMemoryId)
                    )
                }
                handleWorkflowSideEffects(result)
            }.onFailure { error ->
                recordBetaEvent("conversation_failed", "source=text error=${error.safeUiMessage().take(120)}")
                _uiState.update {
                    it.copy(
                        sending = false,
                        status = "对话失败：${error.safeUiMessage()}"
                    )
                }
            }
        }
    }

    fun summarizeCurrentSession() {
        val sessionId = _uiState.value.sessionId ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(status = "正在总结本轮学习") }
            runCatching {
                container.conversationRepository.summarizeSession(sessionId)
            }.onSuccess { summary ->
                recordBetaEvent("session_summarized", "summary_id=${summary.id}")
                _uiState.update {
                    it.copy(
                        selectedLibraryTab = LibraryTab.Summaries,
                        status = "已生成本轮摘要：${summary.title}"
                    )
                }
            }.onFailure { error ->
                recordBetaEvent("session_summary_failed", "error=${error.safeUiMessage().take(120)}")
                _uiState.update { it.copy(status = "总结失败：${error.safeUiMessage()}") }
            }
        }
    }

    fun continueLastSession() {
        val domainId = _uiState.value.activeDomainId
        viewModelScope.launch {
            _uiState.update { it.copy(status = "正在恢复上次学习") }
            runCatching {
                container.conversationRepository.continueLastSessionWithContext(domainId)
            }.onSuccess { restore ->
                recordBetaEvent(
                    name = "continue_last_used",
                    metadata = "memory_count=${restore.memorySnippets.size} question_count=${restore.questionSnippets.size} has_summary=${restore.summarySnippet != null}"
                )
                bindSession(restore.session.id)
                _uiState.update {
                    it.copy(
                        selectedTab = AppTab.Conversation,
                        lastInjectedMemorySnippets = listOfNotNull(restore.summarySnippet) +
                            restore.questionSnippets +
                            restore.memorySnippets,
                        lastContextExplanations = emptyList(),
                        lastWebSearchSnippets = emptyList(),
                        status = "已继续上次：${restore.session.title ?: "学习会话"}，带入 ${restore.memorySnippets.size} 条记忆、${restore.questionSnippets.size} 个问题"
                    )
                }
            }.onFailure { error ->
                recordBetaEvent("continue_last_failed", "error=${error.safeUiMessage().take(120)}")
                _uiState.update { it.copy(status = "继续上次失败：${error.safeUiMessage()}") }
            }
        }
    }

    fun startNewLearningSession() {
        recordBetaEvent("new_session_started")
        startDebugSession(_uiState.value.activeDomainId)
        _uiState.update {
            it.copy(
                selectedTab = AppTab.Conversation,
                status = "已开始新的学习会话"
            )
        }
    }

    fun continueFromOpenQuestion(question: OpenQuestionEntity) {
        viewModelScope.launch {
            _uiState.update { it.copy(status = "正在从开放问题继续学习") }
            runCatching {
                container.conversationRepository.continueFromOpenQuestion(
                    domainId = question.domainId,
                    question = question.question
                )
            }.onSuccess { session ->
                container.database.openQuestionDao().updateStatus(
                    id = question.id,
                    status = "in_progress",
                    updatedAt = System.currentTimeMillis()
                )
                bindSession(session.id)
                _uiState.update {
                    it.copy(
                        activeDomainId = question.domainId,
                        selectedTab = AppTab.Conversation,
                        domainCurrentQuestion = question.question,
                        status = "已从开放问题继续：${question.question.take(32)}"
                    )
                }
            }.onFailure { error ->
                _uiState.update { it.copy(status = "继续开放问题失败：${error.safeUiMessage()}") }
            }
        }
    }

    fun markOpenQuestionResolved(question: OpenQuestionEntity) {
        viewModelScope.launch {
            runCatching {
                container.database.openQuestionDao().updateStatus(
                    id = question.id,
                    status = "resolved",
                    updatedAt = System.currentTimeMillis()
                )
            }.onSuccess {
                _uiState.update { it.copy(status = "已标记完成：${question.question.take(32)}") }
            }.onFailure { error ->
                _uiState.update { it.copy(status = "更新问题状态失败：${error.safeUiMessage()}") }
            }
        }
    }

    fun reopenOpenQuestion(question: OpenQuestionEntity) {
        viewModelScope.launch {
            runCatching {
                container.database.openQuestionDao().updateStatus(
                    id = question.id,
                    status = "open",
                    updatedAt = System.currentTimeMillis()
                )
            }.onSuccess {
                _uiState.update { it.copy(status = "已重新打开问题：${question.question.take(32)}") }
            }.onFailure { error ->
                _uiState.update { it.copy(status = "重新打开问题失败：${error.safeUiMessage()}") }
            }
        }
    }

    fun archiveOpenQuestion(question: OpenQuestionEntity) {
        viewModelScope.launch {
            runCatching {
                container.database.openQuestionDao().updateStatus(
                    id = question.id,
                    status = "archived",
                    updatedAt = System.currentTimeMillis()
                )
            }.onSuccess {
                _uiState.update { it.copy(status = "已归档问题：${question.question.take(32)}") }
            }.onFailure { error ->
                _uiState.update { it.copy(status = "归档问题失败：${error.safeUiMessage()}") }
            }
        }
    }

    fun generateStudyNote() {
        generateOutputArtifact("study_note")
    }

    fun generateQuestionTree() {
        generateOutputArtifact("question_tree")
    }

    fun generateDecisionMemo() {
        generateOutputArtifact("decision_memo")
    }

    fun generateActionPlan() {
        generateOutputArtifact("action_plan")
    }

    fun selectArtifactTemplate(type: String) {
        val preset = ArtifactTemplateCatalog.find(type)
        _uiState.update {
            it.copy(
                selectedArtifactTemplateType = preset.type,
                status = "已选择产出模板：${preset.label}"
            )
        }
    }

    fun selectArtifactDepth(depth: String) {
        val safeDepth = ArtifactGenerationOptions(depth = depth).normalizedDepth
        _uiState.update {
            it.copy(
                artifactDepth = safeDepth,
                status = "已设置产出深度：${safeDepth.artifactOptionLabel()}"
            )
        }
    }

    fun selectArtifactPurpose(purpose: String) {
        val safePurpose = ArtifactGenerationOptions(purpose = purpose).normalizedPurpose
        _uiState.update {
            it.copy(
                artifactPurpose = safePurpose,
                status = "已设置产出用途：${safePurpose.artifactOptionLabel()}"
            )
        }
    }

    fun updateArtifactIncludeContrarian(enabled: Boolean) {
        _uiState.update {
            it.copy(
                artifactIncludeContrarian = enabled,
                status = if (enabled) "产出会包含反方观点或风险" else "产出不强制包含反方观点"
            )
        }
    }

    fun updateArtifactIncludeActions(enabled: Boolean) {
        _uiState.update {
            it.copy(
                artifactIncludeActions = enabled,
                status = if (enabled) "产出会包含下一步行动" else "产出不强制包含行动项"
            )
        }
    }

    fun generateSelectedArtifactTemplate() {
        val type = ArtifactTemplateCatalog.find(_uiState.value.selectedArtifactTemplateType).type
        if (type == "weekly_review") {
            generateWeeklyReview()
        } else {
            generateOutputArtifact(type)
        }
    }

    fun generateWeeklyReview() {
        if (!canCreateArtifact()) {
            showLicenseLimit(LicenseLimitKind.Artifact)
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(status = "正在生成当前领域周复盘") }
            runCatching {
                val sessionId = ensureArtifactSessionId()
                container.conversationRepository.generateWeeklyReviewArtifact(
                    sessionId = sessionId,
                    options = _uiState.value.toArtifactGenerationOptions()
                )
            }.onSuccess { artifact ->
                recordBetaEvent("artifact_generated", "type=${artifact.type} artifact_id=${artifact.id}")
                _uiState.update {
                    it.copy(
                        selectedTab = AppTab.Library,
                        selectedLibraryTab = LibraryTab.Artifacts,
                        selectedArtifactId = artifact.id,
                        artifactEditContent = artifact.content,
                        status = "已生成周复盘：${artifact.title}"
                    )
                }
            }.onFailure { error ->
                recordBetaEvent("artifact_generation_failed", "type=weekly_review error=${error.safeUiMessage().take(120)}")
                _uiState.update { it.copy(status = "生成周复盘失败：${error.safeUiMessage()}") }
            }
        }
    }

    private fun generateOutputArtifact(type: String) {
        if (!canCreateArtifact()) {
            showLicenseLimit(LicenseLimitKind.Artifact)
            return
        }
        viewModelScope.launch {
            val preset = ArtifactTemplateCatalog.find(type)
            _uiState.update { it.copy(status = "正在生成${preset.label}") }
            runCatching {
                val sessionId = ensureArtifactSessionId()
                container.conversationRepository.generateOutputArtifact(
                    sessionId = sessionId,
                    type = preset.type,
                    options = _uiState.value.toArtifactGenerationOptions()
                )
            }.onSuccess { artifact ->
                recordBetaEvent("artifact_generated", "type=${artifact.type} artifact_id=${artifact.id}")
                _uiState.update {
                    it.copy(
                        selectedTab = AppTab.Library,
                        selectedLibraryTab = LibraryTab.Artifacts,
                        selectedArtifactId = artifact.id,
                        artifactEditContent = artifact.content,
                        status = "已生成产出：${artifact.title}"
                    )
                }
            }.onFailure { error ->
                recordBetaEvent("artifact_generation_failed", "type=$type error=${error.safeUiMessage().take(120)}")
                _uiState.update { it.copy(status = "生成产出失败：${error.safeUiMessage()}") }
            }
        }
    }

    private suspend fun ensureArtifactSessionId(): String {
        _uiState.value.sessionId?.let { return it }
        val session = container.conversationRepository.createDebugSession(_uiState.value.activeDomainId)
        _uiState.update {
            it.copy(
                sessionId = session.id,
                status = "已为产出创建当前领域会话"
            )
        }
        return session.id
    }

    private fun MainUiState.toArtifactGenerationOptions(): ArtifactGenerationOptions =
        ArtifactGenerationOptions(
            depth = artifactDepth,
            purpose = artifactPurpose,
            includeContrarian = artifactIncludeContrarian,
            includeActions = artifactIncludeActions
        )

    fun openArtifact(artifact: OutputArtifactEntity) {
        _uiState.update {
            it.copy(
                selectedTab = AppTab.Library,
                selectedLibraryTab = LibraryTab.Artifacts,
                selectedArtifactId = artifact.id,
                artifactEditContent = artifact.content,
                pendingDeleteArtifactId = null,
                status = "正在查看产出：${artifact.title}"
            )
        }
    }

    fun closeArtifactDetail() {
        _uiState.update {
            it.copy(
                selectedArtifactId = null,
                artifactEditContent = "",
                pendingDeleteArtifactId = null,
                status = "已关闭产出详情"
            )
        }
    }

    fun updateArtifactEditContent(value: String) {
        _uiState.update { it.copy(artifactEditContent = value) }
    }

    fun saveArtifactEdits() {
        val state = _uiState.value
        val artifact = state.outputArtifacts.firstOrNull { it.id == state.selectedArtifactId } ?: return
        viewModelScope.launch {
            runCatching {
                val updated = artifact.copy(
                    content = state.artifactEditContent,
                    status = "edited",
                    updatedAt = System.currentTimeMillis()
                )
                container.database.outputArtifactDao().upsert(updated)
                updated
            }.onSuccess { updated ->
                _uiState.update {
                    it.copy(
                        selectedArtifactId = updated.id,
                        artifactEditContent = updated.content,
                        status = "已保存产出：${updated.title}"
                    )
                }
            }.onFailure { error ->
                _uiState.update { it.copy(status = "保存产出失败：${error.safeUiMessage()}") }
            }
        }
    }

    fun copyArtifactMarkdown(artifact: OutputArtifactEntity) {
        runCatching {
            container.copyTextToClipboard(artifact.title, artifact.content)
        }.onSuccess {
            _uiState.update { it.copy(status = "已复制产出 Markdown：${artifact.title}") }
        }.onFailure { error ->
            _uiState.update { it.copy(status = "复制失败：${error.safeUiMessage()}") }
        }
    }

    fun exportArtifact(artifact: OutputArtifactEntity) {
        viewModelScope.launch {
            runCatching {
                val safeName = artifact.title.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "-").take(48)
                val file = withContext(Dispatchers.IO) {
                    container.writeExportFile("$safeName.md", artifact.content)
                }
                val exported = artifact.copy(status = "exported", updatedAt = System.currentTimeMillis())
                container.database.outputArtifactDao().upsert(exported)
                val path = file.absolutePath
                recordBetaEvent("artifact_exported", "artifact_id=${exported.id} type=${exported.type}")
                _uiState.update {
                    it.copy(
                        artifactEditContent = if (it.selectedArtifactId == exported.id) exported.content else it.artifactEditContent,
                        status = "已导出：$path"
                    )
                }
            }.onFailure { error ->
                recordBetaEvent("artifact_export_failed", "artifact_id=${artifact.id} error=${error.safeUiMessage().take(120)}")
                _uiState.update { it.copy(status = "导出产出失败：${error.safeUiMessage()}") }
            }
        }
    }

    fun saveExternalExportSettings(settings: ExternalExportSettings) {
        viewModelScope.launch {
            runCatching {
                container.settingsRepository.saveExternalExportSettings(settings)
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        externalExportSettings = settings,
                        externalExportConfigErrors = settings.validationErrors(),
                        status = "已保存外部导出设置"
                    )
                }
            }.onFailure { error ->
                _uiState.update { it.copy(status = "保存外部导出设置失败：${error.safeUiMessage()}") }
            }
        }
    }

    fun exportArtifactToNotion(artifact: OutputArtifactEntity) {
        val state = _uiState.value
        val settings = state.externalExportSettings
        val errors = settings.validationErrors()
        if (errors.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    externalExportConfigErrors = errors,
                    status = "Notion 导出配置不完整：${errors.joinToString { "${it.field}: ${it.message}" }}"
                )
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(notionExporting = true, notionExportResult = null) }
            runCatching {
                val domainName = _uiState.value.domains.firstOrNull { it.id == artifact.domainId }?.name.orEmpty()
                withContext(Dispatchers.IO) {
                    container.notionExporter.exportArtifact(
                        config = settings.requireNotionConfig(),
                        artifact = artifact,
                        domainName = domainName
                    )
                }
            }.onSuccess { result ->
                val exported = artifact.copy(status = "exported", updatedAt = System.currentTimeMillis())
                container.database.outputArtifactDao().upsert(exported)
                recordBetaEvent(
                    "artifact_notion_exported",
                    "artifact_id=${artifact.id} type=${artifact.type} page_id=${result.pageId.take(8)}"
                )
                _uiState.update {
                    it.copy(
                        notionExporting = false,
                        notionExportResult = result.url.ifBlank { result.pageId },
                        artifactEditContent = if (it.selectedArtifactId == artifact.id) exported.content else it.artifactEditContent,
                        status = "已导出到 Notion：${result.url.ifBlank { result.pageId }}"
                    )
                }
            }.onFailure { error ->
                recordBetaEvent("artifact_notion_export_failed", "artifact_id=${artifact.id} error=${error.safeUiMessage().take(120)}")
                _uiState.update {
                    it.copy(
                        notionExporting = false,
                        notionExportResult = error.safeUiMessage(),
                        status = "导出 Notion 失败：${error.safeUiMessage()}"
                    )
                }
            }
        }
    }

    private fun handleWorkflowSideEffects(result: SendTextResult) {
        when (result.workflowIntent?.action) {
            ConversationWorkflowAction.ExportLatestArtifact -> exportLatestArtifactForActiveDomain()
            else -> Unit
        }
    }

    fun exportLatestArtifactForActiveDomain() {
        val state = _uiState.value
        val artifact = state.outputArtifacts
            .filter { it.domainId == state.activeDomainId }
            .maxByOrNull { it.updatedAt }

        if (artifact == null) {
            _uiState.update {
                it.copy(
                    selectedTab = AppTab.Library,
                    selectedLibraryTab = LibraryTab.Artifacts,
                    status = "当前领域还没有可导出的成果。可以先说“生成学习笔记”或“生成问题树”。"
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                selectedTab = AppTab.Library,
                selectedLibraryTab = LibraryTab.Artifacts,
                selectedArtifactId = artifact.id,
                artifactEditContent = artifact.content,
                status = "正在导出最近成果：${artifact.title}"
            )
        }
        exportArtifact(artifact)
    }

    fun continueFromArtifact(artifact: OutputArtifactEntity) {
        val prompt = "请基于成果《${artifact.title}》继续深入：指出它最值得继续追问的三个问题，并建议下一轮学习路径。"
        _uiState.update {
            it.copy(
                selectedTab = AppTab.Conversation,
                conversationInput = prompt,
                status = "已从成果继续提问：${artifact.title}"
            )
        }
    }

    fun generateStudyPlanFromMaterial(memory: MemoryCardEntity) {
        if (!canCreateArtifact()) {
            showLicenseLimit(LicenseLimitKind.Artifact)
            return
        }
        viewModelScope.launch {
            runCatching {
                container.conversationRepository.generateMaterialStudyPlan(memory)
            }.onSuccess { result ->
                recordBetaEvent(
                    MATERIAL_STUDY_PLAN_GENERATED_EVENT,
                    "memory_id=${memory.id} artifact_id=${result.artifact.id} questions=${result.questionCount} llm=${result.usedLlm}"
                )
                _uiState.update {
                    it.copy(
                        selectedTab = AppTab.Library,
                        selectedLibraryTab = LibraryTab.Artifacts,
                        selectedArtifactId = result.artifact.id,
                        artifactEditContent = result.artifact.content,
                        status = "已生成资料摘要和 ${result.questionCount} 个开放问题：${memory.title}${if (result.usedLlm) "（LLM 增强）" else "（本地规则）"}"
                    )
                }
            }.onFailure { error ->
                recordBetaEvent(
                    "material_study_plan_failed",
                    "memory_id=${memory.id} error=${error.safeUiMessage().take(120)}"
                )
                _uiState.update { it.copy(status = "生成资料学习入口失败：${error.safeUiMessage()}") }
            }
        }
    }

    fun requestDeleteArtifact(artifact: OutputArtifactEntity) {
        _uiState.update {
            it.copy(
                pendingDeleteArtifactId = artifact.id,
                status = "再次确认后删除成果：${artifact.title}"
            )
        }
    }

    fun cancelDeleteArtifact() {
        _uiState.update {
            it.copy(
                pendingDeleteArtifactId = null,
                status = "已取消删除成果"
            )
        }
    }

    fun confirmDeleteArtifact(artifact: OutputArtifactEntity) {
        if (_uiState.value.pendingDeleteArtifactId != artifact.id) {
            requestDeleteArtifact(artifact)
            return
        }
        viewModelScope.launch {
            runCatching {
                container.database.outputArtifactDao().deleteById(artifact.id)
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        selectedArtifactId = if (it.selectedArtifactId == artifact.id) null else it.selectedArtifactId,
                        artifactEditContent = if (it.selectedArtifactId == artifact.id) "" else it.artifactEditContent,
                        pendingDeleteArtifactId = null,
                        status = "已删除成果：${artifact.title}"
                    )
                }
            }.onFailure { error ->
                _uiState.update { it.copy(status = "删除成果失败：${error.safeUiMessage()}") }
            }
        }
    }

    fun updateMemoryTitle(value: String) {
        _uiState.update { it.copy(memoryTitle = value) }
    }

    fun updateMemoryContent(value: String) {
        _uiState.update { it.copy(memoryContent = value) }
    }

    fun updateMemoryType(value: String) {
        _uiState.update { it.copy(memoryType = value) }
    }

    fun updateMemoryProjectTag(value: String) {
        _uiState.update { it.copy(memoryProjectTag = value) }
    }

    fun updateMemorySearch(value: String) {
        _uiState.update { it.copy(memorySearch = value) }
    }

    fun searchMemory() {
        refreshMemorySearch(_uiState.value.memorySearch, updateStatus = true)
    }

    fun clearMemorySearch() {
        searchJob?.cancel()
        _uiState.update {
            it.copy(
                memorySearch = "",
                memorySearchAppliedQuery = "",
                visibleMemories = it.allMemories,
                status = "已清空搜索，显示全部 ${it.allMemories.size} 条记忆"
            )
        }
    }

    fun createMemoryCard() {
        val state = _uiState.value
        val content = state.memoryContent.trim()
        if (content.isBlank()) return
        val editingId = state.editingMemoryId
        if (editingId == null && !canCreateMemory()) {
            showLicenseLimit(LicenseLimitKind.Memory)
            return
        }

        viewModelScope.launch {
            if (editingId == null) {
                container.memoryRepository.createMemory(
                    title = state.memoryTitle.trim().ifBlank { "手动记忆" },
                    content = content,
                    type = state.memoryType.trim().ifBlank { "note" },
                    domainId = state.activeDomainId,
                    projectTag = state.memoryProjectTag,
                    sourceSessionId = state.sessionId,
                    sourceTurnId = null
                )
            } else {
                container.memoryRepository.updateMemory(
                    memoryId = editingId,
                    title = state.memoryTitle,
                    content = content,
                    type = state.memoryType,
                    projectTag = state.memoryProjectTag,
                    domainId = state.activeDomainId
                )
            }
            _uiState.update {
                it.copy(
                    memoryTitle = "",
                    memoryContent = "",
                    memoryProjectTag = "",
                    editingMemoryId = null,
                    pendingMemorySave = null,
                    status = if (editingId == null) "记忆已保存" else "记忆已更新"
                )
            }
            recordBetaEvent(
                name = if (editingId == null) "memory_manual_saved" else "memory_manual_updated",
                metadata = "type=${state.memoryType.trim().ifBlank { "note" }}"
            )
            val appliedQuery = _uiState.value.memorySearchAppliedQuery
            refreshMemorySearch(appliedQuery, updateStatus = false)
        }
    }

    fun confirmPendingMemorySave() {
        val preview = _uiState.value.pendingMemorySave ?: return
        viewModelScope.launch {
            runCatching {
                container.conversationRepository.confirmMemorySave(preview)
            }.onSuccess { memory ->
                recordBetaEvent(
                    name = if (preview.willMerge) "memory_preview_merged" else "memory_preview_confirmed",
                    metadata = "type=${memory.type} memory_id=${memory.id}"
                )
                _uiState.update {
                    it.copy(
                        pendingMemorySave = null,
                        pendingMemorySaveTargetCandidates = emptyList(),
                        selectedMemoryId = memory.id,
                        selectedMemorySourceTurns = emptyList(),
                        status = if (preview.willMerge) {
                            "已更新记忆：${memory.title}"
                        } else {
                            "已保存记忆：${memory.title}"
                        }
                    )
                }
                loadMemorySourceTurns(memory)
                val appliedQuery = _uiState.value.memorySearchAppliedQuery
                refreshMemorySearch(appliedQuery, updateStatus = false)
            }.onFailure { error ->
                recordBetaEvent("memory_preview_confirm_failed", "error=${error.safeUiMessage().take(120)}")
                _uiState.update { it.copy(status = "保存待确认记忆失败：${error.safeUiMessage()}") }
            }
        }
    }

    fun choosePendingMemorySaveTarget(memory: MemoryCardEntity) {
        val preview = _uiState.value.pendingMemorySave ?: return
        _uiState.update {
            it.copy(
                pendingMemorySave = preview.copy(
                    targetMemoryId = memory.id,
                    willMerge = true,
                    targetMemoryTitle = memory.title,
                    mergeReason = "你手动选择了这条记忆，本次保存会补充到原卡片。"
                ),
                pendingMemorySaveTargetCandidates = emptyList(),
                status = "已选择更新记忆：${memory.title}"
            )
        }
    }

    fun keepPendingMemorySaveAsNew() {
        val preview = _uiState.value.pendingMemorySave ?: return
        _uiState.update {
            it.copy(
                pendingMemorySave = preview.copy(
                    targetMemoryId = null,
                    willMerge = false,
                    targetMemoryTitle = null,
                    mergeReason = "你选择保存为新记忆。"
                ),
                pendingMemorySaveTargetCandidates = emptyList(),
                status = "本次将保存为新记忆"
            )
        }
    }

    fun editPendingMemorySave() {
        val preview = _uiState.value.pendingMemorySave ?: return
        _uiState.update {
            it.copy(
                    selectedTab = AppTab.Library,
                    selectedLibraryTab = LibraryTab.Memories,
                memoryTitle = preview.title,
                memoryContent = preview.content,
                memoryType = preview.type,
                memoryProjectTag = preview.projectTag.orEmpty(),
                editingMemoryId = preview.targetMemoryId,
                status = "请修改待确认记忆后保存"
            )
        }
    }

    fun cancelPendingMemorySave() {
        _uiState.update {
            it.copy(
                pendingMemorySave = null,
                status = "已取消保存这条记忆"
            )
        }
    }

    fun editMemoryCard(memory: MemoryCardEntity) {
        _uiState.update {
            it.copy(
                selectedMemoryId = memory.id,
                memoryTitle = memory.title,
                memoryContent = memory.content,
                memoryType = memory.type,
                memoryProjectTag = memory.projectTag.orEmpty(),
                editingMemoryId = memory.id,
                status = "正在编辑记忆：${memory.title}"
            )
        }
    }

    fun cancelMemoryEdit() {
        _uiState.update {
            it.copy(
                memoryTitle = "",
                memoryContent = "",
                memoryType = "note",
                memoryProjectTag = "",
                editingMemoryId = null,
                status = "已取消编辑"
            )
        }
    }

    fun openMemoryCard(memory: MemoryCardEntity) {
        _uiState.update {
            it.copy(
                selectedMemoryId = memory.id,
                selectedMemorySourceTurns = emptyList(),
                pendingDeleteMemoryId = null,
                status = "正在查看记忆：${memory.title}"
            )
        }
        loadMemorySourceTurns(memory)
    }

    fun toggleMemoryContext(memory: MemoryCardEntity) {
        val sessionId = _uiState.value.sessionId ?: return
        _uiState.update { state ->
            val nextIds = if (memory.id in state.selectedContextMemoryIds) {
                state.selectedContextMemoryIds - memory.id
            } else {
                state.selectedContextMemoryIds + memory.id
            }
            container.conversationRepository.setContextMemories(sessionId, nextIds)
            state.copy(
                selectedContextMemoryIds = nextIds,
                activeMemoryId = nextIds.toActiveMemoryId(state.activeMemoryId),
                status = if (nextIds.isEmpty()) {
                    "已清空当前记忆背景"
                } else {
                    "当前背景：${nextIds.size} 条记忆"
                }
            )
        }
    }

    fun useRecallCandidate(memory: MemoryCardEntity) {
        val sessionId = _uiState.value.sessionId ?: return
        val nextIds = (_uiState.value.selectedContextMemoryIds + memory.id).distinct()
        container.conversationRepository.setContextMemories(sessionId, nextIds)
        _uiState.update {
            it.copy(
                selectedContextMemoryIds = nextIds,
                activeMemoryId = nextIds.toActiveMemoryId(it.activeMemoryId),
                pendingMemoryRecallCandidates = emptyList(),
                pendingMemoryRecallQuery = null,
                status = "已加入当前背景：${memory.title}"
            )
        }
    }

    fun useAllRecallCandidates() {
        val sessionId = _uiState.value.sessionId ?: return
        val candidateIds = _uiState.value.pendingMemoryRecallCandidates.map { it.id }
        if (candidateIds.isEmpty()) return
        val nextIds = (_uiState.value.selectedContextMemoryIds + candidateIds).distinct()
        container.conversationRepository.setContextMemories(sessionId, nextIds)
        _uiState.update {
            it.copy(
                selectedContextMemoryIds = nextIds,
                activeMemoryId = nextIds.toActiveMemoryId(it.activeMemoryId),
                pendingMemoryRecallCandidates = emptyList(),
                pendingMemoryRecallQuery = null,
                status = "已把 ${candidateIds.size} 条候选记忆加入当前背景"
            )
        }
    }

    fun clearMemoryContext() {
        val sessionId = _uiState.value.sessionId
        if (sessionId != null) {
            container.conversationRepository.clearContextMemories(sessionId)
        }
        _uiState.update {
            it.copy(
                selectedContextMemoryIds = emptyList(),
                activeMemoryId = null,
                pendingMemoryRecallCandidates = emptyList(),
                pendingMemoryRecallQuery = null,
                pendingMemorySaveTargetCandidates = emptyList(),
                status = "已清空当前记忆背景"
            )
        }
    }

    fun closeMemoryDetail() {
        _uiState.update {
            it.copy(
                selectedMemoryId = null,
                selectedMemorySourceTurns = emptyList(),
                pendingDeleteMemoryId = null,
                status = "已关闭记忆详情"
            )
        }
    }

    fun continueFromMemory(memory: MemoryCardEntity) {
        val prompt = "请基于记忆《${memory.title}》继续深入：${memory.summary.ifBlank { memory.content }.take(220)}。请给我三个下一步问题，并建议先问哪一个。"
        val sessionId = _uiState.value.sessionId
        if (sessionId != null) {
            container.conversationRepository.setContextMemories(sessionId, listOf(memory.id))
        }
        _uiState.update {
            it.copy(
                selectedTab = AppTab.Conversation,
                activeMemoryId = memory.id,
                selectedContextMemoryIds = listOf(memory.id),
                pendingMemoryRecallCandidates = emptyList(),
                pendingMemoryRecallQuery = null,
                conversationInput = prompt,
                status = "已从记忆继续提问：${memory.title}"
            )
        }
    }

    fun toggleMemoryPinned(memory: MemoryCardEntity) {
        viewModelScope.launch {
            container.memoryRepository.setPinned(memory.id, !memory.userPinned)
            _uiState.update { it.copy(status = if (memory.userPinned) "已取消置顶" else "已置顶记忆") }
        }
    }

    fun requestDeleteMemoryCard(memory: MemoryCardEntity) {
        _uiState.update {
            it.copy(
                pendingDeleteMemoryId = memory.id,
                status = "再次确认后删除记忆：${memory.title}"
            )
        }
    }

    fun cancelDeleteMemoryCard() {
        _uiState.update {
            it.copy(
                pendingDeleteMemoryId = null,
                status = "已取消删除记忆"
            )
        }
    }

    fun confirmDeleteMemoryCard(memory: MemoryCardEntity) {
        if (_uiState.value.pendingDeleteMemoryId != memory.id) {
            requestDeleteMemoryCard(memory)
            return
        }
        viewModelScope.launch {
            container.memoryRepository.deleteMemory(memory.id)
            _uiState.update {
                it.copy(
                    selectedMemoryId = if (it.selectedMemoryId == memory.id) null else it.selectedMemoryId,
                    selectedMemorySourceTurns = if (it.selectedMemoryId == memory.id) emptyList() else it.selectedMemorySourceTurns,
                    activeMemoryId = if (it.activeMemoryId == memory.id) null else it.activeMemoryId,
                    selectedContextMemoryIds = it.selectedContextMemoryIds - memory.id,
                    selectedExportMemoryIds = it.selectedExportMemoryIds - memory.id,
                    pendingDeleteMemoryId = null,
                    status = "已删除记忆：${memory.title}"
                )
            }
            val appliedQuery = _uiState.value.memorySearchAppliedQuery
            refreshMemorySearch(appliedQuery, updateStatus = false)
        }
    }

    fun exportMemories() {
        viewModelScope.launch {
            runCatching {
                val file = withContext(Dispatchers.IO) {
                    val json = container.localDataExporter.exportJson()
                    container.writeExportFile(localDataJsonBackupFileName(), json)
                }
                file.absolutePath
            }.onSuccess { path ->
                _uiState.update {
                    it.copy(
                        memoryExportResult = path,
                        status = "已导出记忆：$path"
                    )
                }
            }.onFailure { error ->
                _uiState.update { it.copy(status = "导出失败：${error.safeUiMessage()}") }
            }
        }
    }

    fun toggleMemoryExportSelection(memory: MemoryCardEntity) {
        _uiState.update { state ->
            val nextIds = if (memory.id in state.selectedExportMemoryIds) {
                state.selectedExportMemoryIds - memory.id
            } else {
                state.selectedExportMemoryIds + memory.id
            }
            state.copy(
                selectedExportMemoryIds = nextIds,
                status = if (nextIds.isEmpty()) {
                    "未选择导出记忆"
                } else {
                    "已选择 ${nextIds.size} 条记忆用于导出"
                }
            )
        }
    }

    fun clearMemoryExportSelection() {
        _uiState.update {
            it.copy(
                selectedExportMemoryIds = emptyList(),
                status = "已清空导出选择"
            )
        }
    }

    fun selectMemoryExportTemplate(template: String) {
        val normalized = when (template) {
            MEMORY_EXPORT_TEMPLATE_STUDY_NOTE,
            MEMORY_EXPORT_TEMPLATE_QUESTION_TREE,
            MEMORY_EXPORT_TEMPLATE_ACTION_PLAN -> template
            else -> MEMORY_EXPORT_TEMPLATE_RAW
        }
        _uiState.update {
            it.copy(
                memoryExportTemplate = normalized,
                status = "已切换记忆整理格式：${normalized.toMemoryExportTemplateLabel()}"
            )
        }
    }

    fun updateMemoryExportIncludeSourceDialogue(enabled: Boolean) {
        _uiState.update {
            it.copy(
                memoryExportIncludeSourceDialogue = enabled,
                status = if (enabled) {
                    "导出会包含来源原始对话"
                } else {
                    "导出只包含整理后的记忆内容"
                }
            )
        }
    }

    fun exportSelectedMemoriesMarkdown() {
        val state = _uiState.value
        val selectedMemories = state.selectedExportMemoryIds
            .mapNotNull { id -> state.allMemories.firstOrNull { it.id == id } }
        if (selectedMemories.isEmpty()) {
            _uiState.update { it.copy(status = "请先在记忆库选择要导出的记忆") }
            return
        }
        viewModelScope.launch {
            runCatching {
                val file = withContext(Dispatchers.IO) {
                    val content = buildSelectedMemoryExportMarkdown(selectedMemories)
                    container.writeExportFile(
                        fileName = selectedMemories.memoryExportFileName(),
                        content = content
                    )
                }
                file.absolutePath
            }.onSuccess { path ->
                _uiState.update {
                    it.copy(
                        memoryExportResult = path,
                        status = "已导出 ${selectedMemories.size} 条记忆：$path"
                    )
                }
            }.onFailure { error ->
                _uiState.update { it.copy(status = "导出所选记忆失败：${error.safeUiMessage()}") }
            }
        }
    }

    fun shareSelectedMemoriesMarkdown() {
        val state = _uiState.value
        val selectedMemories = state.selectedExportMemoryIds
            .mapNotNull { id -> state.allMemories.firstOrNull { it.id == id } }
        if (selectedMemories.isEmpty()) {
            _uiState.update { it.copy(status = "请先在记忆库选择要分享的记忆") }
            return
        }
        viewModelScope.launch {
            runCatching {
                val file = withContext(Dispatchers.IO) {
                    val content = buildSelectedMemoryExportMarkdown(selectedMemories)
                    container.writeExportFile(
                        fileName = selectedMemories.memoryExportFileName(),
                        content = content
                    )
                }
                container.shareExportFile(
                    file = file,
                    title = "分享所选记忆 Markdown",
                    mimeType = "text/markdown"
                )
                file.absolutePath
            }.onSuccess { path ->
                _uiState.update {
                    it.copy(memoryExportResult = path, status = "已生成并打开所选记忆分享：$path")
                }
            }.onFailure { error ->
                _uiState.update { it.copy(status = "分享所选记忆失败：${error.safeUiMessage()}") }
            }
        }
    }

    fun shareSelectedMemoriesObsidianZip() {
        val state = _uiState.value
        val selectedMemories = state.selectedExportMemoryIds
            .mapNotNull { id -> state.allMemories.firstOrNull { it.id == id } }
        if (selectedMemories.isEmpty()) {
            _uiState.update { it.copy(status = "请先在记忆库选择要导出的记忆") }
            return
        }
        viewModelScope.launch {
            runCatching {
                val file = withContext(Dispatchers.IO) {
                    val template = _uiState.value.memoryExportTemplate
                    val includeSourceDialogue = _uiState.value.memoryExportIncludeSourceDialogue
                    container.writeExportZip(
                        fileName = "aiearbudmemory-selected-memories-${System.currentTimeMillis()}.zip",
                        files = selectedMemories.associate { memory ->
                            val sourceTurns = if (includeSourceDialogue) {
                                container.database.turnDao().getTurnsByIds(memory.sourceTurnIdList())
                            } else {
                                emptyList()
                            }
                            "memories/${memory.safeMemoryMarkdownFileName()}" to
                                listOf(memory).toSelectedMemoryMarkdown(
                                    template = template,
                                    sourceTurnsByMemory = mapOf(memory.id to sourceTurns)
                                )
                        }
                    )
                }
                container.shareExportFile(
                    file = file,
                    title = "分享所选记忆 Obsidian ZIP"
                )
                file.absolutePath
            }.onSuccess { path ->
                _uiState.update {
                    it.copy(memoryExportResult = path, status = "已生成并打开 Obsidian ZIP 分享：$path")
                }
            }.onFailure { error ->
                _uiState.update { it.copy(status = "分享 Obsidian ZIP 失败：${error.safeUiMessage()}") }
            }
        }
    }

    fun exportSelectedMemoriesToNotion() {
        val state = _uiState.value
        val selectedMemories = state.selectedExportMemoryIds
            .mapNotNull { id -> state.allMemories.firstOrNull { it.id == id } }
        if (selectedMemories.isEmpty()) {
            _uiState.update { it.copy(status = "请先在记忆库选择要导出到 Notion 的记忆") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(notionExporting = true, notionExportResult = null, status = "正在导出所选记忆到 Notion") }
            runCatching {
                val artifact = OutputArtifactEntity(
                    id = "selected-memory-export-${UUID.randomUUID()}",
                    domainId = BuiltInDomains.DEFAULT_DOMAIN_ID,
                    type = "memory_export",
                    title = "所选记忆导出",
                    content = buildSelectedMemoryExportMarkdown(selectedMemories),
                    sourceSessionIds = selectedMemories.mapNotNull { it.sourceSessionId }.distinct().joinToString(","),
                    sourceMemoryIds = selectedMemories.joinToString(",") { it.id },
                    status = "exported",
                    createdAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis()
                )
                container.notionExporter.exportArtifact(
                    config = _uiState.value.externalExportSettings.requireNotionConfig(),
                    artifact = artifact,
                    domainName = "所选记忆"
                )
            }.onSuccess { result ->
                _uiState.update {
                    it.copy(
                        notionExporting = false,
                        notionExportResult = result.url.ifBlank { result.pageId },
                        status = "已导出所选记忆到 Notion：${result.url.ifBlank { result.pageId }}"
                    )
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        notionExporting = false,
                        notionExportResult = error.safeUiMessage(),
                        status = "导出所选记忆到 Notion 失败：${error.safeUiMessage()}"
                    )
                }
            }
        }
    }

    fun shareLocalDataJsonBackup() {
        viewModelScope.launch {
            runCatching {
                val file = withContext(Dispatchers.IO) {
                    val json = container.localDataExporter.exportJson()
                    container.writeExportFile(localDataJsonBackupFileName(), json)
                }
                container.shareExportFile(
                    file = file,
                    title = "\u5206\u4eab AiEarbudMemory JSON \u5907\u4efd",
                    mimeType = "application/json"
                )
                file.absolutePath
            }.onSuccess { path ->
                _uiState.update {
                    it.copy(
                        memoryExportResult = path,
                        status = "\u5df2\u751f\u6210\u5e76\u6253\u5f00 JSON \u5907\u4efd\u5206\u4eab\uff1a$path"
                    )
                }
            }.onFailure { error ->
                _uiState.update { it.copy(status = "\u5206\u4eab JSON \u5907\u4efd\u5931\u8d25\uff1a${error.safeUiMessage()}") }
            }
        }
    }

    fun localDataJsonBackupFileName(): String =
        "aiearbudmemory-export-${System.currentTimeMillis()}.json"

    fun saveLocalDataJsonBackupToUri(uri: Uri?) {
        if (uri == null) {
            _uiState.update { it.copy(status = "\u5df2\u53d6\u6d88\u4fdd\u5b58 JSON \u5907\u4efd") }
            return
        }
        viewModelScope.launch {
            runCatching {
                val json = withContext(Dispatchers.IO) {
                    container.localDataExporter.exportJson()
                }
                withContext(Dispatchers.IO) {
                    container.writeBytesToUri(uri, json.toByteArray(Charsets.UTF_8))
                }
                uri.toString()
            }.onSuccess { target ->
                _uiState.update {
                    it.copy(
                        memoryExportResult = target,
                        status = "\u5df2\u4fdd\u5b58 JSON \u5907\u4efd"
                    )
                }
            }.onFailure { error ->
                _uiState.update { it.copy(status = "\u4fdd\u5b58 JSON \u5907\u4efd\u5931\u8d25\uff1a${error.safeUiMessage()}") }
            }
        }
    }

    fun importLocalDataJsonBackupFromUri(uri: Uri?) {
        if (uri == null) {
            _uiState.update { it.copy(status = "已取消导入 JSON 备份") }
            return
        }
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val json = container.readTextFromUri(uri)
                    container.localDataImporter.importJson(json)
                }
            }.onSuccess { result ->
                recordBetaEvent("local_json_backup_imported", result.summaryText())
                _uiState.update {
                    it.copy(
                        localDataImportResult = result.summaryText(),
                        status = "已导入 JSON 备份：${result.total} 条记录"
                    )
                }
            }.onFailure { error ->
                recordBetaEvent("local_json_backup_import_failed", "error=${error.safeUiMessage().take(120)}")
                _uiState.update { it.copy(status = "导入 JSON 备份失败：${error.safeUiMessage()}") }
            }
        }
    }

    fun importMaterialDocumentsFromUris(uris: List<Uri>) {
        if (uris.isEmpty()) {
            _uiState.update { it.copy(status = "\u5df2\u53d6\u6d88\u5bfc\u5165\u8d44\u6599") }
            return
        }
        val selectedUris = uris
        val skippedByLimit = 0
        viewModelScope.launch {
            _uiState.update { it.copy(status = "\u6b63\u5728\u5bfc\u5165 ${selectedUris.size} \u4e2a\u8d44\u6599\u6587\u4ef6") }
            var imported = 0
            var skipped = skippedByLimit
            var failed = 0
            val failureSamples = mutableListOf<String>()
            selectedUris.forEach { uri ->
                val result = runCatching {
                    val document = withContext(Dispatchers.IO) {
                        container.readMaterialDocument(uri)
                    }
                    val draft = TextMaterialImporter.buildDraft(
                        displayName = document.displayName,
                        text = document.text,
                        sourceFormat = document.format,
                        truncated = document.truncated
                    ) ?: return@runCatching null
                    container.memoryRepository.createMemory(
                        title = draft.title,
                        content = draft.content,
                        type = "source",
                        summary = draft.summary,
                        keywords = draft.keywords,
                        topics = draft.topics,
                        domainId = _uiState.value.activeDomainId,
                        projectTag = "import",
                        sourceSessionId = _uiState.value.sessionId,
                        confidence = 0.95f
                    )
                }
                result.fold(
                    onSuccess = { memory ->
                        if (memory == null) {
                            skipped += 1
                        } else {
                            imported += 1
                        }
                    },
                    onFailure = { throwable ->
                        failed += 1
                        if (failureSamples.size < 3) {
                            failureSamples += throwable.message?.take(120) ?: throwable::class.java.simpleName
                        }
                    }
                )
            }
            val failureNote = failureSamples.joinToString(separator = " | ")
            recordBetaEvent(
                MATERIAL_TEXT_IMPORTED_EVENT,
                "imported=$imported skipped=$skipped failed=$failed domain_id=${_uiState.value.activeDomainId}" +
                    if (failureNote.isNotBlank()) " errors=$failureNote" else ""
            )
            val importResultText = "imported=$imported skipped=$skipped failed=$failed" +
                if (failureNote.isNotBlank()) " errors=$failureNote" else ""
            val importStatusText = buildString {
                append("\u5df2\u5bfc\u5165 $imported \u4e2a\u8d44\u6599\u6587\u4ef6")
                if (skipped > 0 || failed > 0) {
                    append("\uff0c\u8df3\u8fc7 $skipped\uff0c\u5931\u8d25 $failed")
                }
                if (failureNote.isNotBlank()) {
                    append("\uff1a")
                    append(failureNote)
                }
            }
            _uiState.update {
                it.copy(
                    selectedTab = AppTab.Library,
                    selectedLibraryTab = LibraryTab.Memories,
                    materialImportResult = importResultText,
                    status = importStatusText
                )
            }
            val appliedQuery = _uiState.value.memorySearchAppliedQuery
            refreshMemorySearch(appliedQuery, updateStatus = false)
        }
    }

    fun exportActiveDomainMarkdownBundle() {
        viewModelScope.launch {
            val payload = _uiState.value.toDomainMarkdownBundle()
            runCatching {
                val file = withContext(Dispatchers.IO) {
                    container.writeExportFile(payload.fileName, payload.content)
                }
                file.absolutePath
            }.onSuccess { path ->
                recordBetaEvent(
                    DOMAIN_BUNDLE_EXPORTED_EVENT,
                    "domain_id=${payload.domainId} memories=${payload.memoryCount} summaries=${payload.summaryCount} questions=${payload.questionCount} artifacts=${payload.artifactCount}"
                )
                _uiState.update {
                    it.copy(
                        domainBundleExportResult = path,
                        status = "已导出领域资产包：$path"
                    )
                }
            }.onFailure { error ->
                recordBetaEvent(
                    "domain_bundle_export_failed",
                    "domain_id=${payload.domainId} error=${error.safeUiMessage().take(120)}"
                )
                _uiState.update { it.copy(status = "导出领域资产包失败：${error.safeUiMessage()}") }
            }
        }
    }

    fun exportActiveDomainObsidianFolder() {
        viewModelScope.launch {
            val payload = _uiState.value.toObsidianMarkdownFolder()
            runCatching {
                val dir = withContext(Dispatchers.IO) {
                    container.writeExportDirectory(
                        directoryName = payload.directoryName,
                        files = payload.files.associate { it.relativePath to it.content }
                    )
                }
                dir.absolutePath
            }.onSuccess { path ->
                recordBetaEvent(
                    DOMAIN_MARKDOWN_FOLDER_EXPORTED_EVENT,
                    "domain_id=${payload.domainId} files=${payload.files.size} memories=${payload.memoryCount} summaries=${payload.summaryCount} questions=${payload.questionCount} artifacts=${payload.artifactCount}"
                )
                _uiState.update {
                    it.copy(
                        obsidianFolderExportResult = path,
                        status = "已导出 Obsidian Markdown 文件夹：$path"
                    )
                }
            }.onFailure { error ->
                recordBetaEvent(
                    "domain_markdown_folder_export_failed",
                    "domain_id=${payload.domainId} error=${error.safeUiMessage().take(120)}"
                )
                _uiState.update { it.copy(status = "导出 Obsidian 文件夹失败：${error.safeUiMessage()}") }
            }
        }
    }

    fun shareActiveDomainObsidianZip() {
        viewModelScope.launch {
            val payload = _uiState.value.toObsidianMarkdownFolder()
            runCatching {
                val file = withContext(Dispatchers.IO) {
                    container.writeExportZip(
                        fileName = "${payload.directoryName}.zip",
                        files = payload.files.associate { it.relativePath to it.content }
                    )
                }
                container.shareExportFile(
                    file = file,
                    title = "分享 AiEarbudMemory Obsidian 包"
                )
                file.absolutePath
            }.onSuccess { path ->
                recordBetaEvent(
                    DOMAIN_MARKDOWN_ZIP_SHARED_EVENT,
                    "domain_id=${payload.domainId} files=${payload.files.size} memories=${payload.memoryCount} summaries=${payload.summaryCount} questions=${payload.questionCount} artifacts=${payload.artifactCount}"
                )
                _uiState.update {
                    it.copy(
                        obsidianZipShareResult = path,
                        status = "已生成并打开分享：$path"
                    )
                }
            }.onFailure { error ->
                recordBetaEvent(
                    "domain_markdown_zip_share_failed",
                    "domain_id=${payload.domainId} error=${error.safeUiMessage().take(120)}"
                )
                _uiState.update { it.copy(status = "分享 Obsidian ZIP 失败：${error.safeUiMessage()}") }
            }
        }
    }

    fun saveActiveDomainObsidianFolderToTree(uri: Uri?) {
        if (uri == null) {
            _uiState.update { it.copy(status = "已取消保存 Obsidian 文件夹") }
            return
        }
        viewModelScope.launch {
            val payload = _uiState.value.toObsidianMarkdownFolder()
            runCatching {
                withContext(Dispatchers.IO) {
                    container.writeTextFilesToDocumentTree(
                        treeUri = uri,
                        directoryName = payload.directoryName,
                        files = payload.files.associate { it.relativePath to it.content }
                    )
                }.toString()
            }.onSuccess { target ->
                recordBetaEvent(
                    DOMAIN_MARKDOWN_TREE_EXPORTED_EVENT,
                    "domain_id=${payload.domainId} files=${payload.files.size} memories=${payload.memoryCount} summaries=${payload.summaryCount} questions=${payload.questionCount} artifacts=${payload.artifactCount}"
                )
                _uiState.update {
                    it.copy(
                        obsidianTreeExportResult = target,
                        status = "已保存 Obsidian 文件夹到所选目录"
                    )
                }
            }.onFailure { error ->
                recordBetaEvent(
                    "domain_markdown_tree_export_failed",
                    "domain_id=${payload.domainId} error=${error.safeUiMessage().take(120)}"
                )
                _uiState.update { it.copy(status = "保存 Obsidian 文件夹失败：${error.safeUiMessage()}") }
            }
        }
    }

    fun activeDomainObsidianZipFileName(): String {
        val payload = _uiState.value.toObsidianMarkdownFolder()
        return MarkdownZipExporter.safeZipFileName("${payload.directoryName}.zip")
    }

    fun saveActiveDomainObsidianZipToUri(uri: Uri?) {
        if (uri == null) {
            _uiState.update { it.copy(status = "\u5df2\u53d6\u6d88\u4fdd\u5b58 ZIP") }
            return
        }
        viewModelScope.launch {
            val payload = _uiState.value.toObsidianMarkdownFolder()
            runCatching {
                val bytes = withContext(Dispatchers.IO) {
                    MarkdownZipExporter.buildZip(payload.files.associate { it.relativePath to it.content })
                }
                withContext(Dispatchers.IO) {
                    container.writeBytesToUri(uri, bytes)
                }
                uri.toString()
            }.onSuccess { target ->
                recordBetaEvent(
                    DOMAIN_MARKDOWN_ZIP_DOCUMENT_SAVED_EVENT,
                    "domain_id=${payload.domainId} files=${payload.files.size} memories=${payload.memoryCount} summaries=${payload.summaryCount} questions=${payload.questionCount} artifacts=${payload.artifactCount}"
                )
                _uiState.update {
                    it.copy(
                        obsidianZipDocumentSaveResult = target,
                        status = "\u5df2\u4fdd\u5b58 Obsidian ZIP"
                    )
                }
            }.onFailure { error ->
                recordBetaEvent(
                    "domain_markdown_zip_document_save_failed",
                    "domain_id=${payload.domainId} error=${error.safeUiMessage().take(120)}"
                )
                _uiState.update { it.copy(status = "\u4fdd\u5b58 Obsidian ZIP \u5931\u8d25\uff1a${error.safeUiMessage()}") }
            }
        }
    }

    fun deleteAllLocalData() {
        if (!_uiState.value.clearLocalDataArmed) {
            _uiState.update {
                it.copy(
                    clearLocalDataArmed = true,
                    status = "再次点击确认清空本地数据"
                )
            }
            return
        }
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    container.database.clearAllTables()
                }
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        memoryTitle = "",
                        memoryContent = "",
                        memoryProjectTag = "",
                        editingMemoryId = null,
                        selectedMemoryId = null,
                        pendingDeleteMemoryId = null,
                        memorySearch = "",
                        memorySearchAppliedQuery = "",
                        visibleMemories = emptyList(),
                        allMemories = emptyList(),
                        activeMemoryId = null,
                        selectedContextMemoryIds = emptyList(),
                        pendingMemoryRecallCandidates = emptyList(),
                        pendingMemorySaveTargetCandidates = emptyList(),
                        selectedExportMemoryIds = emptyList(),
                        selectedMemorySourceTurns = emptyList(),
                        turns = emptyList(),
                        lastInjectedMemorySnippets = emptyList(),
                        lastContextExplanations = emptyList(),
                        lastWebSearchSnippets = emptyList(),
                        pendingMemorySave = null,
                        selectedArtifactId = null,
                        artifactEditContent = "",
                        pendingDeleteArtifactId = null,
                        betaEvents = emptyList(),
                        memoryExportResult = null,
                        diagnosticsExportResult = null,
                        problemReportExportResult = null,
                        clearLocalDataArmed = false,
                        status = "已清空本地数据"
                    )
                }
                startDebugSession()
            }.onFailure { error ->
                _uiState.update { it.copy(status = "清空失败：${error.safeUiMessage()}") }
            }
        }
    }

    fun setMockMode(enabled: Boolean) {
        updateProviderSettings { it.copy(mockMode = enabled) }
        _uiState.update {
            it.copy(
                status = if (enabled) {
                    "试用模式已开启"
                } else {
                    "真实提供方模式已开启，请检查 API 设置"
                }
            )
        }
    }

    fun saveProviderSettings(settings: ProviderSettings) {
        container.voiceSessionController.updateTtsRouteDiagnostics(
            label = settings.ttsProviderLabel(),
            warning = settings.ttsReleaseWarning()
        )
        _uiState.update {
            it.copy(
                mockMode = settings.mockMode,
                providerSettings = settings,
                providerConfigErrors = settings.validationErrors(),
                status = "正在保存 API 设置"
            )
        }
        viewModelScope.launch {
            runCatching {
                container.settingsRepository.saveProviderSettings(settings)
            }.onSuccess {
                providerSettingsDirty = false
                _uiState.update {
                    it.copy(
                        status = if (settings.mockMode) {
                            "API 设置已保存，试用模式开启"
                        } else {
                            "API 设置已保存，真实提供方模式开启"
                        }
                    )
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(status = "保存设置失败：${error.safeUiMessage()}")
                }
            }
        }
    }

    fun updateSttBaseUrl(value: String) =
        updateProviderSettings { it.copy(sttBaseUrl = value) }

    fun updateSttApiKey(value: String) =
        updateProviderSettings { it.copy(sttApiKey = value) }

    fun updateSttModel(value: String) =
        updateProviderSettings { it.copy(sttModel = value) }

    fun updateLlmBaseUrl(value: String) =
        updateProviderSettings { it.copy(llmBaseUrl = value) }

    fun updateLlmApiKey(value: String) =
        updateProviderSettings { it.copy(llmApiKey = value) }

    fun updateLlmModel(value: String) =
        updateProviderSettings { it.copy(llmModel = value) }

    fun updateEmbeddingBaseUrl(value: String) =
        updateProviderSettings { it.copy(embeddingBaseUrl = value) }

    fun updateEmbeddingApiKey(value: String) =
        updateProviderSettings { it.copy(embeddingApiKey = value) }

    fun updateEmbeddingModel(value: String) =
        updateProviderSettings { it.copy(embeddingModel = value) }

    fun updateEmbeddingDim(value: String) {
        val dimension = value.trim().toIntOrNull() ?: 0
        updateProviderSettings { it.copy(embeddingDim = dimension) }
    }

    fun updateWebSearchEnabled(enabled: Boolean) =
        updateProviderSettings { it.copy(webSearchEnabled = enabled) }

    fun updateWebSearchBaseUrl(value: String) =
        updateProviderSettings { it.copy(webSearchBaseUrl = value) }

    fun updateWebSearchApiKey(value: String) =
        updateProviderSettings { it.copy(webSearchApiKey = value) }

    fun updateWebSearchMaxResults(value: String) {
        val maxResults = value.trim().toIntOrNull() ?: 0
        updateProviderSettings { it.copy(webSearchMaxResults = maxResults) }
    }

    fun refreshAudioDiagnostics() {
        container.audioDiagnosticsRepository.refresh()
        _uiState.update {
            it.copy(audioDiagnostics = container.audioDiagnosticsRepository.snapshot())
        }
    }

    /** Toggle voice session on/off — called by headset button controller. */
    fun toggleVoiceSession() {
        if (_uiState.value.continuousVoiceActive) {
            stopVoiceSession()
        } else {
            startVoiceSession()
        }
    }

    fun startVoiceSession() {
        continuousVoiceRequested = true
        turnAssembler.reset()
        recordBetaEvent("voice_session_start_requested")
        container.voiceSessionController.requestStartVoiceSession()
        viewModelScope.launch { VoiceSoundFeedback.playStartTone() }
        _uiState.update {
            it.copy(
                continuousVoiceActive = true,
                voiceListeningPaused = false,
                status = "正在启动语音会话"
            )
        }
        if (_uiState.value.audioDiagnostics.voiceSessionActive) {
            startAutoVoiceLoop()
        }
    }

    fun exportDiagnostics() {
        viewModelScope.launch {
            runCatching {
                val snapshot = _uiState.value
                val content = snapshot.toDiagnosticsExport()
                val file = withContext(Dispatchers.IO) {
                    container.writeExportFile("aiearbudmemory-diagnostics-${System.currentTimeMillis()}.txt", content)
                }
                file.absolutePath
            }.onSuccess { path ->
                _uiState.update {
                    it.copy(
                        diagnosticsExportResult = path,
                        status = "已导出诊断信息：$path"
                    )
                }
            }.onFailure { error ->
                _uiState.update { it.copy(status = "导出诊断失败：${error.safeUiMessage()}") }
            }
        }
    }

    fun exportProblemReport() {
        viewModelScope.launch {
            runCatching {
                val snapshot = _uiState.value
                val content = snapshot.toProblemReportExport()
                val file = withContext(Dispatchers.IO) {
                    container.writeExportFile("aiearbudmemory-problem-report-${System.currentTimeMillis()}.txt", content)
                }
                file.absolutePath
            }.onSuccess { path ->
                _uiState.update {
                    it.copy(
                        problemReportExportResult = path,
                        status = "已导出问题报告：$path"
                    )
                }
            }.onFailure { error ->
                _uiState.update { it.copy(status = "导出问题报告失败：${error.safeUiMessage()}") }
            }
        }
    }

    fun exportCrashReports() {
        viewModelScope.launch {
            runCatching {
                val content = withContext(Dispatchers.IO) {
                    container.crashReporter.exportText()
                }
                val file = withContext(Dispatchers.IO) {
                    container.writeExportFile("aiearbudmemory-crash-reports-${System.currentTimeMillis()}.txt", content)
                }
                file.absolutePath
            }.onSuccess { path ->
                refreshCrashReportSummary()
                _uiState.update {
                    it.copy(
                        crashReportExportResult = path,
                        status = "已导出本地崩溃日志：$path"
                    )
                }
            }.onFailure { error ->
                _uiState.update { it.copy(status = "导出崩溃日志失败：${error.safeUiMessage()}") }
            }
        }
    }

    fun clearCrashReports() {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { container.crashReporter.clearReports() }
            }.onSuccess {
                refreshCrashReportSummary()
                _uiState.update {
                    it.copy(
                        crashReportExportResult = null,
                        status = "已清空本地崩溃日志"
                    )
                }
            }.onFailure { error ->
                _uiState.update { it.copy(status = "清空崩溃日志失败：${error.safeUiMessage()}") }
            }
        }
    }

    fun refreshCrashReportSummary() {
        viewModelScope.launch {
            val summary = withContext(Dispatchers.IO) {
                container.crashReporter.latestSummary()
            }
            _uiState.update { it.copy(crashReportSummary = summary) }
        }
    }

    fun recordCommercialSignal(eventName: String) {
        recordBetaEvent(name = eventName, metadata = "active_domain=${_uiState.value.activeDomainId}")
        _uiState.update { it.copy(status = "已记录") }
    }

    fun markBetaScriptStep(stepId: String, passed: Boolean) {
        val step = _uiState.value.betaTestScriptReport().steps.firstOrNull { it.id == stepId }
        val eventName = if (passed) BETA_SCRIPT_STEP_PASSED else BETA_SCRIPT_STEP_FAILED
        recordBetaEvent(
            name = eventName,
            metadata = "step=$stepId title=${step?.title.orEmpty().take(80)} evidence=${step?.evidence.orEmpty().take(180)}"
        )
        _uiState.update {
            it.copy(
                status = if (passed) {
                    "已标记 Beta 步骤通过：${step?.title ?: stepId}"
                } else {
                    "已标记 Beta 步骤失败：${step?.title ?: stepId}。建议导出问题报告。"
                }
            )
        }
    }

    fun runBetaScriptStep(stepId: String) {
        val step = _uiState.value.betaTestScriptReport().steps.firstOrNull { it.id == stepId }
        recordBetaEvent(
            name = BETA_SCRIPT_STEP_STARTED,
            metadata = "step=$stepId title=${step?.title.orEmpty().take(80)}"
        )
        when (stepId) {
            "provider" -> {
                _uiState.update {
                    it.copy(
                        selectedTab = AppTab.Settings,
                        status = "已打开设置。请使用推荐路线或保存并测试真实 LLM。"
                    )
                }
            }
            "domain" -> prepareFirstDomainSetup()
            "goal" -> {
                _uiState.update {
                    it.copy(
                        selectedTab = AppTab.Home,
                        status = "请在首页选择一个目标入口：学习领域、记录讨论或整理想法。"
                    )
                }
            }
            "voice" -> {
                _uiState.update { it.copy(selectedTab = AppTab.Home) }
                startVoiceSession()
            }
            "voice_interrupt" -> {
                _uiState.update {
                    it.copy(
                        selectedTab = AppTab.Home,
                        status = "请让 AI 做一次较长回复，朗读中点击“打断回复”，确认声音立即停止后标记通过。"
                    )
                }
                if (!_uiState.value.audioDiagnostics.voiceSessionActive) {
                    startVoiceSession()
                }
            }
            "migration_restore" -> {
                _uiState.update {
                    it.copy(
                        selectedTab = AppTab.Library,
                        selectedLibraryTab = LibraryTab.Memories,
                        status = "请确认旧会话/记忆仍在；若缺失，点击资料库里的“导入 JSON”恢复备份。"
                    )
                }
            }
            "conversation" -> startGuidedTextLearning()
            "summary" -> summarizeCurrentSession()
            "memory" -> {
                _uiState.update { it.copy(selectedTab = AppTab.Conversation) }
                requestMemorySaveFromConversation()
            }
            "artifact" -> generateStudyNote()
            "export" -> exportLatestArtifactForActiveDomain()
            "continue_last" -> continueLastSession()
            else -> _uiState.update {
                it.copy(status = "未知 Beta 脚本步骤：$stepId")
            }
        }
    }

    fun cancelDeleteAllLocalData() {
        _uiState.update {
            it.copy(
                clearLocalDataArmed = false,
                status = "已取消清空本地数据"
            )
        }
    }

    fun updateLicenseActivationInput(value: String) {
        _uiState.update { it.copy(licenseActivationInput = value) }
    }

    fun dismissLicenseLimitNotice() {
        _uiState.update { it.copy(licenseLimitNotice = null) }
    }

    fun resetLicenseToFree() {
        _uiState.update { it.copy(status = "开源版，无使用限制") }
    }

    fun activateProLicense() {
        _uiState.update { it.copy(status = "开源版，无需激活") }
    }

    fun openLicenseSettings() {
        _uiState.update {
            it.copy(
                selectedTab = AppTab.Settings,
                status = "开源版，无使用限制"
            )
        }
    }

    fun manageLimitedLocalData() {
        val notice = _uiState.value.licenseLimitNotice
        _uiState.update {
            when (notice?.kind) {
                LicenseLimitKind.Memory -> it.copy(
                    selectedTab = AppTab.Library,
                    selectedLibraryTab = LibraryTab.Memories,
                    licenseLimitNotice = null,
                    status = "可删除或编辑旧记忆后继续使用 Free"
                )

                LicenseLimitKind.Artifact -> it.copy(
                    selectedTab = AppTab.Library,
                    selectedLibraryTab = LibraryTab.Artifacts,
                    licenseLimitNotice = null,
                    status = "可删除旧成果后继续使用 Free"
                )

                LicenseLimitKind.Domain -> it.copy(
                    selectedTab = AppTab.Domain,
                    licenseLimitNotice = null,
                    status = "Free 版可继续编辑当前领域；新增更多领域需要 Pro"
                )

                null -> it
            }
        }
    }

    fun stopVoiceSession() {
        continuousVoiceRequested = false
        turnAssembler.reset()
        container.ttsProvider.stopSpeaking()
        manualVoiceRoundJob?.cancel()
        manualVoiceRoundJob = null
        stopAutoVoiceLoop(stopRecorder = true)
        container.voiceSessionController.requestStopVoiceSession()
        viewModelScope.launch { VoiceSoundFeedback.playStopTone() }
        _uiState.update {
            it.copy(
                continuousVoiceActive = false,
                voiceListeningPaused = false,
                voiceProcessing = false,
                status = "正在停止语音会话"
            )
        }
    }

    fun pauseVoiceListening() {
        continuousVoiceRequested = false
        turnAssembler.reset()
        stopAutoVoiceLoop(stopRecorder = true)
        _uiState.update {
            it.copy(
                continuousVoiceActive = it.audioDiagnostics.voiceSessionActive,
                voiceListeningPaused = it.audioDiagnostics.voiceSessionActive,
                voiceProcessing = false,
                status = "已暂停监听，蓝牙语音会话仍保持连接"
            )
        }
    }

    fun resumeVoiceListening() {
        if (!_uiState.value.audioDiagnostics.voiceSessionActive) {
            startVoiceSession()
            return
        }
        continuousVoiceRequested = true
        _uiState.update {
            it.copy(
                continuousVoiceActive = true,
                voiceListeningPaused = false,
                status = "正在听，你说完后会自动发送"
            )
        }
        startAutoVoiceLoop()
    }

    fun interruptVoiceReply() {
        val shouldResumeListening =
            _uiState.value.audioDiagnostics.voiceSessionActive &&
                continuousVoiceRequested &&
                !_uiState.value.voiceListeningPaused
        container.ttsProvider.stopSpeaking()
        manualVoiceRoundJob?.cancel()
        manualVoiceRoundJob = null
        stopAutoVoiceLoop(stopRecorder = true)
        holdToTalkActive = false
        recordBetaEvent(
            "voice_reply_interrupted",
            "resume=$shouldResumeListening route=${_uiState.value.audioDiagnostics.activeRoute.take(80)}"
        )
        _uiState.update {
            it.copy(
                voiceProcessing = false,
                continuousVoiceActive = shouldResumeListening,
                status = if (shouldResumeListening) {
                    "已打断回复，继续听"
                } else {
                    "已打断回复"
                }
            )
        }
        if (shouldResumeListening) {
            startAutoVoiceLoop()
        }
    }

    fun selectAudioDevice(deviceId: Int?) {
        container.voiceSessionController.selectDevice(deviceId)
        _uiState.update {
            val label = it.audioDiagnostics.availableDevices.firstOrNull { device -> device.id == deviceId }?.displayLabel
                ?: "系统默认设备"
            val status = if (it.audioDiagnostics.voiceSessionActive) {
                "已切换音频路由：$label"
            } else {
                "已预选音频设备：$label，启动语音会话后生效"
            }
            it.copy(status = status)
        }
    }

    fun selectBluetoothAudioDevice() {
        val ok = container.voiceSessionController.selectBluetoothDevice()
        _uiState.update {
            val label = it.audioDiagnostics.availableDevices.firstOrNull { device -> device.isBluetoothCommunication }?.displayLabel
                ?: "蓝牙耳机"
            val status = if (ok) {
                if (it.audioDiagnostics.voiceSessionActive) {
                    "已切换到蓝牙耳机：$label"
                } else {
                    "已预选蓝牙耳机：$label，启动语音会话后生效"
                }
            } else {
                "未发现蓝牙通信设备，请确认耳机已连接通话音频"
            }
            it.copy(status = status)
        }
    }

    fun selectPhoneAudioDevice() {
        val ok = container.voiceSessionController.selectPhoneDevice()
        _uiState.update {
            val status = if (ok) {
                if (it.audioDiagnostics.voiceSessionActive) {
                    "已切换到手机通话音频"
                } else {
                    "已预选手机通话音频，启动语音会话后生效"
                }
            } else {
                "未发现可用的手机通话音频设备"
            }
            it.copy(status = status)
        }
    }

    fun runLocalEmbeddingSelfTest() {
        if (_uiState.value.localEmbeddingTesting) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(localEmbeddingTesting = true, localEmbeddingTestResult = "正在加载本地 embedding 模型")
            }
            runCatching {
                val result = container.localEmbeddingProvider.embed(
                    EmbeddingRequest(
                        model = ProviderSettings.LOCAL_EMBEDDING_MODEL,
                        input = listOf(
                            "query: 蓝牙耳机 AI 助手 语音 对话 记忆",
                            "passage: 我们做一个蓝牙耳机 AI 助手，可以保存对话记忆。",
                            "passage: 今天午饭吃番茄鸡蛋面。"
                        )
                    )
                )
                val relevant = cosine(result.vectors[0], result.vectors[1])
                val unrelated = cosine(result.vectors[0], result.vectors[2])
                val pass = relevant > unrelated
                "本地 embedding ${if (pass) "通过" else "异常"}：dim=${result.dimensions}，相关=${"%.4f".format(Locale.US, relevant)}，无关=${"%.4f".format(Locale.US, unrelated)}"
            }.onSuccess { message ->
                _uiState.update {
                    it.copy(
                        localEmbeddingTesting = false,
                        localEmbeddingTestResult = message,
                        status = message
                    )
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        localEmbeddingTesting = false,
                        localEmbeddingTestResult = "本地 embedding 失败：${error.safeUiMessage()}",
                        status = "本地 embedding 失败：${error.safeUiMessage()}"
                    )
                }
            }
        }
    }

    fun runLocalSttSelfTest() {
        if (_uiState.value.localSpeechTesting) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(localSpeechTesting = true, localSpeechTestResult = "正在加载本地 SenseVoice STT")
            }
            runCatching {
                val wavBytes = withContext(Dispatchers.IO) {
                    container.openAsset("test_audio/sensevoice_zh.wav").use { it.readBytes() }
                }
                val result = container.localSttProvider.transcribe(
                    SttRequest(
                        audio = AudioSource(bytes = wavBytes, mimeType = "audio/wav"),
                        sessionId = _uiState.value.sessionId ?: "diagnostics"
                    )
                )
                val pass = result.text.contains("开放时间") || result.text.isNotBlank()
                "本地 STT ${if (pass) "通过" else "异常"}：${result.text}"
            }.onSuccess { message ->
                _uiState.update {
                    it.copy(
                        localSpeechTesting = false,
                        localSpeechTestResult = message,
                        status = message
                    )
                }
            }.onFailure { error ->
                val message = "本地 STT 失败：${error.safeUiMessage()}"
                _uiState.update {
                    it.copy(
                        localSpeechTesting = false,
                        localSpeechTestResult = message,
                        status = message
                    )
                }
            }
        }
    }

    fun runLocalTtsSelfTest() {
        if (_uiState.value.localSpeechTesting) return
        viewModelScope.launch {
            val routeLabel = _uiState.value.providerSettings.ttsProviderLabel()
            _uiState.update {
                it.copy(localSpeechTesting = true, localSpeechTestResult = "正在测试$routeLabel")
            }
            runCatching {
                val result = container.ttsProvider.synthesize(
                    TtsRequest(text = "朗读测试成功")
                )
                val duration = result.durationMs?.let { "${it}ms" } ?: "unknown duration"
                "$routeLabel 测试通过：已播放 $duration"
            }.onSuccess { message ->
                _uiState.update {
                    it.copy(
                        localSpeechTesting = false,
                        localSpeechTestResult = message,
                        status = message
                    )
                }
            }.onFailure { error ->
                val message = "$routeLabel 测试失败：${error.safeUiMessage()}"
                _uiState.update {
                    it.copy(
                        localSpeechTesting = false,
                        localSpeechTestResult = message,
                        status = message
                    )
                }
            }
        }
    }

    fun saveAndRunLlmSelfTest(settings: ProviderSettings) {
        if (_uiState.value.llmTesting) return
        providerSettingsSaveJob?.cancel()
        container.voiceSessionController.updateTtsRouteDiagnostics(
            label = settings.ttsProviderLabel(),
            warning = settings.ttsReleaseWarning()
        )
        _uiState.update {
            it.copy(
                mockMode = settings.mockMode,
                providerSettings = settings,
                providerConfigErrors = settings.validationErrors(),
                llmTesting = true,
                llmTestResult = if (settings.mockMode) "正在保存并测试试用回复" else "正在保存并测试真实 LLM API",
                status = "正在保存并测试 LLM"
            )
        }
        viewModelScope.launch {
            runCatching {
                container.settingsRepository.saveProviderSettings(settings)
                providerSettingsDirty = false
                val errors = settings.validationErrors().filter { it.field.startsWith("LLM") }
                if (!settings.mockMode && errors.isNotEmpty()) {
                    throw IllegalStateException("LLM 配置不完整：${errors.joinToString { "${it.field}: ${it.message}" }}")
                }
                val result = container.llmProvider.complete(
                    ChatRequest(
                        model = settings.effectiveLlmModel(),
                        messages = listOf(
                            ChatMessage(
                                role = "system",
                                content = "You are a concise connectivity checker for AiEarbudMemory. Reply in Chinese."
                            ),
                            ChatMessage(
                                role = "user",
                                content = "请只回复：LLM 测试通过。"
                            )
                        ),
                        temperature = 0.0,
                        maxTokens = 32
                    )
                )
                val text = result.text.take(80)
                if (settings.mockMode) {
                    "试用回复测试通过：$text。关闭试用模式后才能验证真实 API。"
                } else {
                    val usage = result.usage?.let { "，tokens=${it.totalTokens}" }.orEmpty()
                    "真实 LLM API 已生效：${settings.llmModel.ifBlank { "configured-llm" }}$usage。回复：$text"
                }
            }.onSuccess { message ->
                recordBetaEvent("llm_self_test_passed", "mock=${settings.mockMode} model=${settings.effectiveLlmModel().take(80)}")
                _uiState.update {
                    it.copy(
                        llmTesting = false,
                        llmTestResult = message,
                        status = message
                    )
                }
            }.onFailure { error ->
                val message = if (settings.mockMode) {
                    "试用回复测试失败：${error.safeUiMessage()}"
                } else {
                    "真实 LLM API 测试失败：${error.safeUiMessage()}"
                }
                recordBetaEvent("llm_self_test_failed", "mock=${settings.mockMode} error=${error.safeUiMessage().take(120)}")
                _uiState.update {
                    it.copy(
                        llmTesting = false,
                        llmTestResult = message,
                        status = message
                    )
                }
            }
        }
    }

    fun saveAndRunWebSearchSelfTest(settings: ProviderSettings) {
        if (_uiState.value.webSearchTesting) return
        providerSettingsSaveJob?.cancel()
        _uiState.update {
            it.copy(
                mockMode = settings.mockMode,
                providerSettings = settings,
                providerConfigErrors = settings.validationErrors(),
                webSearchTesting = true,
                webSearchTestResult = if (settings.mockMode) "正在保存并测试试用搜索" else "正在保存并测试 Web Search",
                status = "正在保存并测试联网搜索"
            )
        }
        viewModelScope.launch {
            val plan = WebSearchPlan(
                originalText = "查一下 AiEarbudMemory Android 蓝牙耳机 AI 助手",
                query = "AiEarbudMemory Android 蓝牙耳机 AI 助手",
                keywords = listOf("AiEarbudMemory", "Android", "蓝牙耳机", "AI 助手")
            )
            runCatching {
                container.settingsRepository.saveProviderSettings(settings)
                providerSettingsDirty = false
                val errors = settings.validationErrors().filter { it.field.startsWith("WEB_SEARCH") }
                if (settings.webSearchEnabled.not()) {
                    throw IllegalStateException("Web Search 未开启。请先打开联网搜索，或点“免费联网搜索”。")
                }
                if (!settings.mockMode && errors.isNotEmpty()) {
                    throw IllegalStateException("Web Search 配置不完整：${errors.joinToString { "${it.field}: ${it.message}" }}")
                }
                val result = container.webSearchProvider.search(
                    WebSearchRequest(
                        query = plan.query,
                        keywords = plan.keywords,
                        maxResults = settings.webSearchMaxResults
                    )
                )
                val context = WebSearchVerifier.verify(plan, result)
                if (settings.mockMode) {
                    "试用搜索测试通过：来源 ${context.hits.size} 条，${context.summary.statusText}。关闭试用模式后才能验证真实搜索。"
                } else {
                    "Web Search 已生效：${settings.webSearchProvider}，来源 ${context.hits.size} 条，${context.summary.statusText}。"
                }
            }.onSuccess { message ->
                recordBetaEvent(
                    "web_search_self_test_passed",
                    "mock=${settings.mockMode} provider=${settings.webSearchProvider.take(40)}"
                )
                _uiState.update {
                    it.copy(
                        webSearchTesting = false,
                        webSearchTestResult = message,
                        status = message
                    )
                }
            }.onFailure { error ->
                val message = if (settings.mockMode) {
                    "试用搜索测试失败：${error.safeUiMessage()}"
                } else {
                    "Web Search 测试失败：${error.safeUiMessage()}"
                }
                recordBetaEvent(
                    "web_search_self_test_failed",
                    "mock=${settings.mockMode} provider=${settings.webSearchProvider.take(40)} error=${error.safeUiMessage().take(120)}"
                )
                _uiState.update {
                    it.copy(
                        webSearchTesting = false,
                        webSearchTestResult = message,
                        status = message
                    )
                }
            }
        }
    }

    fun startHoldToTalk() {
        if (holdToTalkActive) return
        if (_uiState.value.voiceProcessing) {
            interruptVoiceReply()
            return
        }
        container.ttsProvider.stopSpeaking()
        holdToTalkActive = container.voiceSessionController.startPushToTalk()
        _uiState.update {
            it.copy(
                lastVoiceCaptureSummary = null,
                lastVoiceTtsError = null,
                status = if (holdToTalkActive) "正在录音，松开发送语音" else "录音未开始：${it.audioDiagnostics.lastAudioError ?: "请检查麦克风权限或音频路由"}"
            )
        }
    }

    fun stopHoldToTalk() {
        if (!holdToTalkActive || _uiState.value.voiceProcessing) return
        holdToTalkActive = false
        val sessionId = _uiState.value.sessionId ?: return
        manualVoiceRoundJob?.cancel()
        manualVoiceRoundJob = viewModelScope.launch {
            _uiState.update { it.copy(voiceProcessing = true, status = "正在处理语音") }
            runCatching {
                val audio = container.voiceSessionController.stopPushToTalk()
                if (audio == null) {
                    recordBetaEvent("voice_round_failed", "source=hold reason=no_audio")
                    _uiState.update { it.copy(voiceProcessing = false, status = "没有录到音频") }
                    return@launch
                }
                val captureSummary = describeAudioCapture(audio.bytes.size)
                if (audio.bytes.size < MIN_VOICE_CAPTURE_BYTES) {
                    recordBetaEvent("voice_round_short_capture", "source=hold bytes=${audio.bytes.size}")
                    Log.w(AiEarbudLog.RECORDER, "voice_round_aborted reason=short_capture bytes=${audio.bytes.size}")
                    _uiState.update {
                        it.copy(
                            voiceProcessing = false,
                            lastVoiceCaptureSummary = captureSummary,
                            status = "录音太短或没有收到麦克风数据：$captureSummary。请按住按钮后再开始说话。"
                        )
                    }
                    return@launch
                }
                _uiState.update {
                    it.copy(
                        lastVoiceCaptureSummary = captureSummary,
                        status = "已录到音频：$captureSummary，正在转写"
                    )
                }
                val stt = container.sttProvider.transcribe(
                    SttRequest(
                        audio = audio,
                        sessionId = sessionId
                    )
                )
                Log.i(AiEarbudLog.STT, "voice_round_stt_done transcriptChars=${stt.text.length} durationMs=${stt.durationMs ?: -1}")
                licenseBlockForConversationText(stt.text)?.let { message ->
                    showLicenseLimit(LicenseLimitKind.Artifact, message)
                    _uiState.update { it.copy(voiceProcessing = false, lastVoiceTranscript = stt.text, lastVoiceCaptureSummary = captureSummary) }
                    return@launch
                }
                _uiState.update { it.copy(lastVoiceTranscript = stt.text, status = "已转写：${stt.text}，正在生成回复") }
                val result = container.conversationRepository.sendText(sessionId, stt.text)
                val ttsFailure = try {
                    container.ttsProvider.synthesize(TtsRequest(result.assistantTurn.content))
                    null
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    error
                }
                if (ttsFailure != null) {
                    Log.w(AiEarbudLog.TTS, "voice_round_tts_failed error=${ttsFailure.safeUiMessage()}")
                } else {
                    Log.i(AiEarbudLog.TTS, "voice_round_tts_done replyChars=${result.assistantTurn.content.length}")
                }
                val ttsErrorMessage = ttsFailure?.safeUiMessage()
                recordBetaEvent(
                    name = "voice_round_completed",
                    metadata = "source=hold transcript_chars=${stt.text.length} tts_ok=${ttsFailure == null} artifact=${result.generatedArtifact?.type.orEmpty()}"
                )
                applyVoiceCommandSideEffects(result.commandIntent)
                _uiState.update {
                    val generatedArtifact = result.generatedArtifact
                    it.copy(
                        voiceProcessing = false,
                        lastVoiceTranscript = stt.text,
                        lastVoiceReply = result.assistantTurn.content,
                        lastVoiceTtsError = ttsErrorMessage,
                        lastVoiceCaptureSummary = captureSummary,
                        selectedTab = if (generatedArtifact != null) AppTab.Library else it.selectedTab,
                        selectedLibraryTab = if (generatedArtifact != null) LibraryTab.Artifacts else it.selectedLibraryTab,
                        selectedArtifactId = generatedArtifact?.id ?: it.selectedArtifactId,
                        artifactEditContent = generatedArtifact?.content ?: it.artifactEditContent,
                        lastInjectedMemorySnippets = result.injectedMemorySnippets,
                        lastContextExplanations = result.contextExplanations,
                        lastWebSearchSnippets = result.webSearchSnippets,
                        pendingMemorySave = result.pendingMemorySave,
                        pendingMemoryRecallQuery = result.pendingMemoryRecallQuery
                            ?: it.pendingMemoryRecallQuery.takeIf { result.pendingMemoryRecallCandidates.isEmpty() },
                        pendingMemoryRecallCandidates = result.pendingMemoryRecallCandidates
                            .ifEmpty { if (result.clearsPendingMemoryRecall()) emptyList() else it.pendingMemoryRecallCandidates },
                        pendingMemorySaveTargetCandidates = result.pendingMemorySaveTargetCandidates,
                        selectedContextMemoryIds = result.contextMemoryIds,
                        activeMemoryId = result.contextMemoryIds.toActiveMemoryId(it.activeMemoryId),
                        status = when {
                            generatedArtifact != null ->
                                "已生成产出：${generatedArtifact.title}"

                            result.commandIntent == VoiceCommandIntent.InterruptReply ->
                                "已停止朗读"

                            ttsFailure != null ->
                                "已听到并生成文字回复，但朗读失败：$ttsErrorMessage"

                            result.webSearchSummary != null ->
                                "语音回合完成：联网搜索 ${result.webSearchSummary.statusText}"

                            result.workflowIntent?.action == ConversationWorkflowAction.ExportLatestArtifact ->
                                "正在导出最近成果"

                            result.workflowIntent != null ->
                                "已执行：${result.workflowIntent.displayName}"

                            it.mockMode ->
                                "语音回合完成：试用转写不识别真实内容，回复已尝试朗读"

                            else ->
                                "语音回合完成：${stt.text}"
                        }
                    )
                }
                handleWorkflowSideEffects(result)
            }.onFailure { error ->
                if (error is CancellationException) {
                    _uiState.update { it.copy(voiceProcessing = false) }
                    return@launch
                }
                Log.w(AiEarbudLog.STT, "voice_round_failed error=${error.safeUiMessage()}")
                _uiState.update {
                    it.copy(
                        voiceProcessing = false,
                        status = "语音回合失败：${error.safeUiMessage()}"
                    )
                }
                if (holdToTalkActive) {
                    holdToTalkActive = false
                    viewModelScope.launch { container.voiceSessionController.stopPushToTalk() }
                }
            }
            if (manualVoiceRoundJob === this.coroutineContext[Job]) {
                manualVoiceRoundJob = null
            }
        }
    }

    private fun startAutoVoiceLoop() {
        if (autoVoiceLoopJob?.isActive == true) return
        autoVoiceLoopJob = viewModelScope.launch {
            try {
                while (continuousVoiceRequested) {
                    val state = _uiState.value
                    if (!state.audioDiagnostics.voiceSessionActive || state.voiceListeningPaused) {
                        delay(AUTO_LISTEN_RETRY_DELAY_MS)
                        continue
                    }
                    if (state.voiceProcessing || container.voiceSessionController.isRecording()) {
                        delay(AUTO_LISTEN_RETRY_DELAY_MS)
                        continue
                    }
                    val sessionId = state.sessionId
                    if (sessionId == null) {
                        delay(AUTO_LISTEN_RETRY_DELAY_MS)
                        continue
                    }
                    val started = container.voiceSessionController.startAutoListening()
                    if (!started) {
                        continuousVoiceRequested = false
                        _uiState.update {
                            it.copy(
                                continuousVoiceActive = false,
                                voiceListeningPaused = true,
                                status = "监听未开始：${it.audioDiagnostics.lastAudioError ?: "请检查麦克风权限或音频路由"}"
                            )
                        }
                        break
                    }
                    _uiState.update {
                        it.copy(
                            continuousVoiceActive = true,
                            voiceListeningPaused = false,
                            voiceProcessing = false,
                            lastVoiceCaptureSummary = null,
                            lastVoiceTtsError = null,
                            status = "正在听，你说完后会自动发送"
                        )
                    }
                    val audio = container.voiceSessionController.waitForAutoListeningResult()
                    if (!continuousVoiceRequested || _uiState.value.voiceListeningPaused) break
                    if (audio == null) {
                        delay(AUTO_LISTEN_RETRY_DELAY_MS)
                        continue
                    }
                    val captureSummary = describeAudioCapture(audio.bytes.size)
                    if (audio.bytes.size < MIN_VOICE_CAPTURE_BYTES) {
                        recordBetaEvent("voice_round_short_capture", "source=auto bytes=${audio.bytes.size}")
                        Log.w(AiEarbudLog.RECORDER, "auto_voice_round_aborted reason=short_capture bytes=${audio.bytes.size}")
                        _uiState.update {
                            it.copy(
                                lastVoiceCaptureSummary = captureSummary,
                                status = "没有听清，继续听"
                            )
                        }
                        delay(AUTO_LISTEN_RETRY_DELAY_MS)
                        continue
                    }
                    processCapturedVoiceAudio(
                        audio = audio,
                        sessionId = sessionId,
                        captureSummary = captureSummary,
                        autoContinue = true
                    )
                    delay(AUTO_LISTEN_RETRY_DELAY_MS)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } finally {
                if (autoVoiceLoopJob === this.coroutineContext[Job]) {
                    autoVoiceLoopJob = null
                }
            }
        }
    }

    private fun stopAutoVoiceLoop(stopRecorder: Boolean) {
        autoVoiceLoopJob?.cancel()
        autoVoiceLoopJob = null
        if (stopRecorder && container.voiceSessionController.isRecording()) {
            viewModelScope.launch { container.voiceSessionController.stopPushToTalk() }
        }
    }

    private suspend fun processCapturedVoiceAudio(
        audio: AudioSource,
        sessionId: String,
        captureSummary: String,
        autoContinue: Boolean
    ) {
        _uiState.update {
            it.copy(
                voiceProcessing = true,
                lastVoiceCaptureSummary = captureSummary,
                status = "已录到音频：$captureSummary，正在转写"
            )
        }
        runCatching {
            val stt = container.sttProvider.transcribe(
                SttRequest(
                    audio = audio,
                    sessionId = sessionId
                )
            )
            Log.i(AiEarbudLog.STT, "voice_round_stt_done transcriptChars=${stt.text.length} durationMs=${stt.durationMs ?: -1}")
            val transcript = stt.text.trim()
            val turnDecision = turnAssembler.submit(
                TurnAssemblyInput(
                    transcript = transcript,
                    confidence = stt.confidence,
                    durationMs = stt.durationMs,
                    audioBytes = audio.bytes.size
                )
            )
            Log.i(
                AiEarbudLog.STT,
                "turn_assembly decision=${turnDecision.logLabel()} transcriptChars=${transcript.length}"
            )
            when (turnDecision) {
                is TurnAssemblyDecision.Ignore -> {
                    recordBetaEvent(
                        name = "voice_turn_ignored",
                        metadata = "source=${if (autoContinue) "auto" else "voice"} reason=${turnDecision.reason.take(80)}"
                    )
                    _uiState.update {
                        it.copy(
                            voiceProcessing = false,
                            lastVoiceTranscript = turnDecision.pendingText ?: stt.text,
                            status = if (autoContinue && continuousVoiceRequested) "没有听清，继续听" else "没有听清"
                        )
                    }
                    return
                }

                is TurnAssemblyDecision.Hold -> {
                    recordBetaEvent(
                        name = "voice_turn_held",
                        metadata = "source=${if (autoContinue) "auto" else "voice"} chars=${turnDecision.pendingText.length}"
                    )
                    _uiState.update {
                        it.copy(
                            voiceProcessing = false,
                            lastVoiceTranscript = turnDecision.pendingText,
                            status = if (autoContinue && continuousVoiceRequested) {
                                "听到片段，继续说"
                            } else {
                                "听到片段，请继续说"
                            }
                        )
                    }
                    return
                }

                is TurnAssemblyDecision.Send -> Unit
            }
            val combinedTranscript = turnDecision.text
            licenseBlockForConversationText(combinedTranscript)?.let { message ->
                showLicenseLimit(LicenseLimitKind.Artifact, message)
                _uiState.update { it.copy(voiceProcessing = false, lastVoiceTranscript = combinedTranscript, lastVoiceCaptureSummary = captureSummary) }
                return
            }
            _uiState.update { it.copy(lastVoiceTranscript = combinedTranscript, status = "已转写：$combinedTranscript，正在生成回复") }
            val result = container.conversationRepository.sendText(sessionId, combinedTranscript)
            _uiState.update { it.copy(status = "正在朗读回复") }
            val ttsFailure = try {
                container.ttsProvider.synthesize(TtsRequest(result.assistantTurn.content))
                null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                error
            }
            if (ttsFailure != null) {
                Log.w(AiEarbudLog.TTS, "voice_round_tts_failed error=${ttsFailure.safeUiMessage()}")
            } else {
                Log.i(AiEarbudLog.TTS, "voice_round_tts_done replyChars=${result.assistantTurn.content.length}")
            }
            val ttsErrorMessage = ttsFailure?.safeUiMessage()
            if (ttsFailure != null && autoContinue) {
                continuousVoiceRequested = false
            }
            recordBetaEvent(
                name = "voice_round_completed",
                metadata = "source=${if (autoContinue) "auto" else "voice"} transcript_chars=${combinedTranscript.length} tts_ok=${ttsFailure == null} artifact=${result.generatedArtifact?.type.orEmpty()}"
            )
            applyVoiceCommandSideEffects(result.commandIntent)
            _uiState.update {
                val shouldContinue = autoContinue &&
                    continuousVoiceRequested &&
                    !it.voiceListeningPaused &&
                    it.audioDiagnostics.voiceSessionActive
                val generatedArtifact = result.generatedArtifact
                it.copy(
                    voiceProcessing = false,
                    lastVoiceTranscript = combinedTranscript,
                    lastVoiceReply = result.assistantTurn.content,
                    lastVoiceTtsError = ttsErrorMessage,
                    lastVoiceCaptureSummary = captureSummary,
                    continuousVoiceActive = if (ttsFailure != null && autoContinue) false else it.continuousVoiceActive,
                    voiceListeningPaused = if (ttsFailure != null && autoContinue) true else it.voiceListeningPaused,
                    selectedTab = if (generatedArtifact != null) AppTab.Library else it.selectedTab,
                    selectedLibraryTab = if (generatedArtifact != null) LibraryTab.Artifacts else it.selectedLibraryTab,
                    selectedArtifactId = generatedArtifact?.id ?: it.selectedArtifactId,
                    artifactEditContent = generatedArtifact?.content ?: it.artifactEditContent,
                    lastInjectedMemorySnippets = result.injectedMemorySnippets,
                    lastContextExplanations = result.contextExplanations,
                    lastWebSearchSnippets = result.webSearchSnippets,
                    pendingMemorySave = result.pendingMemorySave,
                    pendingMemoryRecallQuery = result.pendingMemoryRecallQuery
                        ?: it.pendingMemoryRecallQuery.takeIf { result.pendingMemoryRecallCandidates.isEmpty() },
                    pendingMemoryRecallCandidates = result.pendingMemoryRecallCandidates
                        .ifEmpty { if (result.clearsPendingMemoryRecall()) emptyList() else it.pendingMemoryRecallCandidates },
                    pendingMemorySaveTargetCandidates = result.pendingMemorySaveTargetCandidates,
                    selectedContextMemoryIds = result.contextMemoryIds,
                    activeMemoryId = result.contextMemoryIds.toActiveMemoryId(it.activeMemoryId),
                    status = when {
                        generatedArtifact != null ->
                            "已生成产出：${generatedArtifact.title}"

                        result.commandIntent == VoiceCommandIntent.StopSession ->
                            "语音会话已结束"

                        result.commandIntent == VoiceCommandIntent.PauseListening ->
                            "已暂停监听"

                        result.commandIntent == VoiceCommandIntent.InterruptReply ->
                            "已停止朗读"

                        ttsFailure != null ->
                            if (autoContinue) {
                                "已听到并生成文字回复，但朗读失败：$ttsErrorMessage。已暂停监听"
                            } else {
                                "已听到并生成文字回复，但朗读失败：$ttsErrorMessage"
                            }

                        shouldContinue ->
                            "朗读完成，继续听"

                        result.webSearchSummary != null ->
                            "语音回合完成：联网搜索 ${result.webSearchSummary.statusText}"

                        result.workflowIntent?.action == ConversationWorkflowAction.ExportLatestArtifact ->
                            "正在导出最近成果"

                        result.workflowIntent != null ->
                            "已执行：${result.workflowIntent.displayName}"

                        it.mockMode ->
                            "语音回合完成：试用转写不识别真实内容，回复已尝试朗读"

                        else ->
                            "语音回合完成：$combinedTranscript"
                    }
                )
            }
            handleWorkflowSideEffects(result)
            }.onFailure { error ->
                if (error is CancellationException) throw error
                recordBetaEvent("voice_round_failed", "source=${if (autoContinue) "auto" else "voice"} error=${error.safeUiMessage().take(120)}")
                Log.w(AiEarbudLog.STT, "voice_round_failed error=${error.safeUiMessage()}")
            _uiState.update {
                it.copy(
                    voiceProcessing = false,
                    status = "语音回合失败：${error.safeUiMessage()}"
                )
            }
        }
    }

    private fun applyVoiceCommandSideEffects(commandIntent: VoiceCommandIntent?) {
        when (commandIntent) {
            VoiceCommandIntent.InterruptReply -> {
                container.ttsProvider.stopSpeaking()
                _uiState.update {
                    it.copy(status = "已停止朗读")
                }
            }

            VoiceCommandIntent.StopSession -> {
                continuousVoiceRequested = false
                turnAssembler.reset()
                container.voiceSessionController.requestStopVoiceSession()
                _uiState.update {
                    it.copy(
                        continuousVoiceActive = false,
                        voiceListeningPaused = false
                    )
                }
            }

            VoiceCommandIntent.PauseListening -> {
                continuousVoiceRequested = false
                turnAssembler.reset()
                _uiState.update {
                    it.copy(
                        continuousVoiceActive = it.audioDiagnostics.voiceSessionActive,
                        voiceListeningPaused = it.audioDiagnostics.voiceSessionActive
                    )
                }
            }

            VoiceCommandIntent.ResumeListening,
            VoiceCommandIntent.StartSession -> {
                continuousVoiceRequested = true
                turnAssembler.reset()
                _uiState.update {
                    it.copy(
                        continuousVoiceActive = true,
                        voiceListeningPaused = false
                    )
                }
            }

            VoiceCommandIntent.SelectBluetoothRoute -> {
                selectBluetoothAudioDevice()
            }

            VoiceCommandIntent.SelectPhoneRoute -> {
                selectPhoneAudioDevice()
            }

            else -> Unit
        }
    }

    private fun updateProviderSettings(transform: (ProviderSettings) -> ProviderSettings) {
        val updated = transform(_uiState.value.providerSettings)
        providerSettingsDirty = true
        container.voiceSessionController.updateTtsRouteDiagnostics(
            label = updated.ttsProviderLabel(),
            warning = updated.ttsReleaseWarning()
        )
        _uiState.update {
            it.copy(
                mockMode = updated.mockMode,
                providerSettings = updated,
                providerConfigErrors = updated.validationErrors()
            )
        }
        providerSettingsSaveJob?.cancel()
        providerSettingsSaveJob = viewModelScope.launch {
            delay(PROVIDER_SETTINGS_SAVE_DELAY_MS)
            val settingsToSave = _uiState.value.providerSettings
            runCatching {
                container.settingsRepository.saveProviderSettings(settingsToSave)
            }.onSuccess {
                if (_uiState.value.providerSettings == settingsToSave) {
                    providerSettingsDirty = false
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(status = "保存设置失败：${error.safeUiMessage()}")
                }
            }
        }
    }

    private fun showLicenseLimit(kind: LicenseLimitKind, overrideMessage: String? = null) {
        val notice = when (kind) {
            LicenseLimitKind.Domain -> LicenseLimitNotice(
                kind = kind,
                title = "Free 领域数量已达上限",
                message = overrideMessage
                    ?: "Free 体验版最多创建 ${LicensePolicy.FREE_DOMAIN_LIMIT} 个领域。你可以继续编辑当前领域，或激活 Pro 解锁更多领域。"
            )

            LicenseLimitKind.Memory -> LicenseLimitNotice(
                kind = kind,
                title = "Free 长期记忆已达上限",
                message = overrideMessage
                    ?: "Free 体验版最多保存 ${LicensePolicy.FREE_MEMORY_LIMIT} 条长期记忆。你可以删除旧记忆、导出备份，或激活 Pro。"
            )

            LicenseLimitKind.Artifact -> LicenseLimitNotice(
                kind = kind,
                title = "Free 成果数量已达上限",
                message = overrideMessage
                    ?: "Free 体验版最多生成 ${LicensePolicy.FREE_ARTIFACT_LIMIT} 个成果。你可以删除旧成果、导出备份，或激活 Pro。"
            )
        }
        _uiState.update {
            it.copy(
                licenseLimitNotice = notice,
                status = notice.message
            )
        }
    }

    private fun canCreateDomain(): Boolean = true
    private fun canCreateMemory(): Boolean = true
    private fun canCreateArtifact(): Boolean = true

    private fun licenseBlockForConversationText(text: String): String? {
        ConversationIntentRouter.route(text) ?: return null
        return null
    }

    private fun MainUiState.toDiagnosticsExport(): String =
        buildString {
            appendLine("AiEarbudMemory diagnostics export")
            appendLine("generated_at=${System.currentTimeMillis()}")
            appendLine("license=${licenseState.displayName()}")
            appendLine("license_source=${licenseState.activationSource.name}")
            appendLine("build=${appBuildInfo.displayLabel()} debuggable=${appBuildInfo.isDebuggable} release_signing=${appBuildInfo.releaseSigningConfigured}")
            appendLine("mock_mode=$mockMode")
            appendLine("status=${status.redactedForExport()}")
            appendCrashSummary(this@toDiagnosticsExport)
            appendLine()
            appendLine("[counts]")
            appendLine("domains=${domains.size}")
            appendLine("active_domain=$activeDomainId")
            appendLine("active_domain_name=${domains.firstOrNull { it.id == activeDomainId }?.name.orEmpty()}")
            appendLine("memories=${allMemories.size}")
            appendLine("sessions=$sessionCount")
            appendLine("summaries=${sessionSummaries.size}")
            appendLine("open_questions=${openQuestions.size}")
            appendLine("artifacts=${outputArtifacts.size}")
            appendLine()
            appendFirstLoopCompletion(this@toDiagnosticsExport)
            appendLine()
            appendReleaseReadiness(this@toDiagnosticsExport)
            appendLine()
            appendBetaTestScript(this@toDiagnosticsExport)
            appendLine()
            appendCommercialValidation(this@toDiagnosticsExport)
            appendLine()
            appendBetaMetrics(this@toDiagnosticsExport)
            appendLine()
            appendLine("[providers_redacted]")
            appendLine(providerSettings.toString().redactedForExport())
            appendLine("[external_exports_redacted]")
            appendLine(externalExportSettings.toString().redactedForExport())
            appendLine("llm_test=${llmTestResult.orEmpty().redactedForExport()}")
            appendLine("web_search_test=${webSearchTestResult.orEmpty().redactedForExport()}")
            if (providerConfigErrors.isNotEmpty()) {
                appendLine("provider_errors=${providerConfigErrors.joinToString { "${it.field}:${it.message}" }.redactedForExport()}")
            }
            appendLine()
            appendLine("[audio]")
            appendLine("mode=${audioDiagnostics.mode}")
            appendLine("route=${audioDiagnostics.activeRoute}")
            appendLine("voice_session_active=${audioDiagnostics.voiceSessionActive}")
            appendLine("recorder=${audioDiagnostics.recorderState} bytes=${audioDiagnostics.recorderBytes}")
            appendLine("tts=${audioDiagnostics.ttsState}")
            appendLine("tts_warning=${audioDiagnostics.ttsWarning.orEmpty().redactedForExport()}")
            appendLine("bluetooth_available=${audioDiagnostics.bluetoothAvailable}")
            appendLine("audio_error=${audioDiagnostics.lastAudioError.orEmpty().redactedForExport()}")
            appendLine()
            appendLine("[recent_rag_events]")
            recentRagEvents.take(10).forEach { event ->
                appendLine("${event.createdAt} strategy=${event.strategy} query=${event.query.take(80).redactedForExport()} ids=${event.selectedMemoryIds}")
            }
            appendLine()
            appendLine("[last_context]")
            appendLine("memory_snippets=${lastInjectedMemorySnippets.take(3).joinToString(" | ").take(500).redactedForExport()}")
            appendLine("web_snippets=${lastWebSearchSnippets.take(3).joinToString(" | ").take(500).redactedForExport()}")
        }

    private fun MainUiState.toProblemReportExport(): String =
        buildString {
            appendLine("AiEarbudMemory beta problem report")
            appendLine("generated_at=${System.currentTimeMillis()}")
            appendLine("share_note=This file is user-initiated and redacted for common API key/token patterns. Review before sharing.")
            appendLine()
            appendLine("[what_user_should_add]")
            appendLine("1. What did you expect?")
            appendLine("2. What actually happened?")
            appendLine("3. What did you tap or say right before the problem?")
            appendLine("4. Does it reproduce after restarting the app?")
            appendLine()
            appendLine("[triage_hints]")
            problemReportHints().forEach { appendLine("- ${it.redactedForExport()}") }
            appendLine()
            appendLine("[current_route]")
            appendLine("license=${licenseState.displayName()}")
            appendLine("license_source=${licenseState.activationSource.name}")
            appendLine("build=${appBuildInfo.displayLabel()} debuggable=${appBuildInfo.isDebuggable} release_signing=${appBuildInfo.releaseSigningConfigured}")
            appendLine("mock_mode=$mockMode")
            appendLine("active_tab=$selectedTab")
            appendLine("active_domain=${domains.firstOrNull { it.id == activeDomainId }?.name.orEmpty().redactedForExport()} ($activeDomainId)")
            appendLine("status=${status.redactedForExport()}")
            appendCrashSummary(this@toProblemReportExport)
            appendLine()
            appendLine("[audio_voice]")
            appendLine("voice_active=${audioDiagnostics.voiceSessionActive}")
            appendLine("route=${audioDiagnostics.activeRoute}")
            appendLine("selected_device=${audioDiagnostics.selectedDeviceId ?: "none"}")
            appendLine("available_devices=${audioDiagnostics.availableDevices.joinToString { it.displayLabel }.redactedForExport()}")
            appendLine("bluetooth_available=${audioDiagnostics.bluetoothAvailable}")
            appendLine("recorder=${audioDiagnostics.recorderState} bytes=${audioDiagnostics.recorderBytes}")
            appendLine("capture=${lastVoiceCaptureSummary.orEmpty().redactedForExport()}")
            appendLine("transcript=${lastVoiceTranscript.orEmpty().take(300).redactedForExport()}")
            appendLine("reply=${lastVoiceReply.orEmpty().take(500).redactedForExport()}")
            appendLine("tts_error=${lastVoiceTtsError.orEmpty().redactedForExport()}")
            appendLine("tts=${audioDiagnostics.ttsState} warning=${audioDiagnostics.ttsWarning.orEmpty().redactedForExport()}")
            appendLine("audio_error=${audioDiagnostics.lastAudioError.orEmpty().redactedForExport()}")
            appendLine()
            appendLine("[providers]")
            appendLine(providerSettings.toString().redactedForExport())
            appendLine("[external_exports]")
            appendLine(externalExportSettings.toString().redactedForExport())
            appendLine("llm_test=${llmTestResult.orEmpty().redactedForExport()}")
            appendLine("web_search_test=${webSearchTestResult.orEmpty().redactedForExport()}")
            providerConfigErrors.forEach { appendLine("provider_error=${it.field}:${it.message}".redactedForExport()) }
            appendLine()
            appendLine("[recent_turns]")
            turns.takeLast(8).forEach { turn ->
                appendLine("${turn.createdAt} ${turn.role} ${turn.providerKind}/${turn.providerModel}: ${turn.content.take(220).redactedForExport()}")
            }
            appendLine()
            appendLine("[recent_assets]")
            appendLine("domains=${domains.size} sessions=$sessionCount memories=${allMemories.size} summaries=${sessionSummaries.size} questions=${openQuestions.size} artifacts=${outputArtifacts.size}")
            appendLine("selected_memory=${selectedMemoryId.orEmpty()} selected_artifact=${selectedArtifactId.orEmpty()}")
            appendLine("pending_memory=${pendingMemorySave?.title.orEmpty().redactedForExport()}")
            appendLine()
            appendFirstLoopCompletion(this@toProblemReportExport)
            appendLine()
            appendReleaseReadiness(this@toProblemReportExport)
            appendLine()
            appendBetaTestScript(this@toProblemReportExport)
            appendLine()
            appendCommercialValidation(this@toProblemReportExport)
            appendLine()
            appendBetaMetrics(this@toProblemReportExport)
            appendLine()
            appendLine("[recent_rag_events]")
            recentRagEvents.take(10).forEach { event ->
                appendLine("${event.createdAt} strategy=${event.strategy} query=${event.query.take(120).redactedForExport()} ids=${event.selectedMemoryIds}")
            }
            appendLine()
            appendLine("[last_context]")
            appendLine("memory_snippets=${lastInjectedMemorySnippets.take(5).joinToString(" | ").take(800).redactedForExport()}")
            appendLine("web_snippets=${lastWebSearchSnippets.take(5).joinToString(" | ").take(800).redactedForExport()}")
            appendLine()
            appendLine("[raw_diagnostics_redacted]")
            appendLine(toDiagnosticsExport())
        }

    private fun StringBuilder.appendBetaMetrics(state: MainUiState) {
        appendLine("[beta_metrics]")
        appendLine("tracked_events=${state.betaEvents.size}")
        appendLine("home_goal_selected=${state.betaEvents.countByName("home_goal_selected")}")
        appendLine("home_goal_learning_domain=${state.betaEvents.countByMetadata("home_goal_selected", "goal=learning_domain")}")
        appendLine("home_goal_discussion_capture=${state.betaEvents.countByMetadata("home_goal_selected", "goal=discussion_capture")}")
        appendLine("home_goal_idea_organizing=${state.betaEvents.countByMetadata("home_goal_selected", "goal=idea_organizing")}")
        appendLine("domain_created=${state.betaEvents.countByName("domain_created")}")
        appendLine("conversation_sent=${state.betaEvents.countByName("conversation_sent")}")
        appendLine("session_summarized=${state.betaEvents.countByName("session_summarized")}")
        appendLine("memory_confirmed=${state.betaEvents.countByName("memory_preview_confirmed") + state.betaEvents.countByName("memory_preview_merged")}")
        appendLine("artifact_generated=${state.betaEvents.countByName("artifact_generated")}")
        appendLine("artifact_exported=${state.betaEvents.countByName("artifact_exported")}")
        appendLine("artifact_notion_exported=${state.betaEvents.countByName("artifact_notion_exported")}")
        appendLine("domain_bundle_exported=${state.betaEvents.countByName(DOMAIN_BUNDLE_EXPORTED_EVENT)}")
        appendLine("domain_markdown_folder_exported=${state.betaEvents.countByName(DOMAIN_MARKDOWN_FOLDER_EXPORTED_EVENT)}")
        appendLine("domain_markdown_tree_exported=${state.betaEvents.countByName(DOMAIN_MARKDOWN_TREE_EXPORTED_EVENT)}")
        appendLine("domain_markdown_zip_shared=${state.betaEvents.countByName(DOMAIN_MARKDOWN_ZIP_SHARED_EVENT)}")
        appendLine("domain_markdown_zip_document_saved=${state.betaEvents.countByName(DOMAIN_MARKDOWN_ZIP_DOCUMENT_SAVED_EVENT)}")
        appendLine("material_text_imported=${state.betaEvents.countByName(MATERIAL_TEXT_IMPORTED_EVENT)}")
        appendLine("material_study_plan_generated=${state.betaEvents.countByName(MATERIAL_STUDY_PLAN_GENERATED_EVENT)}")
        appendLine("continue_last_used=${state.betaEvents.countByName("continue_last_used")}")
        appendLine("llm_self_test_passed=${state.betaEvents.countByName("llm_self_test_passed")}")
        appendLine("llm_self_test_failed=${state.betaEvents.countByName("llm_self_test_failed")}")
        appendLine("web_search_self_test_passed=${state.betaEvents.countByName("web_search_self_test_passed")}")
        appendLine("web_search_self_test_failed=${state.betaEvents.countByName("web_search_self_test_failed")}")
        appendLine("voice_round_completed=${state.betaEvents.countByName("voice_round_completed")}")
        appendLine("voice_reply_interrupted=${state.betaEvents.countByName("voice_reply_interrupted")}")
        appendLine("voice_round_issues=${state.betaEvents.countByNames("voice_round_failed", "voice_round_short_capture", "voice_turn_ignored")}")
        appendLine("beta_script_step_started=${state.betaEvents.countByName(BETA_SCRIPT_STEP_STARTED)}")
        appendLine("beta_script_step_passed=${state.betaEvents.countByName(BETA_SCRIPT_STEP_PASSED)}")
        appendLine("beta_script_step_failed=${state.betaEvents.countByName(BETA_SCRIPT_STEP_FAILED)}")
        appendLine("commercial_pro_buy_once=${state.betaEvents.countByName(COMMERCIAL_SIGNAL_PRO_BUY_ONCE)}")
        appendLine("commercial_pro_maybe_later=${state.betaEvents.countByName(COMMERCIAL_SIGNAL_PRO_MAYBE_LATER)}")
        appendLine("commercial_pro_not_enough_value=${state.betaEvents.countByName(COMMERCIAL_SIGNAL_PRO_NOT_ENOUGH_VALUE)}")
        appendLine("commercial_plus_cloud_sync=${state.betaEvents.countByName(COMMERCIAL_SIGNAL_PLUS_CLOUD_SYNC)}")
        appendLine("commercial_plus_templates=${state.betaEvents.countByName(COMMERCIAL_SIGNAL_PLUS_TEMPLATES)}")
        appendLine("first_output_minutes=${state.firstOutputMinutesForExport()?.toString() ?: "n/a"}")
        appendLine("[recent_beta_events]")
        state.betaEvents.take(20).forEach { event ->
            appendLine("${event.createdAt} ${event.name} domain=${event.domainId.orEmpty()} session=${event.sessionId.orEmpty()} meta=${event.metadata.redactedForExport()}")
        }
    }

    private fun StringBuilder.appendCrashSummary(state: MainUiState) {
        val crash = state.crashReportSummary
        appendLine("[crash_summary]")
        appendLine("has_crash=${crash.hasCrash}")
        appendLine("count=${crash.count}")
        appendLine("current_version=${crash.currentVersionName} (${crash.currentVersionCode?.toString() ?: "n/a"})")
        appendLine("current_version_crashes=${crash.currentVersionCrashCount}")
        appendLine("distinct_versions=${crash.distinctVersionCount}")
        appendLine("latest_at=${crash.latestAt?.toString() ?: "n/a"}")
        appendLine("latest_version=${crash.latestVersionName} (${crash.latestVersionCode?.toString() ?: "n/a"})")
        appendLine("latest_thread=${crash.latestThread.redactedForExport()}")
        appendLine("latest_exception=${crash.latestException.redactedForExport()}")
        appendLine("latest_message=${crash.latestMessage.redactedForExport()}")
    }

    private fun StringBuilder.appendFirstLoopCompletion(state: MainUiState) {
        val report = state.firstLoopCompletionReport()
        appendLine("[first_loop_completion]")
        appendLine("title=${report.title.redactedForExport()}")
        appendLine("outcome=${report.outcome}")
        appendLine("progress=${report.completedCount}/${report.totalCount}")
        appendLine("next_action=${report.nextAction.redactedForExport()}")
        report.items.forEach { item ->
            appendLine("${item.title}=${if (item.done) "done" else "todo"} detail=${item.detail.redactedForExport()}")
        }
    }

    private fun StringBuilder.appendReleaseReadiness(state: MainUiState) {
        val report = state.releaseReadinessReport()
        appendLine("[release_readiness]")
        appendLine("headline=${report.headline.redactedForExport()}")
        appendLine("beta_ready=${report.betaReady}")
        appendLine("commercial_ready=${report.commercialReady}")
        appendLine("next_action=${report.nextAction.redactedForExport()}")
        report.items.forEach { item ->
            appendLine(
                "${item.title}=${item.status.label} beta_block=${item.blocksBeta} commercial_block=${item.blocksCommercial} detail=${item.detail.redactedForExport()}"
            )
        }
        appendLine()
        appendLine("[store_compliance]")
        appendLine("ready=${report.storeComplianceReport.readyForCommercial}")
        appendLine("covered=${report.storeComplianceReport.readyCount}/${report.storeComplianceReport.requiredCount}")
        appendLine("blocking=${report.storeComplianceReport.blockingCount}")
        report.storeComplianceReport.items.forEach { item ->
            appendLine(
                "${item.id}=${item.status.label} commercial_block=${item.blocksCommercial} title=${item.title.redactedForExport()} detail=${item.detail.redactedForExport()}"
            )
        }
    }

    private fun StringBuilder.appendBetaTestScript(state: MainUiState) {
        val report = state.betaTestScriptReport()
        appendLine("[beta_test_script]")
        appendLine("summary=${report.summary.redactedForExport()}")
        appendLine("progress=${report.passedCount}/${report.steps.size}")
        appendLine("failed=${report.failedCount}")
        appendLine("next_step=${report.nextStep?.title.orEmpty().redactedForExport()}")
        report.steps.forEach { step ->
            appendLine(
                "${step.id}=${step.status.label} title=${step.title.redactedForExport()} evidence=${step.evidence.redactedForExport()}"
            )
        }
    }

    private fun StringBuilder.appendCommercialValidation(state: MainUiState) {
        val report = state.commercialValidationReport()
        appendLine("[commercial_validation]")
        appendLine("latest_pro_signal=${report.latestProSignal?.label.orEmpty().redactedForExport()}")
        appendLine("pro_signal_count=${report.proSignalCount}")
        appendLine("plus_interest_count=${report.plusInterestCount}")
        appendLine("recommendation=${report.recommendation.redactedForExport()}")
    }

    private fun List<BetaEventEntity>.countByName(name: String): Int =
        count { it.name == name }

    private fun List<BetaEventEntity>.countByMetadata(name: String, metadataToken: String): Int =
        count { it.name == name && it.metadata.contains(metadataToken) }

    private fun List<BetaEventEntity>.countByNames(vararg names: String): Int {
        val wanted = names.toSet()
        return count { it.name in wanted }
    }

    private fun MainUiState.firstOutputMinutesForExport(): Long? {
        val firstStart = betaEvents
            .filter { it.name in setOf("domain_created", "guided_text_learning_started", "new_session_started", "conversation_sent") }
            .minOfOrNull { it.createdAt }
        val firstArtifact = outputArtifacts.minOfOrNull { it.createdAt }
        if (firstStart == null || firstArtifact == null || firstArtifact < firstStart) return null
        return ((firstArtifact - firstStart) / 60_000L).coerceAtLeast(0L)
    }

    private fun MainUiState.problemReportHints(): List<String> =
        buildList {
            val scriptReport = betaTestScriptReport()
            if (scriptReport.failedCount > 0) {
                add("Beta test script has ${scriptReport.failedCount} failed step(s); next unresolved step: ${scriptReport.nextStep?.title.orEmpty()}.")
            }
            if (crashReportSummary.hasCrash) {
                add("Local crash reporter has ${crashReportSummary.count} stored crash report(s), ${crashReportSummary.currentVersionCrashCount} on current version ${crashReportSummary.currentVersionName}; latest: ${crashReportSummary.latestException} ${crashReportSummary.latestMessage}.")
            }
            commercialValidationReport().latestProSignal?.let {
                add("Latest commercial validation signal: ${it.label}.")
            }
            if (audioDiagnostics.lastAudioError != null) add("Audio route or recorder reported an error: ${audioDiagnostics.lastAudioError}")
            if (!audioDiagnostics.bluetoothAvailable) add("No Bluetooth communication device is currently available to the app.")
            if (audioDiagnostics.ttsState.contains("error", ignoreCase = true)) add("TTS is in an error state.")
            audioDiagnostics.ttsWarning?.takeIf { it.isNotBlank() }?.let { add("TTS release warning: $it") }
            if (audioDiagnostics.recorderState.contains("Recording", ignoreCase = true) && audioDiagnostics.recorderBytes == 0) {
                add("Recorder is active but has captured 0 bytes.")
            }
            if (providerConfigErrors.isNotEmpty()) add("Provider settings validation has ${providerConfigErrors.size} issue(s).")
            if (status.contains("失败") || status.contains("错误") || status.contains("Error", ignoreCase = true)) {
                add("Current UI status indicates a recent failure: $status")
            }
            if (mockMode) add("Trial mode is on, so external LLM/API behavior is not being exercised.")
            if (recentRagEvents.any { it.strategy.startsWith("domain_hybrid_fts_cosine:") }) {
                add("Recent RAG events include domain-scoped retrieval; check selected ids if memory recall looks wrong.")
            }
            if (isEmpty()) add("No obvious local error flag is set. Use the reproduction notes above to describe the issue.")
        }

    private fun Throwable.safeUiMessage(): String =
        (message ?: this::class.java.simpleName)
            .take(300)
            .redactedForExport()

    private fun String.artifactOptionLabel(): String =
        when (this) {
            ArtifactGenerationOptions.DEPTH_BRIEF -> "简洁"
            ArtifactGenerationOptions.DEPTH_DETAILED -> "详细"
            ArtifactGenerationOptions.PURPOSE_RESEARCH -> "研究分析"
            ArtifactGenerationOptions.PURPOSE_OUTPUT -> "对外产出"
            ArtifactGenerationOptions.PURPOSE_LEARNING -> "学习复习"
            else -> "标准"
        }

    private fun String.redactedForExport(): String =
        replace(Regex("(?i)(bearer\\s+)[^\\s,}\\n]+"), "$1<redacted>")
            .replace(Regex("(?i)(api[_-]?key|authorization|token)\\s*[:=]\\s*[^,}\\n\\s]+"), "$1=<redacted>")
            .replace(Regex("sk-[A-Za-z0-9_-]+"), "sk-<redacted>")

    private fun cosine(left: FloatArray, right: FloatArray): Float {
        var dot = 0.0
        var leftNorm = 0.0
        var rightNorm = 0.0
        for (index in left.indices) {
            dot += left[index] * right[index]
            leftNorm += left[index] * left[index]
            rightNorm += right[index] * right[index]
        }
        return (dot / (sqrt(leftNorm) * sqrt(rightNorm))).toFloat()
    }

    private fun describeAudioCapture(byteCount: Int): String {
        val seconds = byteCount / PCM_BYTES_PER_SECOND
        val kilobytes = byteCount / 1024.0
        return String.format(Locale.US, "%.1f 秒 / %.1f KB", seconds, kilobytes)
    }

    private fun ensureDefaultDomain() {
        viewModelScope.launch {
            val dao = container.database.domainDao()
            if (dao.getById(BuiltInDomains.DEFAULT_DOMAIN_ID) == null) {
                val now = System.currentTimeMillis()
                dao.upsert(
                    DomainEntity(
                        id = BuiltInDomains.DEFAULT_DOMAIN_ID,
                        name = BuiltInDomains.DEFAULT_DOMAIN_NAME,
                        description = "",
                        learningGoal = "",
                        currentQuestion = "",
                        keywords = "",
                        status = "active",
                        createdAt = now,
                        updatedAt = now,
                        lastActiveAt = now
                    )
                )
            }
        }
    }

    private fun startDebugSession(domainId: String = _uiState.value.activeDomainId) {
        viewModelScope.launch {
            val session = container.conversationRepository.createDebugSession(domainId)
            bindSession(session.id)
            _uiState.update {
                it.copy(
                    activeMemoryId = null,
                    selectedContextMemoryIds = emptyList(),
                    pendingMemoryRecallQuery = null,
                    pendingMemoryRecallCandidates = emptyList(),
                    pendingMemorySaveTargetCandidates = emptyList()
                )
            }
        }
    }

    private fun bindSession(sessionId: String) {
        _uiState.update { it.copy(sessionId = sessionId) }
        turnsJob?.cancel()
        turnsJob = viewModelScope.launch {
            container.conversationRepository.observeTurns(sessionId).collect { turns ->
                _uiState.update { it.copy(turns = turns) }
            }
        }
    }


    private fun observeSettings() {
        viewModelScope.launch {
            container.settingsRepository.providerSettings.collect { settings ->
                if (providerSettingsDirty) return@collect
                container.voiceSessionController.updateTtsRouteDiagnostics(
                    label = settings.ttsProviderLabel(),
                    warning = settings.ttsReleaseWarning()
                )
                _uiState.update {
                    it.copy(
                        mockMode = settings.mockMode,
                        providerSettings = settings,
                        providerConfigErrors = settings.validationErrors()
                    )
                }
            }
        }
    }

    private fun observeExternalExportSettings() {
        viewModelScope.launch {
            container.settingsRepository.externalExportSettings.collect { settings ->
                _uiState.update {
                    it.copy(
                        externalExportSettings = settings,
                        externalExportConfigErrors = settings.validationErrors()
                    )
                }
            }
        }
    }

    private fun observeDomains() {
        viewModelScope.launch {
            container.database.domainDao().observeDomains().collect { domains ->
                val safeDomains = domains.ifEmpty {
                    listOf(
                        DomainEntity(
                            id = BuiltInDomains.DEFAULT_DOMAIN_ID,
                            name = BuiltInDomains.DEFAULT_DOMAIN_NAME,
                            description = "",
                            learningGoal = "",
                            currentQuestion = "",
                            keywords = "",
                            status = "active",
                            createdAt = 0L,
                            updatedAt = 0L,
                            lastActiveAt = 0L
                        )
                    )
                }
                _uiState.update { state ->
                    val active = safeDomains.firstOrNull { it.id == state.activeDomainId } ?: safeDomains.first()
                    state.copy(
                        domains = safeDomains,
                        activeDomainId = active.id,
                        domainName = state.domainName.ifBlank { active.name },
                        domainDescription = state.domainDescription.ifBlank { active.description },
                        domainLearningGoal = state.domainLearningGoal.ifBlank { active.learningGoal },
                        domainCurrentQuestion = state.domainCurrentQuestion.ifBlank { active.currentQuestion },
                        domainKeywords = state.domainKeywords.ifBlank { active.keywords }
                    )
                }
            }
        }
    }

    private fun observeLearningAssets() {
        viewModelScope.launch {
            container.database.sessionSummaryDao().observeAll().collect { summaries ->
                _uiState.update { it.copy(sessionSummaries = summaries) }
            }
        }
        viewModelScope.launch {
            container.database.openQuestionDao().observeActive().collect { questions ->
                _uiState.update { it.copy(openQuestions = questions) }
            }
        }
        viewModelScope.launch {
            container.database.outputArtifactDao().observeAll().collect { artifacts ->
                _uiState.update { it.copy(outputArtifacts = artifacts) }
            }
        }
        viewModelScope.launch {
            container.database.outputArtifactDao().observeRecent(3).collect { artifacts ->
                _uiState.update { it.copy(recentArtifacts = artifacts) }
            }
        }
    }

    private fun observeMemories() {
        viewModelScope.launch {
            container.memoryRepository.observeActiveMemoryCards().collect { memories ->
                _uiState.update {
                    val visible = if (it.memorySearchAppliedQuery.isBlank()) memories else it.visibleMemories
                    it.copy(
                        allMemories = memories,
                        visibleMemories = visible,
                        activeMemoryCount = memories.size
                    )
                }
            }
        }
        viewModelScope.launch {
            container.database.sessionDao().observeSessions().collect { sessions ->
                _uiState.update { it.copy(sessionCount = sessions.size) }
            }
        }
        viewModelScope.launch {
            container.database.ragEventDao().observeRecent(5).collect { events ->
                _uiState.update { it.copy(recentRagEvents = events) }
            }
        }
        viewModelScope.launch {
            container.database.betaEventDao().observeRecent(200).collect { events ->
                _uiState.update { it.copy(betaEvents = events) }
            }
        }
    }

    private fun recordBetaEvent(
        name: String,
        metadata: String = "",
        domainIdOverride: String? = null,
        sessionIdOverride: String? = null
    ) {
        val snapshot = _uiState.value
        val event = BetaEventEntity(
            id = "beta-${UUID.randomUUID()}",
            name = name,
            domainId = domainIdOverride ?: snapshot.activeDomainId,
            sessionId = sessionIdOverride ?: snapshot.sessionId,
            metadata = metadata.take(500),
            createdAt = System.currentTimeMillis()
        )
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                container.database.betaEventDao().insert(event)
            }.onFailure { error ->
                Log.w(AiEarbudLog.METRICS, "beta_event_insert_failed name=$name error=${error.safeUiMessage()}")
            }
        }
    }

    private fun observeDiagnostics() {
        viewModelScope.launch {
            container.audioDiagnosticsRepository.diagnostics.collect { diagnostics ->
                val previousActive = _uiState.value.audioDiagnostics.voiceSessionActive
                val shouldStartAutoLoop = diagnostics.voiceSessionActive &&
                    continuousVoiceRequested &&
                    autoVoiceLoopJob?.isActive != true &&
                    !_uiState.value.voiceListeningPaused &&
                    !_uiState.value.voiceProcessing
                _uiState.update {
                    val status = when {
                        diagnostics.voiceSessionActive &&
                            !it.audioDiagnostics.voiceSessionActive &&
                            it.status == "正在启动语音会话" ->
                            "语音会话已启动：${diagnostics.activeRoute}"

                        !diagnostics.voiceSessionActive &&
                            it.audioDiagnostics.voiceSessionActive &&
                            it.status == "正在停止语音会话" ->
                            "语音会话已停止"

                        else -> it.status
                    }
                    it.copy(
                        audioDiagnostics = diagnostics,
                        continuousVoiceActive = diagnostics.voiceSessionActive && continuousVoiceRequested,
                        status = status
                    )
                }
                if (diagnostics.voiceSessionActive && !previousActive) {
                    recordBetaEvent("voice_session_started", "route=${diagnostics.activeRoute.take(80)} bluetooth=${diagnostics.bluetoothAvailable}")
                } else if (!diagnostics.voiceSessionActive && previousActive) {
                    recordBetaEvent("voice_session_stopped")
                }
                if (shouldStartAutoLoop) {
                    startAutoVoiceLoop()
                }
            }
        }
        _uiState.update {
            it.copy(audioDiagnostics = container.audioDiagnosticsRepository.snapshot())
        }
    }

    private fun refreshMemorySearch(query: String, updateStatus: Boolean = false) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            val trimmedQuery = query.trim()
            val visible = if (trimmedQuery.isBlank()) {
                _uiState.value.allMemories
            } else {
                container.memoryRepository.search(trimmedQuery, domainId = null)
            }
            _uiState.update {
                it.copy(
                    memorySearchAppliedQuery = trimmedQuery,
                    visibleMemories = visible,
                    status = if (updateStatus) {
                        if (trimmedQuery.isBlank()) {
                            "已显示全部 ${visible.size} 条记忆"
                        } else {
                            "已搜索：$trimmedQuery，找到 ${visible.size} 条记忆"
                        }
                    } else {
                        it.status
                    }
                )
            }
        }
    }

    private fun loadMemorySourceTurns(memory: MemoryCardEntity) {
        val sourceIds = memory.sourceTurnIdList()
        if (sourceIds.isEmpty()) {
            _uiState.update {
                if (it.selectedMemoryId == memory.id) {
                    it.copy(selectedMemorySourceTurns = emptyList())
                } else {
                    it
                }
            }
            return
        }
        viewModelScope.launch {
            val turns = withContext(Dispatchers.IO) {
                container.database.turnDao().getTurnsByIds(sourceIds)
            }
            _uiState.update {
                if (it.selectedMemoryId == memory.id) {
                    it.copy(selectedMemorySourceTurns = turns)
                } else {
                    it
                }
            }
        }
    }

    private suspend fun buildSelectedMemoryExportMarkdown(
        selectedMemories: List<MemoryCardEntity>
    ): String = withContext(Dispatchers.IO) {
        val state = _uiState.value
        val sourceTurnsByMemory = if (state.memoryExportIncludeSourceDialogue) {
            selectedMemories.associate { memory ->
                memory.id to container.database.turnDao().getTurnsByIds(memory.sourceTurnIdList())
            }
        } else {
            emptyMap()
        }
        val localDraft = selectedMemories.toSelectedMemoryMarkdown(
            template = state.memoryExportTemplate,
            sourceTurnsByMemory = sourceTurnsByMemory
        )
        if (state.providerSettings.mockMode || state.memoryExportTemplate == MEMORY_EXPORT_TEMPLATE_RAW) {
            return@withContext localDraft
        }
        val model = state.providerSettings.effectiveLlmModel()
        runCatching {
            container.llmProvider.complete(
                ChatRequest(
                    model = model,
                    messages = listOf(
                        ChatMessage(
                            role = "system",
                            content = """
                                You are an AiEarbudMemory export skill.
                                Produce a polished Chinese Markdown draft from selected user memories.
                                Use only the supplied memories and source dialogue. Do not invent facts.
                                If evidence is thin, say what still needs verification.
                                Follow the requested output type and the user's answer style.
                            """.trimIndent()
                        ),
                        ChatMessage(
                            role = "user",
                            content = """
                                Output type: ${state.memoryExportTemplate.toMemoryExportTemplateLabel()}

                                User answer style:
                                ${state.providerSettings.promptPresetInstruction()}

                                Selected memories and optional source dialogue:
                                ${selectedMemories.toLlmExportContext(sourceTurnsByMemory)}

                                Local fallback draft shape:
                                ${localDraft.take(1800)}
                            """.trimIndent()
                        )
                    ),
                    temperature = 0.2,
                    maxTokens = 1800
                )
            ).text.trim()
        }.getOrNull()
            ?.takeIf { it.length >= 80 && it.contains("#") }
            ?: localDraft
    }

    class Factory(
        private val container: AppContainer
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(MainViewModel::class.java)) {
                return MainViewModel(container) as T
            }
            error("Unknown ViewModel class: ${modelClass.name}")
        }
    }

    private companion object {
        private const val PCM_BYTES_PER_SECOND = 16_000.0 * 2.0
        private const val MIN_VOICE_CAPTURE_BYTES = 16_000
        private const val AUTO_LISTEN_RETRY_DELAY_MS = 250L
        private const val PROVIDER_SETTINGS_SAVE_DELAY_MS = 800L
    }
}

