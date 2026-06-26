package com.aiearbudmemory.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.aiearbudmemory.audio.AudioDeviceDescriptor
import com.aiearbudmemory.audio.AudioPermissions
import com.aiearbudmemory.data.BetaEventEntity
import com.aiearbudmemory.conversation.ArtifactGenerationOptions
import com.aiearbudmemory.conversation.MemorySavePreview
import com.aiearbudmemory.data.BuiltInDomains
import com.aiearbudmemory.data.DomainEntity
import com.aiearbudmemory.data.MemoryCardEntity
import com.aiearbudmemory.data.OpenQuestionEntity
import com.aiearbudmemory.data.OutputArtifactEntity
import com.aiearbudmemory.data.RagEventEntity
import com.aiearbudmemory.data.SessionSummaryEntity
import com.aiearbudmemory.data.TurnEntity
import com.aiearbudmemory.license.LicensePolicy
import com.aiearbudmemory.license.LicenseState
import com.aiearbudmemory.providers.effectiveSttProviderName
import com.aiearbudmemory.settings.ProviderSettings
import com.aiearbudmemory.materials.DocumentMaterialReader
import com.aiearbudmemory.ui.components.EmptyStateCard
import com.aiearbudmemory.ui.components.TurnRow
import java.util.Locale

@Composable
fun AiEarbudMemoryApp(viewModel: MainViewModel) {
    val state by viewModel.uiState.collectAsState()
    val voicePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        viewModel.refreshAudioDiagnostics()
        val canStart = grants.entries
            .filterNot { it.key == Manifest.permission.POST_NOTIFICATIONS }
            .all { it.value }
        if (canStart) {
            viewModel.startVoiceSession()
        }
    }
    val jsonBackupDocumentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        viewModel.saveLocalDataJsonBackupToUri(uri)
    }
    val jsonBackupImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        viewModel.importLocalDataJsonBackupFromUri(uri)
    }
    val materialImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        viewModel.importMaterialDocumentsFromUris(uris)
    }
    val requestVoiceStart = {
        voicePermissionLauncher.launch(AudioPermissions.runtimePermissionsForVoiceSession())
    }
    val requestJsonBackupDocumentSave = {
        jsonBackupDocumentLauncher.launch(viewModel.localDataJsonBackupFileName())
    }
    val requestJsonBackupImport = {
        jsonBackupImportLauncher.launch(arrayOf("application/json", "text/json", "text/plain", "*/*"))
    }
    val requestMaterialImport = {
        materialImportLauncher.launch(DocumentMaterialReader.supportedMimeTypes())
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                state.visibleAppTabs().forEach { tab ->
                    NavigationBarItem(
                        selected = state.selectedTab == tab,
                        onClick = { viewModel.selectTab(tab) },
                        icon = {
                            Icon(
                                imageVector = tab.icon(),
                                contentDescription = tab.label
                            )
                        },
                        label = { Text(tab.label) }
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Header(state)
            when (state.selectedTab) {
                AppTab.Home -> HomeScreen(state, viewModel, requestVoiceStart)
                AppTab.Conversation -> ConversationScreen(state, viewModel)
                AppTab.Domain -> DomainScreen(state, viewModel)
                AppTab.Library -> LibraryScreen(
                    state,
                    viewModel,
                    requestJsonBackupDocumentSave,
                    requestJsonBackupImport,
                    requestMaterialImport
                )
                AppTab.Settings -> SettingsScreen(state, viewModel, requestVoiceStart)
            }
        }
    }
}

private fun AppTab.icon() = when (this) {
    AppTab.Home -> Icons.Filled.Home
    AppTab.Conversation -> Icons.Filled.Create
    AppTab.Domain -> Icons.Filled.Star
    AppTab.Library -> Icons.AutoMirrored.Filled.List
    AppTab.Settings -> Icons.Filled.Settings
}

private fun MainUiState.visibleAppTabs(): List<AppTab> =
    if (activeDomainId != BuiltInDomains.DEFAULT_DOMAIN_ID) {
        listOf(AppTab.Home, AppTab.Conversation, AppTab.Domain, AppTab.Library, AppTab.Settings)
    } else {
        listOf(AppTab.Home, AppTab.Conversation, AppTab.Library, AppTab.Settings)
    }

@Composable
private fun Header(state: MainUiState) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Text(
            text = "AiEarbudMemory",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = state.headerSubtitle(),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    HorizontalDivider()
}

@Composable
private fun HomeScreen(
    state: MainUiState,
    viewModel: MainViewModel,
    requestVoiceStart: () -> Unit
) {
    val isNewUser = state.sessionCount == 0 && state.allMemories.isEmpty()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            HomeOverviewCard(
                state = state,
                viewModel = viewModel,
                isNewUser = isNewUser,
                requestVoiceStart = requestVoiceStart
            )
        }
        state.licenseLimitNotice?.let { notice ->
            item {
                LicenseLimitNoticeCard(notice, viewModel)
            }
        }
        if (state.audioDiagnostics.lastAudioError != null || state.providerConfigErrors.isNotEmpty()) {
            item {
                ErrorRecoveryPanel(state, viewModel)
            }
        }
        if (state.recentArtifacts.isNotEmpty()) {
            item {
                SectionTitle("最近成果")
                state.recentArtifacts.forEach { artifact ->
                    OutputArtifactRow(artifact, viewModel)
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
        val nextQuestions = state.openQuestions
            .filter { it.domainId == state.activeDomainId && isActionableOpenQuestion(it) }
            .take(3)
        if (nextQuestions.isNotEmpty()) {
            item {
                SectionTitle("今日待处理")
                nextQuestions.forEach { question ->
                    OpenQuestionRow(question, viewModel)
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
        state.pendingMemorySave?.let { preview ->
            item {
                PendingMemorySaveCard(preview, viewModel)
            }
        }
        if (state.lastContextExplanations.isNotEmpty() || state.lastInjectedMemorySnippets.isNotEmpty() || state.lastWebSearchSnippets.isNotEmpty()) {
            item {
                EvidencePanel(state)
            }
        }
        if (state.audioDiagnostics.voiceSessionActive || state.voiceProcessing) {
            item {
                HomeVoiceSessionCard(state, viewModel)
            }
        }
        item {
            SectionTitle("最近对话")
            if (state.turns.isEmpty()) {
                Text("暂无对话")
            } else {
                state.turns.takeLast(4).forEach { turn ->
                    TurnRow(turn)
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun HomeOverviewCard(
    state: MainUiState,
    viewModel: MainViewModel,
    isNewUser: Boolean,
    requestVoiceStart: () -> Unit
) {
    val activeDomain = state.domains.firstOrNull { it.id == state.activeDomainId }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (isNewUser) {
                // New user: show goal chooser + quick start
                Text("欢迎使用 AiEarbudMemory", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                Text("用蓝牙耳机或手机麦克风，把你的对话转成学习成果。先选一个目标开始：", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = viewModel::startLearningDomainGoal, modifier = Modifier.weight(1f)) {
                        Text("🎯 学习领域")
                    }
                    OutlinedButton(onClick = viewModel::startDiscussionCaptureGoal, modifier = Modifier.weight(1f)) {
                        Text("💬 记录讨论")
                    }
                    OutlinedButton(onClick = viewModel::startIdeaOrganizingGoal, modifier = Modifier.weight(1f)) {
                        Text("💡 整理想法")
                    }
                }
            } else {
                // Returning user: show domain overview
                Text(activeDomain?.name ?: "当前领域", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                if (activeDomain?.learningGoal?.isNotBlank() == true) {
                    Text(activeDomain.learningGoal, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                InlineMetricRow(items = listOf(
                    "会话" to "${state.sessionCount}",
                    "记忆" to "${state.allMemories.size}",
                    "成果" to "${state.recentArtifacts.size}",
                    "待处理" to "${state.openQuestions.count { isActionableOpenQuestion(it) }}"
                ))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = viewModel::continueLastSession, modifier = Modifier.weight(1f)) {
                        Text("继续学习")
                    }
                    OutlinedButton(onClick = requestVoiceStart, modifier = Modifier.weight(1f)) {
                        Text("语音学习")
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeVoiceInputStatusPanel(
    state: MainUiState,
    viewModel: MainViewModel,
    requestVoiceStart: () -> Unit
) {
    SectionTitle("语音输入")
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(voiceInputStatusTitle(state), fontWeight = FontWeight.SemiBold)
            Text(
                voiceInputStatusDetail(state),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "路由：${state.audioDiagnostics.activeRoute} · 录音：${state.audioDiagnostics.recorderState} · TTS：${state.audioDiagnostics.ttsState}",
                style = MaterialTheme.typography.bodySmall
            )
            state.lastVoiceTranscript?.takeIf { it.isNotBlank() }?.let {
                Text("最近听到：$it", style = MaterialTheme.typography.bodySmall)
            }
            state.lastVoiceReply?.takeIf { it.isNotBlank() }?.let {
                Text("最近文字回复：$it", style = MaterialTheme.typography.bodySmall)
            }
            state.lastVoiceTtsError?.takeIf { it.isNotBlank() }?.let {
                Text(
                    "朗读失败：$it",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            state.audioDiagnostics.lastAudioError?.let {
                Text(
                    "音频问题：$it",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        when {
                            state.voiceProcessing -> viewModel.interruptVoiceReply()
                            !state.audioDiagnostics.voiceSessionActive -> requestVoiceStart()
                            state.voiceListeningPaused || !state.continuousVoiceActive -> viewModel.resumeVoiceListening()
                            else -> viewModel.pauseVoiceListening()
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(voicePrimaryButtonLabel(state))
                }
                OutlinedButton(
                    onClick = viewModel::refreshAudioDiagnostics,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("刷新")
                }
            }
            OutlinedButton(
                onClick = { viewModel.selectTab(AppTab.Settings) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("打开音频设置与诊断")
            }
        }
    }
}

private fun voiceInputStatusTitle(state: MainUiState): String =
    when {
        state.voiceProcessing -> "正在处理语音或朗读回复"
        state.audioDiagnostics.recorderState == "Recording" -> "正在听你说话"
        state.audioDiagnostics.voiceSessionActive -> "语音会话已启动"
        else -> "语音未启动：现在不会听你说话"
    }

private fun voiceInputStatusDetail(state: MainUiState): String =
    when {
        state.audioDiagnostics.voiceSessionActive &&
            (state.audioDiagnostics.activeRoute.contains("Bluetooth", ignoreCase = true) ||
                state.audioDiagnostics.activeRoute.contains("蓝牙")) ->
            "当前会尝试使用蓝牙耳机作为通话输入。说完后等待识别和回复。"
        state.audioDiagnostics.voiceSessionActive ->
            "当前会使用手机麦克风或系统通信设备输入。蓝牙未进入通话输入时，可以先用手机麦克风验证。"
        state.audioDiagnostics.bluetoothAvailable ->
            "系统已发现蓝牙通话设备，但必须先点“开始语音会话”，App 才会打开麦克风。"
        else ->
            "未发现蓝牙通话麦克风。你仍然可以先用手机麦克风测试语音和 LLM 是否可用。"
    }

private fun LicenseState.labelForHome(): String =
    if (isPro) "Pro" else "Free"

@Composable
private fun LicenseLimitNoticeCard(notice: LicenseLimitNotice, viewModel: MainViewModel) {
    SectionTitle("Free 上限")
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(notice.title, fontWeight = FontWeight.SemiBold)
            Text(notice.message)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = viewModel::manageLimitedLocalData, modifier = Modifier.weight(1f)) {
                    Text("管理旧内容")
                }
                OutlinedButton(onClick = viewModel::openLicenseSettings, modifier = Modifier.weight(1f)) {
                    Text("激活 Pro")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = viewModel::exportMemories, modifier = Modifier.weight(1f)) {
                    Text("导出备份")
                }
                OutlinedButton(onClick = viewModel::dismissLicenseLimitNotice, modifier = Modifier.weight(1f)) {
                    Text("关闭")
                }
            }
        }
    }
}

@Composable
private fun HomeGoalChooserPanel(viewModel: MainViewModel) {
    SectionTitle("选择目标")
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "先选你现在要完成的事。关键内容由你确认后保存为记忆，之后可以继续调用或导出。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                onClick = viewModel::startLearningDomainGoal,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("开始学习")
            }
            OutlinedButton(
                onClick = viewModel::startDiscussionCaptureGoal,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("记录一次讨论")
            }
            OutlinedButton(
                onClick = viewModel::startIdeaOrganizingGoal,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("整理一个想法")
            }
        }
    }
}

@Composable
private fun HomePrimaryActionsPanel(
    state: MainUiState,
    viewModel: MainViewModel,
    requestVoiceStart: () -> Unit
) {
    val guide = state.firstLoopGuide()
    SectionTitle("开始")
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("用已有蓝牙耳机或手机麦克风，把问答沉淀成可调用、可导出的记忆。")
            Text(
                "推荐下一步：${guide.stage.nextStepHint}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { viewModel.runFirstLoopPrimaryAction(guide.stage) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(guide.stage.primaryActionLabel)
                }
                OutlinedButton(
                    onClick = viewModel::continueLastSession,
                    enabled = guide.canContinueLast,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("继续上次")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        if (!state.audioDiagnostics.voiceSessionActive) {
                            requestVoiceStart()
                        } else {
                            viewModel.resumeVoiceListening()
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (state.audioDiagnostics.voiceSessionActive) "继续语音" else "开始语音学习")
                }
                OutlinedButton(onClick = viewModel::startNewLearningSession, modifier = Modifier.weight(1f)) {
                    Text("新学习")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = viewModel::generateStudyNote, modifier = Modifier.weight(1f)) {
                    Text("整理笔记")
                }
                OutlinedButton(onClick = { viewModel.selectTab(AppTab.Library) }, modifier = Modifier.weight(1f)) {
                    Text("记忆库")
                }
            }
            val route = when {
                state.audioDiagnostics.voiceSessionActive && state.audioDiagnostics.bluetoothAvailable ->
                    "当前可用蓝牙耳机说话"
                state.audioDiagnostics.voiceSessionActive ->
                    "当前用手机麦克风说话"
                state.audioDiagnostics.bluetoothAvailable ->
                    "已发现蓝牙耳机，启动语音后可用"
                else ->
                    "未发现蓝牙通话麦克风，可先用手机麦克风"
            }
            Text(route, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun FirstLearningLoopPanel(state: MainUiState, viewModel: MainViewModel) {
    val guide = state.firstLoopGuide()
    val activeStep = guide.stage.stepNumber

    SectionTitle("10 分钟首个记忆")
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("先完成一轮学习：问几轮、确认记忆、从记忆继续或导出。")
            InlineMetricRow(
                items = listOf(
                    "进度" to "${guide.completedSteps}/${guide.totalSteps}",
                    "当前" to guide.stage.title,
                    "保存位置" to guide.saveLocation
                )
            )
            FirstLoopStage.entries.forEach { stage ->
                FirstLoopStepRow(
                    index = stage.stepNumber,
                    title = stage.title,
                    detail = stage.detail,
                    done = stage.stepNumber < activeStep,
                    active = stage == guide.stage
                )
            }
            Text(
                "当前目标：${guide.stage.acceptanceText}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { viewModel.runFirstLoopPrimaryAction(guide.stage) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(guide.stage.primaryActionLabel)
                }
                OutlinedButton(
                    onClick = viewModel::continueLastSession,
                    enabled = guide.canContinueLast,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("继续上次")
                }
            }
            if (guide.stage == FirstLoopStage.Reuse) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = viewModel::openArtifactLibrary, modifier = Modifier.weight(1f)) {
                        Text("打开成果")
                    }
                    OutlinedButton(onClick = viewModel::exportLatestArtifactForActiveDomain, modifier = Modifier.weight(1f)) {
                        Text("导出最近成果")
                    }
                }
            }
        }
    }
}

@Composable
private fun FirstLoopStepRow(
    index: Int,
    title: String,
    detail: String,
    done: Boolean,
    active: Boolean
) {
    val stateLabel = when {
        done -> "完成"
        active -> "当前"
        else -> "待做"
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("$index. $title", fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(stateLabel, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun WorkspaceOverviewPanel(state: MainUiState, viewModel: MainViewModel) {
    val activeMemory = state.allMemories.firstOrNull { it.id == state.activeMemoryId }

    SectionTitle("记忆工作区")
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(activeMemory?.title ?: "从一条记忆或一个问题开始", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text("本地优先", style = MaterialTheme.typography.labelMedium)
            }
            activeMemory?.summary?.takeIf { it.isNotBlank() }?.let { Text("当前记忆：$it") }
            InlineMetricRow(
                items = listOf(
                    "全部记忆" to "${state.allMemories.size}",
                    "当前背景" to "${state.selectedContextMemoryIds.size}",
                    "会话" to "${state.sessionCount}",
                    "导出选择" to "${state.selectedExportMemoryIds.size}"
                )
            )
            Text(
                homeNextStepHint(state),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = viewModel::continueLastSession, modifier = Modifier.weight(1f)) {
                    Text("继续上次")
                }
                OutlinedButton(onClick = { viewModel.selectTab(AppTab.Library) }, modifier = Modifier.weight(1f)) {
                    Text("打开记忆库")
                }
            }
        }
    }
}

private fun homeNextStepHint(state: MainUiState): String {
    return state.firstLoopGuide().stage.nextStepHint
}

@Composable
private fun SetupChecklist(
    state: MainUiState,
    viewModel: MainViewModel,
    requestVoiceStart: () -> Unit
) {
    SectionTitle("首次使用检查")
    val micReady = state.audioDiagnostics.permissions
        .firstOrNull { it.label.contains("RECORD_AUDIO") }
        ?.granted == true
    val llmReady = !state.mockMode && state.providerConfigErrors.none { it.field.startsWith("LLM") }
    val searchReady = state.providerSettings.webSearchEnabled &&
        state.providerConfigErrors.none { it.field.startsWith("WEB_SEARCH") }
    val checks = listOf(
        Triple("麦克风权限", micReady, if (micReady) "已授权" else "需要授权后才能听你说话"),
        Triple("蓝牙耳机", state.audioDiagnostics.bluetoothAvailable, if (state.audioDiagnostics.bluetoothAvailable) "发现蓝牙通信设备" else "未发现蓝牙通信设备"),
        Triple("语音会话", state.audioDiagnostics.voiceSessionActive, if (state.audioDiagnostics.voiceSessionActive) "后台语音服务运行中" else "尚未启动"),
        Triple("本地 STT", state.providerSettings.usesLocalStt(), "SenseVoice"),
        Triple("TTS 路线", !state.providerSettings.usesPrototypePiperTts(), state.providerSettings.ttsProviderLabel()),
        Triple("LLM API", llmReady, if (llmReady) "真实 LLM 已配置" else "仍在模拟或配置不完整"),
        Triple("联网搜索", searchReady, if (searchReady) "搜索会临时注入本轮提示" else "未开启或配置不完整"),
        Triple("本地记忆", true, "${state.activeMemoryCount} 条长期记忆")
    )
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            checks.forEach { (title, ok, detail) ->
                DiagnosticLine(if (ok) "通过：$title" else "待处理：$title", detail)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = requestVoiceStart, enabled = !state.audioDiagnostics.voiceSessionActive) {
                    Text("启动语音")
                }
                OutlinedButton(onClick = { viewModel.selectTab(AppTab.Settings) }) {
                    Text("检查设置")
                }
            }
        }
    }
}

@Composable
private fun HomeVoiceSessionCard(state: MainUiState, viewModel: MainViewModel) {
    SectionTitle("语音会话")
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(voiceStageLabel(state), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(homeVoiceRouteLabel(state), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            state.lastVoiceTranscript?.let {
                Text("最近听到：$it", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = viewModel::loadLastTranscriptForCorrection, modifier = Modifier.fillMaxWidth()) {
                    Text("纠正这句话")
                }
            }
            state.lastVoiceReply?.takeIf { it.isNotBlank() }?.let {
                Text("最近文字回复：$it", style = MaterialTheme.typography.bodySmall)
            }
            state.lastVoiceTtsError?.takeIf { it.isNotBlank() }?.let {
                Text(
                    "朗读失败：$it",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            if (state.voiceCorrectionInput.isNotBlank()) {
                OutlinedTextField(
                    value = state.voiceCorrectionInput,
                    onValueChange = viewModel::updateVoiceCorrectionInput,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("纠正后的文本") },
                    minLines = 2
                )
                Button(
                    onClick = viewModel::sendVoiceCorrection,
                    enabled = !state.sending,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("重新发送")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        when {
                            state.voiceProcessing -> viewModel.interruptVoiceReply()
                            state.voiceListeningPaused || !state.continuousVoiceActive -> viewModel.resumeVoiceListening()
                            else -> viewModel.pauseVoiceListening()
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        when {
                            state.voiceProcessing -> "打断回复"
                            state.voiceListeningPaused || !state.continuousVoiceActive -> "继续听"
                            else -> "暂停听"
                        }
                    )
                }
                OutlinedButton(onClick = viewModel::stopVoiceSession, modifier = Modifier.weight(1f)) {
                    Text("结束会话")
                }
            }
        }
    }
}

private fun homeVoiceRouteLabel(state: MainUiState): String {
    val route = state.audioDiagnostics.activeRoute
    return when {
        route.contains("Bluetooth", ignoreCase = true) || route.contains("蓝牙") -> "当前输入：蓝牙耳机"
        state.audioDiagnostics.voiceSessionActive -> "当前输入：手机麦克风或系统通信设备"
        else -> "语音会话未启动"
    }
}

private fun voiceStageLabel(state: MainUiState): String =
    when {
        state.voiceProcessing && state.status.contains("朗读") -> "正在朗读，可打断"
        state.voiceProcessing && state.status.contains("搜索") -> "正在联网搜索"
        state.voiceProcessing && state.status.contains("生成") -> "正在思考"
        state.voiceProcessing -> "正在处理"
        state.audioDiagnostics.recorderState == "Recording" -> "正在听"
        state.voiceListeningPaused -> "已暂停"
        state.audioDiagnostics.voiceSessionActive -> "待命，可继续听"
        else -> "未启动"
    }

@Composable
private fun EvidencePanel(state: MainUiState) {
    SectionTitle("本轮依据")
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.lastContextExplanations.isNotEmpty()) {
                Text("为什么使用这些记忆", fontWeight = FontWeight.SemiBold)
                state.lastContextExplanations.take(6).forEach {
                    Text(it, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (state.lastInjectedMemorySnippets.isNotEmpty()) {
                Text("已进入回答背景的记忆", fontWeight = FontWeight.SemiBold)
                state.lastInjectedMemorySnippets.take(4).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
            if (state.lastWebSearchSnippets.isNotEmpty()) {
                Text("联网搜索来源，本轮临时使用，不会自动保存为记忆", fontWeight = FontWeight.SemiBold)
                state.lastWebSearchSnippets.take(4).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

@Composable
private fun ErrorRecoveryPanel(state: MainUiState, viewModel: MainViewModel) {
    SectionTitle("错误恢复")
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            state.audioDiagnostics.lastAudioError?.let {
                Text("音频问题：$it")
                Text("建议：确认蓝牙耳机已连接，重新选择蓝牙通信设备，或先切到手机麦克风测试。")
            }
            state.providerConfigErrors.take(4).forEach { error ->
                Text("${error.field}: ${error.message}")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = viewModel::refreshAudioDiagnostics, modifier = Modifier.weight(1f)) {
                    Text("刷新诊断")
                }
                OutlinedButton(onClick = { viewModel.selectTab(AppTab.Settings) }, modifier = Modifier.weight(1f)) {
                    Text("打开设置")
                }
            }
        }
    }
}

@Composable
private fun PendingMemorySaveCard(preview: MemorySavePreview, viewModel: MainViewModel) {
    SectionTitle("待确认记忆")
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (preview.willMerge) "准备更新已有记忆" else "准备保存为新记忆", fontWeight = FontWeight.SemiBold)
            preview.targetMemoryTitle?.takeIf { it.isNotBlank() }?.let {
                Text("将更新：$it", style = MaterialTheme.typography.bodySmall)
            }
            Text(preview.title, style = MaterialTheme.typography.titleMedium)
            if (preview.summary.isNotBlank()) Text(preview.summary)
            Text(preview.content)
            if (preview.keywords.isNotBlank()) Text("关键词：${preview.keywords}", style = MaterialTheme.typography.bodySmall)
            if (preview.topics.isNotBlank()) Text("主题：${preview.topics}", style = MaterialTheme.typography.bodySmall)
            if (preview.entities.isNotBlank()) Text("实体：${preview.entities}", style = MaterialTheme.typography.bodySmall)
            if (preview.mergeReason.isNotBlank()) Text("保存规则：${preview.mergeReason}", style = MaterialTheme.typography.bodySmall)
            Text(preview.futureUse, style = MaterialTheme.typography.bodySmall)
            Text(
                "来源 turn：${preview.sourceTurnIds.joinToString(",") { it.take(8) }}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = viewModel::confirmPendingMemorySave, modifier = Modifier.weight(1f)) {
                    Text("确认保存")
                }
                OutlinedButton(onClick = viewModel::editPendingMemorySave, modifier = Modifier.weight(1f)) {
                    Text("修改")
                }
                OutlinedButton(onClick = viewModel::cancelPendingMemorySave, modifier = Modifier.weight(1f)) {
                    Text("取消")
                }
            }
        }
    }
}

@Composable
private fun VoiceSessionPanel(
    state: MainUiState,
    viewModel: MainViewModel,
    requestVoiceStart: () -> Unit
) {
    SectionTitle("语音会话")
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Button(
            onClick = {
                when {
                    state.voiceProcessing -> viewModel.interruptVoiceReply()
                    !state.audioDiagnostics.voiceSessionActive -> requestVoiceStart()
                    state.voiceListeningPaused || !state.continuousVoiceActive -> viewModel.resumeVoiceListening()
                    else -> viewModel.pauseVoiceListening()
                }
            },
            modifier = Modifier.weight(1f)
        ) {
            Text(voicePrimaryButtonLabel(state))
        }
        OutlinedButton(
            onClick = viewModel::stopVoiceSession,
            enabled = state.audioDiagnostics.voiceSessionActive,
            modifier = Modifier.weight(1f)
        ) {
            Text("结束会话")
        }
    }
    Spacer(Modifier.height(8.dp))
    if (state.mockMode && !state.providerSettings.usesLocalStt()) {
        Text(
            text = "当前为模拟 STT：会验证耳机录音，但不会识别你真实说的内容。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    val routeLabel = if (state.audioDiagnostics.voiceSessionActive) "当前路由" else "启动后路由"
    Text("$routeLabel：${state.audioDiagnostics.activeRoute}")
    Text("录音：${state.audioDiagnostics.recorderState} · TTS：${state.audioDiagnostics.ttsState}")
    state.lastVoiceCaptureSummary?.let { Text("上次录音：$it") }
    state.lastVoiceTranscript?.let { Text("最近转写：$it") }
    state.audioDiagnostics.ttsWarning?.let { Text("TTS 提示：$it") }
    Text("音频错误：${state.audioDiagnostics.lastAudioError ?: "无"}")
    Spacer(Modifier.height(8.dp))
    AudioDeviceSelector(
        devices = state.audioDiagnostics.availableDevices,
        selectedDeviceId = state.audioDiagnostics.selectedDeviceId,
        voiceSessionActive = state.audioDiagnostics.voiceSessionActive,
        onSelect = viewModel::selectAudioDevice,
        onSelectBluetooth = viewModel::selectBluetoothAudioDevice,
        onSelectPhone = viewModel::selectPhoneAudioDevice
    )
}

private fun voicePrimaryButtonLabel(state: MainUiState): String =
    when {
        state.voiceProcessing -> "打断回复"
        !state.audioDiagnostics.voiceSessionActive -> "开始语音会话"
        state.voiceListeningPaused || !state.continuousVoiceActive -> "继续听"
        state.audioDiagnostics.recorderState == "Recording" -> "正在听，点一下暂停"
        else -> "开始听"
    }

@Composable
private fun AudioDeviceSelector(
    devices: List<AudioDeviceDescriptor>,
    selectedDeviceId: Int?,
    voiceSessionActive: Boolean,
    onSelect: (Int?) -> Unit,
    onSelectBluetooth: () -> Unit,
    onSelectPhone: () -> Unit
) {
    SectionTitle("音频设备选择")
    if (devices.isEmpty()) {
        Text("暂无可用通信设备，或缺少蓝牙连接权限。")
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onSelectBluetooth,
                enabled = devices.any { it.isBluetoothCommunication },
                modifier = Modifier.weight(1f)
            ) {
                Text("切到蓝牙")
            }
            OutlinedButton(
                onClick = onSelectPhone,
                modifier = Modifier.weight(1f)
            ) {
                Text("用手机")
            }
        }
        Spacer(Modifier.height(8.dp))
        devices.forEach { device ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(device.displayLabel, fontWeight = FontWeight.SemiBold)
                    Text(if (device.isBluetoothCommunication) "蓝牙通信设备" else "系统通信设备")
                }
                OutlinedButton(onClick = { onSelect(device.id) }) {
                    Text(
                        when {
                            selectedDeviceId != device.id -> "选择"
                            voiceSessionActive -> "使用中"
                            else -> "已预选"
                        }
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun ConversationScreen(state: MainUiState, viewModel: MainViewModel) {
    val voicePhase = when {
        state.continuousVoiceActive && state.voiceProcessing -> com.aiearbudmemory.ui.components.VoicePhase.Processing
        state.continuousVoiceActive -> com.aiearbudmemory.ui.components.VoicePhase.Recording
        state.lastVoiceReply != null -> com.aiearbudmemory.ui.components.VoicePhase.Replying
        else -> com.aiearbudmemory.ui.components.VoicePhase.Idle
    }
    var showGuide by rememberSaveable { mutableStateOf(state.turns.isEmpty() && state.sessionCount == 0) }
    var showSessionDetails by rememberSaveable { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 8.dp)
        ) {
            if (showGuide) {
                item { com.aiearbudmemory.ui.components.FirstTimeGuide(onDismiss = { showGuide = false }) }
            }
            if (state.continuousVoiceActive || state.voiceProcessing) {
                item { com.aiearbudmemory.ui.components.VoiceStateIndicator(phase = voicePhase) }
            }

            item {
                SessionDetailsToggle(
                    expanded = showSessionDetails,
                    onToggle = { showSessionDetails = !showSessionDetails },
                    state = state,
                    viewModel = viewModel
                )
            }

            if (state.turns.isEmpty()) {
                item { EmptyConversationCard(state, viewModel) }
            }
            items(state.turns, key = { it.id }) { turn ->
                TurnRow(turn)
            }

            if (state.pendingMemoryRecallCandidates.isNotEmpty()) {
                item { MemoryRecallCandidatesPanel(state, viewModel) }
            }
            state.pendingMemorySave?.let { preview ->
                item { PendingMemorySaveCard(preview, viewModel) }
            }
            if (state.pendingMemorySaveTargetCandidates.isNotEmpty()) {
                item { PendingMemorySaveTargetPanel(state, viewModel) }
            }
            if (state.lastContextExplanations.isNotEmpty() || state.lastInjectedMemorySnippets.isNotEmpty() || state.lastWebSearchSnippets.isNotEmpty()) {
                item { EvidencePanel(state) }
            }
        }

        // Input — pinned below LazyColumn, no overlap
        ConversationInputPanel(state, viewModel)
    }
}

@Composable
private fun SessionDetailsToggle(
    expanded: Boolean,
    onToggle: () -> Unit,
    state: MainUiState,
    viewModel: MainViewModel
) {
    Card(
        onClick = onToggle,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (expanded) "▼ 会话详情" else "▶ 会话详情",
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "${state.turns.size} 条对话 · ${state.selectedContextMemoryIds.size} 条记忆背景",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    if (expanded) {
        ConversationSessionPanel(state, viewModel)
        MemoryContextPanel(state, viewModel)
        MemoryRecallCandidatesPanel(state, viewModel)
        ConversationWorkflowPanel(state, viewModel)
    }
}

@Composable
private fun MemoryContextPanel(state: MainUiState, viewModel: MainViewModel) {
    val contextMemories = state.selectedContextMemoryIds
        .mapNotNull { id -> state.allMemories.firstOrNull { it.id == id } }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("当前背景：${contextMemories.size} 条记忆", fontWeight = FontWeight.SemiBold)
                    Text(
                        if (contextMemories.isEmpty()) {
                            "默认只使用当前会话。你可以从记忆库选择，或说“调用关于 X 的记忆”。"
                        } else {
                            contextMemories.joinToString(" / ") { it.title.take(18) }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(
                    onClick = viewModel::clearMemoryContext,
                    enabled = contextMemories.isNotEmpty()
                ) {
                    Text("清空")
                }
            }
        }
    }
}

@Composable
private fun MemoryRecallCandidatesPanel(state: MainUiState, viewModel: MainViewModel) {
    if (state.pendingMemoryRecallCandidates.isEmpty()) return
    SectionTitle("待确认记忆候选")
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("搜索：${state.pendingMemoryRecallQuery.orEmpty()}", style = MaterialTheme.typography.bodySmall)
            state.pendingMemoryRecallCandidates.forEachIndexed { index, memory ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${index + 1}. ${memory.title}", fontWeight = FontWeight.SemiBold)
                        Text(memory.summary.ifBlank { memory.content.take(80) }, style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedButton(onClick = { viewModel.useRecallCandidate(memory) }) {
                        Text("使用")
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = viewModel::useAllRecallCandidates, modifier = Modifier.weight(1f)) {
                    Text("全部使用")
                }
                OutlinedButton(onClick = viewModel::clearMemoryContext, modifier = Modifier.weight(1f)) {
                    Text("取消")
                }
            }
        }
    }
}

@Composable
private fun PendingMemorySaveTargetPanel(state: MainUiState, viewModel: MainViewModel) {
    if (state.pendingMemorySaveTargetCandidates.isEmpty()) return
    SectionTitle("选择保存位置")
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("当前有多条背景记忆，请选择要补充哪一条，或保存为新记忆。")
            state.pendingMemorySaveTargetCandidates.forEachIndexed { index, memory ->
                OutlinedButton(
                    onClick = { viewModel.choosePendingMemorySaveTarget(memory) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("${index + 1}. 补充到：${memory.title}")
                }
            }
            Button(onClick = viewModel::keepPendingMemorySaveAsNew, modifier = Modifier.fillMaxWidth()) {
                Text("保存为新记忆")
            }
        }
    }
}

@Composable
private fun ConversationSessionPanel(
    state: MainUiState,
    viewModel: MainViewModel
) {
    val userTurns = state.turns.count { it.role == "user" }
    val assistantTurns = state.turns.count { it.role != "user" }
    val activeMemory = state.allMemories.firstOrNull { it.id == state.activeMemoryId }
    val latestSummary = state.sessionSummaries.firstOrNull { it.domainId == state.activeDomainId }

    SectionTitle("当前记忆会话")
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(activeMemory?.title ?: "普通对话", fontWeight = FontWeight.SemiBold)
                    Text(conversationSessionHint(state), style = MaterialTheme.typography.bodySmall)
                }
                Text("${userTurns}/${assistantTurns}", style = MaterialTheme.typography.labelMedium)
            }
            activeMemory?.summary?.takeIf { it.isNotBlank() }?.let {
                Text("当前记忆：$it", style = MaterialTheme.typography.bodySmall)
            }
            InlineMetricRow(
                items = listOf(
                    "本轮问题" to "$userTurns",
                    "本轮回复" to "$assistantTurns",
                    "背景记忆" to "${state.selectedContextMemoryIds.size}",
                    "摘要" to if (latestSummary == null) "0" else "1"
                )
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = viewModel::startNewLearningSession, modifier = Modifier.weight(1f)) {
                    Text("新学习")
                }
                OutlinedButton(onClick = viewModel::continueLastSession, modifier = Modifier.weight(1f)) {
                    Text("继续上次")
                }
            }
        }
    }
}

private fun conversationSessionHint(state: MainUiState): String =
    when {
        state.sending -> "正在发送并生成回复"
        state.turns.isEmpty() -> "还没有开始，本轮会保存完整问答。"
        state.pendingMemorySave != null -> "有一条待确认记忆，确认后才会进入长期记忆。"
        state.lastInjectedMemorySnippets.isNotEmpty() || state.lastWebSearchSnippets.isNotEmpty() ->
            "本轮回答已经调用过资料，可在下方查看依据。"
        else -> "Session 是原始过程，长期记忆和成果需要你主动生成。"
    }

@Composable
private fun ConversationWorkflowPanel(state: MainUiState, viewModel: MainViewModel) {
    SectionTitle("沉淀与产出")
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("这些操作会把本轮问答转成可继续、可调用或可导出的资产。")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = viewModel::summarizeCurrentSession, modifier = Modifier.weight(1f)) {
                    Text("总结本轮")
                }
                OutlinedButton(
                    onClick = viewModel::requestMemorySaveFromConversation,
                    enabled = state.turns.isNotEmpty() && !state.sending,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("记住这个")
                }
            }
            ArtifactTemplateSelector(state, viewModel)
        }
    }
}

@Composable
private fun ArtifactTemplateSelector(
    state: MainUiState,
    viewModel: MainViewModel,
    compact: Boolean = false
) {
    val selected = ArtifactTemplateCatalog.find(state.selectedArtifactTemplateType)
    Text("产出模板", fontWeight = FontWeight.SemiBold)
    if (!compact) {
        Text(selected.description, style = MaterialTheme.typography.bodySmall)
        Text("用途：${selected.outputValue}", style = MaterialTheme.typography.labelSmall)
    } else {
        Text("${selected.label} · ${selected.outputValue}", style = MaterialTheme.typography.labelSmall)
    }
    ArtifactTemplateCatalog.presets.chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { preset ->
                val isSelected = preset.type == selected.type
                if (isSelected) {
                    Button(
                        onClick = { viewModel.selectArtifactTemplate(preset.type) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(preset.shortLabel)
                    }
                } else {
                    OutlinedButton(
                        onClick = { viewModel.selectArtifactTemplate(preset.type) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(preset.shortLabel)
                    }
                }
            }
            if (row.size == 1) {
                Spacer(Modifier.weight(1f))
            }
        }
    }
    Text("输出参数", fontWeight = FontWeight.SemiBold)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ArtifactOptionButton(
            label = "简洁",
            selected = state.artifactDepth == ArtifactGenerationOptions.DEPTH_BRIEF,
            onClick = { viewModel.selectArtifactDepth(ArtifactGenerationOptions.DEPTH_BRIEF) },
            modifier = Modifier.weight(1f)
        )
        ArtifactOptionButton(
            label = "标准",
            selected = state.artifactDepth == ArtifactGenerationOptions.DEPTH_STANDARD,
            onClick = { viewModel.selectArtifactDepth(ArtifactGenerationOptions.DEPTH_STANDARD) },
            modifier = Modifier.weight(1f)
        )
        ArtifactOptionButton(
            label = "详细",
            selected = state.artifactDepth == ArtifactGenerationOptions.DEPTH_DETAILED,
            onClick = { viewModel.selectArtifactDepth(ArtifactGenerationOptions.DEPTH_DETAILED) },
            modifier = Modifier.weight(1f)
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ArtifactOptionButton(
            label = "学习",
            selected = state.artifactPurpose == ArtifactGenerationOptions.PURPOSE_LEARNING,
            onClick = { viewModel.selectArtifactPurpose(ArtifactGenerationOptions.PURPOSE_LEARNING) },
            modifier = Modifier.weight(1f)
        )
        ArtifactOptionButton(
            label = "研究",
            selected = state.artifactPurpose == ArtifactGenerationOptions.PURPOSE_RESEARCH,
            onClick = { viewModel.selectArtifactPurpose(ArtifactGenerationOptions.PURPOSE_RESEARCH) },
            modifier = Modifier.weight(1f)
        )
        ArtifactOptionButton(
            label = "产出",
            selected = state.artifactPurpose == ArtifactGenerationOptions.PURPOSE_OUTPUT,
            onClick = { viewModel.selectArtifactPurpose(ArtifactGenerationOptions.PURPOSE_OUTPUT) },
            modifier = Modifier.weight(1f)
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("反方观点 / 风险", style = MaterialTheme.typography.bodySmall)
        Switch(
            checked = state.artifactIncludeContrarian,
            onCheckedChange = viewModel::updateArtifactIncludeContrarian
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("下一步行动", style = MaterialTheme.typography.bodySmall)
        Switch(
            checked = state.artifactIncludeActions,
            onCheckedChange = viewModel::updateArtifactIncludeActions
        )
    }
    Button(onClick = viewModel::generateSelectedArtifactTemplate, modifier = Modifier.fillMaxWidth()) {
        Text("生成${selected.label}")
    }
}

@Composable
private fun ArtifactOptionButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (selected) {
        Button(onClick = onClick, modifier = modifier) {
            Text(label)
        }
    } else {
        OutlinedButton(onClick = onClick, modifier = modifier) {
            Text(label)
        }
    }
}

@Composable
private fun EmptyConversationCard(state: MainUiState, viewModel: MainViewModel) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("从一个好问题开始", fontWeight = FontWeight.SemiBold)
            Text("可以先让 AI 搭框架，再沿着问题树往下钻。")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        viewModel.fillConversationPrompt(
                            "我想系统学习${activeDomainNameForPrompt(state)}，请先给我一个入门框架、关键概念和三个最值得继续深挖的问题。"
                        )
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("入门框架")
                }
                OutlinedButton(
                    onClick = {
                        viewModel.fillConversationPrompt(
                            "围绕${activeDomainNameForPrompt(state)}，请帮我列一棵从表层到本质的问题树。"
                        )
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("问题树")
                }
            }
        }
    }
}

private fun activeDomainNameForPrompt(state: MainUiState): String =
    state.allMemories.firstOrNull { it.id == state.activeMemoryId }?.title
        ?: state.domains.firstOrNull { it.id == state.activeDomainId }?.name?.takeIf { it.isNotBlank() }
        ?: "这个主题"

@Composable
private fun CommercialEntitlementPanel(state: MainUiState, viewModel: MainViewModel) {
    val memoryCount = state.allMemories.size
    val isPro = state.licenseState.isPro

    SectionTitle("授权与后续云服务")
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(state.licenseState.displayName(), fontWeight = FontWeight.SemiBold)
                    Text(
                        "当前本地 BYO API 版本不限制记忆、会话和本地导出；未来收费主要用于云同步、多设备、搜索聚合和自动化。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text("本地可用", style = MaterialTheme.typography.labelMedium)
            }

            InlineMetricRow(
                items = listOf(
                    "记忆" to "$memoryCount",
                    "会话" to "${state.sessionCount}",
                    "本地导出" to "不限"
                )
            )

            if (isPro) {
                state.licenseState.activatedAt?.let {
                    Text("激活时间：$it", style = MaterialTheme.typography.labelSmall)
                }
                state.licenseState.activationFingerprint.takeIf { it.isNotBlank() }?.let {
                    Text("本地授权指纹：$it", style = MaterialTheme.typography.labelSmall)
                }
                EntitlementText("已激活", "保留授权状态；本地核心功能不依赖订阅。")
                EntitlementText("未来 Plus", "云同步、多设备、模板库、搜索聚合、自动周报和自动化工作流。")
                OutlinedButton(onClick = viewModel::resetLicenseToFree, modifier = Modifier.fillMaxWidth()) {
                    Text("切回 Free 测试")
                }
            } else {
                EntitlementText("本地使用", "当前不限制本地记忆、会话和导出。")
                EntitlementText("未来收费", "云同步、多设备、模板库、搜索聚合、自动周报和自动化工作流。")
                Text(
                    "已有本地数据不会因为未订阅而被锁住。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                SettingsTextField(
                    label = "Beta 授权码或签名授权文本",
                    value = state.licenseActivationInput,
                    onValueChange = viewModel::updateLicenseActivationInput,
                    minLines = 2,
                    singleLine = false
                )
                Text(
                    "Beta 码只用于本地测试；签名授权通过后会显示为 Pro 签名授权，可作为正式授权来源继续验证商业发布流程。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = viewModel::activateProLicense,
                    enabled = state.licenseActivationInput.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("激活 Pro")
                }
            }

            CommercialValidationPanel(state, viewModel)
        }
    }
}

@Composable
private fun CommercialValidationPanel(state: MainUiState, viewModel: MainViewModel) {
    val report = state.commercialValidationReport()
    Text("商业验证", fontWeight = FontWeight.SemiBold)
    InlineMetricRow(
        items = listOf(
            "Pro 信号" to "${report.proSignalCount}",
            "Plus 兴趣" to "${report.plusInterestCount}",
            "最近" to (report.latestProSignal?.label ?: "未记录")
        )
    )
    Text(
        report.recommendation,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { viewModel.recordCommercialSignal(COMMERCIAL_SIGNAL_PRO_BUY_ONCE) },
                modifier = Modifier.weight(1f)
            ) {
                Text("愿意买断")
            }
            OutlinedButton(
                onClick = { viewModel.recordCommercialSignal(COMMERCIAL_SIGNAL_PRO_MAYBE_LATER) },
                modifier = Modifier.weight(1f)
            ) {
                Text("再试试")
            }
        }
        OutlinedButton(
            onClick = { viewModel.recordCommercialSignal(COMMERCIAL_SIGNAL_PRO_NOT_ENOUGH_VALUE) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("当前价值还不够")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { viewModel.recordCommercialSignal(COMMERCIAL_SIGNAL_PLUS_CLOUD_SYNC) },
                modifier = Modifier.weight(1f)
            ) {
                Text("需要云同步")
            }
            OutlinedButton(
                onClick = { viewModel.recordCommercialSignal(COMMERCIAL_SIGNAL_PLUS_TEMPLATES) },
                modifier = Modifier.weight(1f)
            ) {
                Text("需要模板复盘")
            }
        }
    }
}

@Composable
private fun BetaReadinessPanel(state: MainUiState, viewModel: MainViewModel) {
    val llmReady = state.providerSettings.mockMode || state.providerConfigErrors.none { it.field.startsWith("LLM") }
    val hasLearningAssets = state.sessionSummaries.isNotEmpty() || state.allMemories.isNotEmpty() || state.outputArtifacts.isNotEmpty()
    val ttsBlocked = state.providerSettings.usesPrototypePiperTts()
    val providerGuide = state.providerVerificationGuide()
    val releaseReport = state.releaseReadinessReport()

    SectionTitle("Beta 发布边界")
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("当前目标", fontWeight = FontWeight.SemiBold)
            Text(
                "先发给测试用户验证“领域学习 -> 总结 -> 记忆确认 -> 生成成果 -> 导出/继续”的闭环；不要把当前版本当作正式商业发布包。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            InlineMetricRow(
                items = listOf(
                    "授权" to state.licenseState.displayName(),
                    "模式" to if (state.providerSettings.mockMode) "试用/本地" else "自带 API",
                    "学习资产" to if (hasLearningAssets) "已有" else "待创建",
                    "TTS" to if (ttsBlocked) "发布阻塞" else "系统 TTS"
                )
            )

            Text("发布硬化检查", fontWeight = FontWeight.SemiBold)
            InlineMetricRow(
                items = listOf(
                    "Beta" to if (releaseReport.betaReady) "可测" else "待完成",
                    "商业发布" to if (releaseReport.commercialReady) "可发布" else "阻塞",
                    "状态" to releaseReport.headline
                )
            )
            releaseReport.items.forEach { item ->
                ReleaseReadinessItemRow(item)
            }
            Text(
                releaseReport.nextAction,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
            Text("商店合规清单", fontWeight = FontWeight.SemiBold)
            InlineMetricRow(
                items = listOf(
                    "已覆盖" to "${releaseReport.storeComplianceReport.readyCount}/${releaseReport.storeComplianceReport.requiredCount}",
                    "缺口" to "${releaseReport.storeComplianceReport.blockingCount}"
                )
            )
            releaseReport.storeComplianceReport.items.forEach { item ->
                StoreComplianceItemRow(item)
            }

            BetaGateRow(
                title = "可发给测试用户",
                status = "可测",
                isBlocking = false,
                body = "本地领域、会话、摘要、记忆 preview、成果、导出、Free/Pro 限制、隐私说明和问题报告已经串成一条测试路径。"
            )
            BetaGateRow(
                title = "不能直接商业发布",
                status = "阻塞",
                isBlocking = true,
                body = if (ttsBlocked) {
                    "当前选择 Piper Xiao Ya 原型语音；生产支付/授权、防篡改、隐私法务审核、发布签名和密钥保护也还不是正式发行级。"
                } else {
                    "当前已切到 Android 系统 TTS，Piper 授权风险不在默认路径；但生产支付/授权、防篡改、隐私法务审核、发布签名和密钥保护仍不是正式发行级。"
                }
            )
            BetaGateRow(
                title = "模型与联网能力",
                status = if (providerGuide.readyForRealProviderTest || state.providerSettings.mockMode) "可测" else "待自测",
                isBlocking = !llmReady,
                body = if (state.providerSettings.mockMode) {
                    "当前处于试用模式，不调用外部 LLM，适合验证 UI、记忆、成果和导出流程。关闭试用模式后再验证 DeepSeek/OpenAI-compatible 配置。"
                } else {
                    "当前使用 BYO API。${providerGuide.llmStatus}；${providerGuide.searchStatus}。${providerGuide.nextAction}"
                }
            )
            BetaGateRow(
                title = "配置自测",
                status = if (providerGuide.readyForRealProviderTest) "已通过" else "未完成",
                isBlocking = false,
                body = "${providerGuide.llmStatus}；${providerGuide.searchStatus}。${providerGuide.nextAction}"
            )
            BetaGateRow(
                title = "收费边界",
                status = "可验证",
                isBlocking = false,
                body = "Free/Pro 只验证本地功能边界；Pro 不包含模型额度、云同步或硬件服务；Plus 订阅仍是后续路线，不影响本地核心数据。"
            )

            Text("建议测试脚本", fontWeight = FontWeight.SemiBold)
            BetaChecklistLine("1. 在首页选择一个目标入口，再创建真实领域。")
            BetaChecklistLine("2. 连续问答 3-5 轮，执行“总结本轮”“记住这个”“生成学习笔记/问题树”。")
            BetaChecklistLine("3. 在资料库找到成果，编辑并导出 Markdown。")
            BetaChecklistLine("4. 点“继续上次”，确认摘要、开放问题和相关记忆被注入。")
            BetaChecklistLine("5. 出现语音、蓝牙、LLM 或导出问题时，先导出问题报告。")

            BetaTestScriptPanel(state, viewModel)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = viewModel::startGuidedTextLearning, modifier = Modifier.weight(1f)) {
                    Text("开始测试")
                }
                OutlinedButton(onClick = viewModel::openArtifactLibrary, modifier = Modifier.weight(1f)) {
                    Text("查看成果")
                }
            }
            OutlinedButton(onClick = viewModel::exportProblemReport, modifier = Modifier.fillMaxWidth()) {
                Text("导出 Beta 问题报告")
            }
            state.problemReportExportResult?.let {
                Text("问题报告：$it", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun BetaGateRow(title: String, status: String, isBlocking: Boolean, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
            Text(
                status,
                color = if (isBlocking) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelMedium
            )
        }
        Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun BetaChecklistLine(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun BetaTestScriptPanel(state: MainUiState, viewModel: MainViewModel) {
    val report = state.betaTestScriptReport()
    Text("真实手机测试脚本", fontWeight = FontWeight.SemiBold)
    InlineMetricRow(
        items = listOf(
            "进度" to "${report.passedCount}/${report.steps.size}",
            "失败" to "${report.failedCount}",
            "状态" to report.summary
        )
    )
    report.nextStep?.let { step ->
        Text(
            "下一步：${step.title} - ${step.instruction}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
        )
    }
    report.steps.forEach { step ->
        BetaTestScriptStepRow(step, viewModel)
    }
}

@Composable
private fun BetaTestScriptStepRow(step: BetaScriptStep, viewModel: MainViewModel) {
    val color = when (step.status) {
        BetaScriptStepStatus.Passed -> MaterialTheme.colorScheme.primary
        BetaScriptStepStatus.Failed -> MaterialTheme.colorScheme.error
        BetaScriptStepStatus.Pending -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(step.title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
            Text(step.status.label, color = color, style = MaterialTheme.typography.labelMedium)
        }
        Text(step.instruction, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(step.evidence, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(
            onClick = { viewModel.runBetaScriptStep(step.id) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(step.actionLabel)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { viewModel.markBetaScriptStep(step.id, true) },
                modifier = Modifier.weight(1f)
            ) {
                Text("标记通过")
            }
            OutlinedButton(
                onClick = { viewModel.markBetaScriptStep(step.id, false) },
                modifier = Modifier.weight(1f)
            ) {
                Text("标记失败")
            }
        }
    }
}

@Composable
private fun ReleaseReadinessItemRow(item: ReleaseReadinessItem) {
    val color = when (item.status) {
        ReleaseReadinessStatus.Pass -> MaterialTheme.colorScheme.primary
        ReleaseReadinessStatus.Warn -> MaterialTheme.colorScheme.tertiary
        ReleaseReadinessStatus.Block -> MaterialTheme.colorScheme.error
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(item.title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
            Text(item.status.label, color = color, style = MaterialTheme.typography.labelMedium)
        }
        Text(
            item.detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun StoreComplianceItemRow(item: StoreComplianceItem) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(item.title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
            Text(item.status.label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        }
        Text(
            item.detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun BetaMetricsPanel(state: MainUiState, viewModel: MainViewModel) {
    val events = state.betaEvents
    val voiceCompleted = events.countByName("voice_round_completed")
    val voiceInterrupted = events.countByName("voice_reply_interrupted")
    val voiceIssues = events.countByNames("voice_round_failed", "voice_round_short_capture", "voice_turn_ignored")
    val artifactGenerated = events.countByName("artifact_generated")
    val artifactExported = events.countByName("artifact_exported")
    val goalSelections = events.countByName("home_goal_selected")
    val learningGoalSelections = events.countByMetadata("home_goal_selected", "goal=learning_domain")
    val discussionGoalSelections = events.countByMetadata("home_goal_selected", "goal=discussion_capture")
    val ideaGoalSelections = events.countByMetadata("home_goal_selected", "goal=idea_organizing")
    val domainBundleExported = events.countByName(DOMAIN_BUNDLE_EXPORTED_EVENT)
    val markdownFolderExported = events.countByName(DOMAIN_MARKDOWN_FOLDER_EXPORTED_EVENT)
    val markdownZipShared = events.countByName(DOMAIN_MARKDOWN_ZIP_SHARED_EVENT)
    val markdownZipSaved = events.countByName(DOMAIN_MARKDOWN_ZIP_DOCUMENT_SAVED_EVENT)
    val materialImported = events.countByName(MATERIAL_TEXT_IMPORTED_EVENT)
    val materialStudyPlans = events.countByName(MATERIAL_STUDY_PLAN_GENERATED_EVENT)
    val scriptPassed = events.countByName(BETA_SCRIPT_STEP_PASSED)
    val scriptFailed = events.countByName(BETA_SCRIPT_STEP_FAILED)
    val providerGuide = state.providerVerificationGuide()
    val loopStatus = when {
        state.outputArtifacts.any { it.domainId == state.activeDomainId && it.status == "exported" } -> "已导出"
        state.outputArtifacts.any { it.domainId == state.activeDomainId } -> "有成果"
        state.sessionSummaries.any { it.domainId == state.activeDomainId } -> "有摘要"
        events.any { it.name == "conversation_sent" || it.name == "voice_round_completed" } -> "学习中"
        else -> "未开始"
    }

    SectionTitle("Beta 测试指标")
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("这些指标只保存在本机，用来判断测试用户卡在创建领域、问答、总结、生成成果、导出或语音输入的哪一步。")
            InlineMetricRow(
                items = listOf(
                    "闭环" to loopStatus,
                    "首个成果" to state.firstOutputMinutesLabel(),
                    "生成" to "$artifactGenerated",
                    "成果导出" to "$artifactExported"
                )
            )
            InlineMetricRow(
                items = listOf(
                    "目标入口" to "$goalSelections",
                    "学领域" to "$learningGoalSelections",
                    "记讨论" to "$discussionGoalSelections",
                    "整想法" to "$ideaGoalSelections"
                )
            )
            InlineMetricRow(
                items = listOf(
                    "问答" to "${events.countByName("conversation_sent")}",
                    "继续" to "${events.countByName("continue_last_used")}",
                    "领域包" to "$domainBundleExported",
                    "Obsidian" to "$markdownFolderExported",
                    "ZIP" to "$markdownZipShared",
                    "保存ZIP" to "$markdownZipSaved",
                    "导入" to "$materialImported",
                    "资料摘要" to "$materialStudyPlans",
                )
            )
            InlineMetricRow(
                items = listOf(
                    "LLM 自测" to "${events.countByName("llm_self_test_passed")}/${events.countByName("llm_self_test_failed")}",
                    "搜索自测" to "${events.countByName("web_search_self_test_passed")}/${events.countByName("web_search_self_test_failed")}",
                    "语音成功" to "$voiceCompleted",
                    "语音打断" to "$voiceInterrupted",
                    "语音问题" to "$voiceIssues",
                    "脚本通过" to "$scriptPassed"
                )
            )
            InlineMetricRow(
                items = listOf(
                    "脚本失败" to "$scriptFailed"
                )
            )
            InlineMetricRow(
                items = listOf(
                    "LLM" to providerGuide.llmStatus,
                    "搜索" to providerGuide.searchStatus
                )
            )
            BetaMetricSignal(
                title = "当前解释",
                body = state.betaMetricInterpretation()
            )
            if (events.isNotEmpty()) {
                Text("最近事件", fontWeight = FontWeight.SemiBold)
                events.take(6).forEach { event ->
                    Text(
                        "${event.name} · ${event.createdAt}${event.metadata.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = viewModel::exportProblemReport, modifier = Modifier.weight(1f)) {
                    Text("导出问题报告")
                }
                OutlinedButton(onClick = viewModel::exportMemories, modifier = Modifier.weight(1f)) {
                    Text("导出本地数据")
                }
            }
        }
    }
}

@Composable
private fun BetaMetricSignal(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
        Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun List<BetaEventEntity>.countByName(name: String): Int =
    count { it.name == name }

private fun List<BetaEventEntity>.countByMetadata(name: String, metadataToken: String): Int =
    count { it.name == name && it.metadata.contains(metadataToken) }

private fun List<BetaEventEntity>.countByNames(vararg names: String): Int {
    val wanted = names.toSet()
    return count { it.name in wanted }
}

private fun MainUiState.firstOutputMinutesLabel(): String {
    val firstStart = betaEvents
        .filter { it.name in setOf("domain_created", "guided_text_learning_started", "new_session_started", "conversation_sent") }
        .minOfOrNull { it.createdAt }
    val firstArtifact = outputArtifacts
        .filter { it.domainId == activeDomainId }
        .minOfOrNull { it.createdAt }
    if (firstArtifact == null) return "未生成"
    if (firstStart == null || firstArtifact < firstStart) return "已有"
    val minutes = ((firstArtifact - firstStart) / 60_000L).coerceAtLeast(0L)
    return "${minutes} 分钟"
}

private fun MainUiState.betaMetricInterpretation(): String {
    val events = betaEvents
    val providerGuide = providerVerificationGuide()
    val hasConversation = events.any { it.name == "conversation_sent" || it.name == "voice_round_completed" }
    val hasSummary = sessionSummaries.any { it.domainId == activeDomainId }
    val hasArtifact = outputArtifacts.any { it.domainId == activeDomainId }
    val hasExport = outputArtifacts.any { it.domainId == activeDomainId && it.status == "exported" } ||
        events.any { it.name == "artifact_exported" }
    val voiceIssues = events.countByNames("voice_round_failed", "voice_round_short_capture", "voice_turn_ignored")
    val voiceCompleted = events.countByName("voice_round_completed")
    return when {
        !providerSettings.mockMode && !providerGuide.readyForRealProviderTest -> providerGuide.nextAction
        !hasConversation -> "还没有真实问答事件；先完成一轮文字或语音学习。"
        !hasSummary -> "已经开始问答，但还没有摘要；下一步测试“总结本轮”和“继续上次”。"
        !hasArtifact -> "已经有摘要，但还没有成果；下一步测试生成学习笔记或问题树。"
        !hasExport -> "已经有成果，但还没导出；下一步测试 Markdown 导出和外部复用。"
        voiceIssues > voiceCompleted -> "核心闭环已通，但语音问题多于成功回合；优先检查蓝牙路由、录音字节数和 STT。"
        else -> "当前领域已经跑通首轮闭环；下一步看 7 日后是否继续同一领域学习。"
    }
}

@Composable
private fun PrivacyDisclosurePanel(
    state: MainUiState,
    viewModel: MainViewModel,
    settings: ProviderSettings
) {
    SectionTitle("隐私与数据控制")
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("本地优先", fontWeight = FontWeight.SemiBold)
            Text(
                "会话、长期记忆、摘要、开放问题、成果、RAG 记录和本地索引默认保存在本机。Free/Pro 都不会因为未订阅而锁住本地数据。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            InlineMetricRow(
                items = listOf(
                    "会话" to "${state.sessionCount}",
                    "记忆" to "${state.allMemories.size}",
                    "摘要" to "${state.sessionSummaries.size}",
                    "成果" to "${state.outputArtifacts.size}"
                )
            )

            PrivacyDisclosureItem(
                title = "什么时候会离开设备",
                body = outboundDataDisclosure(settings)
            )
            PrivacyDisclosureItem(
                title = "API key 受保护存储",
                body = "Provider API key 不再写入普通 DataStore；新保存的 key 会进入本机 SecretStore，Android 设备上使用 Keystore 加密，诊断和本地导出仍只显示脱敏信息。"
            )
            PrivacyDisclosureItem(
                title = "不会自动写入长期记忆",
                body = "普通对话、网页搜索结果和模型回复不会自动进入长期记忆。只有你说“记住这个”并确认后，才会写入 Memory Card。"
            )
            PrivacyDisclosureItem(
                title = "联网搜索是临时上下文",
                body = if (settings.webSearchEnabled) {
                    "搜索开启时，只有查一下、搜索一下、最新等明确搜索意图会触发联网；结果默认只用于本轮回答。"
                } else {
                    "当前联网搜索关闭，普通回答不会主动搜索网页。"
                }
            )
            PrivacyDisclosureItem(
                title = "导出与诊断",
                body = "本地数据、诊断信息和问题报告导出都需要手动触发；报告文本会尽量隐藏 API key、token、Authorization 和 sk-... 形式的密钥。"
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = viewModel::exportMemories, modifier = Modifier.weight(1f)) {
                    Text("导出本地数据")
                }
                OutlinedButton(onClick = viewModel::shareLocalDataJsonBackup, modifier = Modifier.weight(1f)) {
                    Text("分享 JSON")
                }
            }
            OutlinedButton(onClick = viewModel::exportProblemReport, modifier = Modifier.fillMaxWidth()) {
                Text("问题报告")
            }
            state.memoryExportResult?.let { Text("本地数据：$it", style = MaterialTheme.typography.labelSmall) }
            state.problemReportExportResult?.let { Text("问题报告：$it", style = MaterialTheme.typography.labelSmall) }
            state.diagnosticsExportResult?.let { Text("诊断文件：$it", style = MaterialTheme.typography.labelSmall) }

            OutlinedButton(onClick = viewModel::deleteAllLocalData, modifier = Modifier.fillMaxWidth()) {
                Text(if (state.clearLocalDataArmed) "确认清空本地数据" else "清空本地数据")
            }
            if (state.clearLocalDataArmed) {
                Button(onClick = viewModel::cancelDeleteAllLocalData, modifier = Modifier.fillMaxWidth()) {
                    Text("取消清空")
                }
            }
            Text(
                "清空会删除会话、记忆、摘要、开放问题、成果、RAG 记录和本地 embedding 索引。Provider 设置和授权状态不作为学习资产导出。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun FeedbackSection() {
    val context = androidx.compose.ui.platform.LocalContext.current
    SectionTitle("反馈与支持")
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("问题、建议或想法？欢迎反馈，帮助改进产品。", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        val intent = android.content.Intent(android.content.Intent.ACTION_SENDTO).apply {
                            data = android.net.Uri.parse("mailto:aiearbudmemory@example.com")
                            putExtra(android.content.Intent.EXTRA_SUBJECT, "AiEarbudMemory 反馈")
                        }
                        context.startActivity(intent)
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("📧 邮件反馈") }
                OutlinedButton(
                    onClick = {
                        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                            data = android.net.Uri.parse("https://github.com/your-org/aiearbudmemory/issues")
                        }
                        context.startActivity(intent)
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("🐛 提交 Issue") }
            }
        }
    }
}

@Composable
private fun PrivacyDisclosureItem(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
        Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun outboundDataDisclosure(settings: ProviderSettings): String =
    when {
        settings.mockMode ->
            "当前处于试用模式，LLM 不调用外部 API。STT/Embedding 默认走本地路线；TTS 当前使用${settings.ttsProviderLabel()}。${settings.ttsReleaseWarning().orEmpty()}"
        else ->
            buildString {
                append("当前已关闭试用模式。LLM 可能接收你的问题、最近对话，以及你明确选中的记忆背景。")
                append(if (settings.usesLocalStt()) "STT 使用本地路线。" else "云端 STT 可能接收录音片段。")
                append(if (settings.usesLocalEmbedding()) "Embedding 使用本地路线。" else "云端 Embedding 可能接收被索引的记忆文本。")
                append("TTS 当前使用${settings.ttsProviderLabel()}，会接收助手回复文本。")
                settings.ttsReleaseWarning()?.let { append(it) }
                append("联网搜索开启时，搜索提供方会收到搜索词。")
            }
    }

@Composable
private fun UsageLimitRow(label: String, used: Int, limit: Int?, hint: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, fontWeight = FontWeight.SemiBold)
            Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            if (limit == null) "$used / 不限" else "$used / $limit",
            color = if (limit != null && used >= limit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun EntitlementText(label: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
        Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun isAnyFreeLimitReached(domainCount: Int, memoryCount: Int, artifactCount: Int): Boolean =
    domainCount >= LicensePolicy.FREE_DOMAIN_LIMIT ||
        memoryCount >= LicensePolicy.FREE_MEMORY_LIMIT ||
        artifactCount >= LicensePolicy.FREE_ARTIFACT_LIMIT

private fun freeLimitWarning(domainCount: Int, memoryCount: Int, artifactCount: Int): String =
    when {
        domainCount >= LicensePolicy.FREE_DOMAIN_LIMIT ->
            "领域数量已到 Free 上限。可以继续编辑当前领域，新增更多领域需要 Pro。"
        memoryCount >= LicensePolicy.FREE_MEMORY_LIMIT ->
            "长期记忆已到 Free 上限。可以删除旧记忆、导出备份，或激活 Pro。"
        artifactCount >= LicensePolicy.FREE_ARTIFACT_LIMIT ->
            "成果数量已到 Free 上限。可以导出并删除旧成果，或激活 Pro。"
        else ->
            "你还没有触发 Free 上限；达到上限时仍可导出本地数据，不会锁住已有内容。"
    }

@Composable
private fun ConversationInputPanel(state: MainUiState, viewModel: MainViewModel) {
    OutlinedTextField(
        value = state.conversationInput,
        onValueChange = viewModel::updateConversationInput,
        modifier = Modifier.fillMaxWidth(),
        label = { Text("输入你的问题") },
        minLines = 2,
        singleLine = false
    )
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(
            onClick = {
                viewModel.fillConversationPrompt("请基于当前对话，指出我还没有问到但最关键的三个问题。")
            },
            modifier = Modifier.weight(1f)
        ) {
            Text("下一问")
        }
        Button(
            onClick = viewModel::sendConversationInput,
            enabled = state.conversationInput.isNotBlank() && !state.sending,
            modifier = Modifier.weight(1f)
        ) {
            if (state.sending) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(Modifier.width(6.dp))
                Text("发送中")
            } else {
                Text("发送")
            }
        }
    }
}

@Composable
private fun DomainScreen(state: MainUiState, viewModel: MainViewModel) {
    val activeDomain = state.domains.firstOrNull { it.id == state.activeDomainId }
    val domainMemories = state.allMemories.count { it.domainId == state.activeDomainId }
    val domainSummaries = state.sessionSummaries.count { it.domainId == state.activeDomainId }
    val domainQuestions = state.openQuestions.count { it.domainId == state.activeDomainId }
    val domainArtifacts = state.outputArtifacts.count { it.domainId == state.activeDomainId }
    val domainOpenQuestions = state.openQuestions
        .filter { it.domainId == state.activeDomainId && isActionableOpenQuestion(it) }
        .take(5)
    val domainRecentArtifacts = state.outputArtifacts.filter { it.domainId == state.activeDomainId }.take(3)
    val domainKeyMemories = state.allMemories
        .filter { it.domainId == state.activeDomainId }
        .sortedWith(compareByDescending<MemoryCardEntity> { it.userPinned }.thenByDescending { it.updatedAt })
        .take(3)
    val latestQuestionTree = state.outputArtifacts
        .firstOrNull { it.domainId == state.activeDomainId && it.type == "question_tree" }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            DomainDashboardHero(
                domain = activeDomain,
                memories = domainMemories,
                summaries = domainSummaries,
                questions = domainQuestions,
                artifacts = domainArtifacts,
                viewModel = viewModel
            )
        }
        item {
            DomainNextActionPanel(
                state = state,
                memories = domainMemories,
                summaries = domainSummaries,
                questions = domainQuestions,
                artifacts = domainArtifacts,
                hasQuestionTree = latestQuestionTree != null,
                viewModel = viewModel
            )
        }
        item {
            DomainAssetMapPanel(
                memories = domainMemories,
                summaries = domainSummaries,
                questions = domainQuestions,
                artifacts = domainArtifacts,
                viewModel = viewModel
            )
        }
        item {
            DomainSearchPanel(state, viewModel)
        }
        item {
            SectionTitle("领域问题树")
            if (latestQuestionTree == null) {
                Text("还没有问题树。可以从当前对话生成一个，后续用它组织这个领域的底层问题。")
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = viewModel::generateQuestionTree, modifier = Modifier.fillMaxWidth()) {
                    Text("生成问题树")
                }
            } else {
                OutputArtifactRow(latestQuestionTree, viewModel)
            }
        }
        item {
            SectionTitle("下一步问题")
            if (domainOpenQuestions.isEmpty()) {
                Text("还没有开放问题。完成一轮学习后点“总结本轮”，这里会出现下一步可以深挖的问题。")
            } else {
                domainOpenQuestions.forEach { question ->
                    OpenQuestionRow(question, viewModel)
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
        item {
            SectionTitle("关键记忆")
            if (domainKeyMemories.isEmpty()) {
                Text("当前领域还没有长期记忆。说“记住这个”并确认后，会出现在这里。")
            } else {
                domainKeyMemories.forEach { memory ->
                    MemoryCardRow(memory, viewModel)
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
        item {
            SectionTitle("最近成果")
            if (domainRecentArtifacts.isEmpty()) {
                Text("当前领域还没有成果。可以先生成学习笔记、问题树、决策备忘录或行动计划。")
            } else {
                domainRecentArtifacts.forEach { artifact ->
                    OutputArtifactRow(artifact, viewModel)
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
        item {
            SectionTitle("创建 / 编辑领域")
            OutlinedTextField(
                value = state.domainName,
                onValueChange = viewModel::updateDomainName,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("领域名称") }
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = state.domainDescription,
                onValueChange = viewModel::updateDomainDescription,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("描述") },
                minLines = 2
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = state.domainLearningGoal,
                onValueChange = viewModel::updateDomainLearningGoal,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("学习目标") },
                minLines = 2
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = state.domainCurrentQuestion,
                onValueChange = viewModel::updateDomainCurrentQuestion,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("当前要深挖的问题") },
                minLines = 2
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = state.domainKeywords,
                onValueChange = viewModel::updateDomainKeywords,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("关键词，用逗号分隔") }
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = viewModel::createOrUpdateDomain,
                enabled = state.domainName.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("保存领域")
            }
        }
        item {
            SectionTitle("领域列表")
        }
        items(state.domains, key = { it.id }) { domain ->
            DomainRow(
                domain = domain,
                selected = domain.id == state.activeDomainId,
                onSelect = { viewModel.selectDomain(domain) }
            )
        }
    }
}

@Composable
private fun DomainDashboardHero(
    domain: DomainEntity?,
    memories: Int,
    summaries: Int,
    questions: Int,
    artifacts: Int,
    viewModel: MainViewModel
) {
    SectionTitle("领域概览")
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(domain?.name ?: "未归档", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text(domain?.description?.takeIf { it.isNotBlank() } ?: "把一个长期学习方向沉淀成问题、记忆和成果。")
                }
                Text(domain?.status ?: "active", style = MaterialTheme.typography.labelMedium)
            }
            domain?.learningGoal?.takeIf { it.isNotBlank() }?.let { Text("学习目标：$it") }
            domain?.currentQuestion?.takeIf { it.isNotBlank() }?.let { Text("主问题：$it") }
            if (!domain?.keywords.isNullOrBlank()) {
                Text("关键词：${domain?.keywords}", style = MaterialTheme.typography.bodySmall)
            }
            InlineMetricRow(
                items = listOf(
                    "记忆" to "$memories",
                    "摘要" to "$summaries",
                    "问题" to "$questions",
                    "成果" to "$artifacts"
                )
            )
            Text(
                domainProgressHint(memories, summaries, questions, artifacts),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = viewModel::continueLastSession, modifier = Modifier.weight(1f)) {
                    Text("继续上次")
                }
                OutlinedButton(onClick = viewModel::startNewLearningSession, modifier = Modifier.weight(1f)) {
                    Text("新学习")
                }
            }
        }
    }
}

@Composable
private fun DomainNextActionPanel(
    state: MainUiState,
    memories: Int,
    summaries: Int,
    questions: Int,
    artifacts: Int,
    hasQuestionTree: Boolean,
    viewModel: MainViewModel
) {
    val domainName = activeDomainNameForPrompt(state)
    val (title, body, actionLabel, action) = when {
        summaries == 0 && state.turns.any { it.role == "user" } ->
            DomainAction(
                "先总结本轮",
                "把当前 Session 压缩成摘要和开放问题，后续“继续上次”会更稳。",
                "总结本轮"
            ) { viewModel.summarizeCurrentSession() }

        summaries == 0 ->
            DomainAction(
                "先完成第一轮问答",
                "围绕主问题问几轮，让这个领域有原始 Session 可以沉淀。",
                "开始问答"
            ) {
                viewModel.fillConversationPrompt("我想系统学习$domainName，请先帮我搭一个框架，并指出最值得深挖的三个问题。")
            }

        memories == 0 ->
            DomainAction(
                "确认一条长期记忆",
                "摘要只是续接上下文，真正会被未来回答调用的是你确认后的长期记忆。",
                "去对话页记住"
            ) { viewModel.selectTab(AppTab.Conversation) }

        questions == 0 ->
            DomainAction(
                "生成下一步问题",
                "开放问题会变成下一轮学习入口，帮助你持续往底层钻。",
                "重新总结"
            ) { viewModel.summarizeCurrentSession() }

        !hasQuestionTree ->
            DomainAction(
                "生成领域问题树",
                "问题树用于组织这个领域的底层结构，不只是保存聊天记录。",
                "生成问题树"
            ) { viewModel.generateQuestionTree() }

        artifacts == 0 ->
            DomainAction(
                "产出第一份笔记",
                "把问答整理成 Markdown 成果，后续可以编辑、复制和导出。",
                "生成笔记"
            ) { viewModel.generateStudyNote() }

        else ->
            DomainAction(
                "继续深挖",
                "这个领域已经有摘要、记忆、问题树和成果，可以从开放问题继续推进。",
                "继续上次"
            ) { viewModel.continueLastSession() }
    }

    SectionTitle("下一步")
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(body)
            Button(onClick = action, modifier = Modifier.fillMaxWidth()) {
                Text(actionLabel)
            }
        }
    }
}

private data class DomainAction(
    val title: String,
    val body: String,
    val actionLabel: String,
    val action: () -> Unit
)

@Composable
private fun DomainAssetMapPanel(
    memories: Int,
    summaries: Int,
    questions: Int,
    artifacts: Int,
    viewModel: MainViewModel
) {
    SectionTitle("资产地图")
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("这个领域的资产分四类：记忆用于未来回答，摘要用于继续上次，问题用于深挖，成果用于阅读和导出。")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DomainAssetButton("记忆", memories, "未来调用", LibraryTab.Memories, viewModel, Modifier.weight(1f))
                DomainAssetButton("摘要", summaries, "续接上下文", LibraryTab.Summaries, viewModel, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DomainAssetButton("问题", questions, "下一轮入口", LibraryTab.Questions, viewModel, Modifier.weight(1f))
                DomainAssetButton("成果", artifacts, "编辑导出", LibraryTab.Artifacts, viewModel, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun DomainAssetButton(
    label: String,
    count: Int,
    hint: String,
    tab: LibraryTab,
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = {
            viewModel.selectLibraryTab(tab)
            viewModel.selectTab(AppTab.Library)
        },
        modifier = modifier
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$label $count", fontWeight = FontWeight.SemiBold)
            Text(hint, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun DomainSearchPanel(state: MainUiState, viewModel: MainViewModel) {
    val query = state.domainSearchQuery.trim()
    val domainId = state.activeDomainId
    val memories = if (query.isBlank()) emptyList() else state.allMemories
        .filter { it.domainId == domainId && it.matchesDomainQuery(query) }
        .take(5)
    val summaries = if (query.isBlank()) emptyList() else state.sessionSummaries
        .filter { it.domainId == domainId && it.matchesDomainQuery(query) }
        .take(4)
    val questions = if (query.isBlank()) emptyList() else state.openQuestions
        .filter { it.domainId == domainId && it.matchesDomainQuery(query) }
        .take(4)
    val artifacts = if (query.isBlank()) emptyList() else state.outputArtifacts
        .filter { it.domainId == domainId && it.matchesDomainQuery(query) }
        .take(4)
    val totalResults = memories.size + summaries.size + questions.size + artifacts.size

    SectionTitle("领域搜索")
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = state.domainSearchQuery,
                onValueChange = viewModel::updateDomainSearchQuery,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("搜索当前领域") }
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = viewModel::clearDomainSearch, modifier = Modifier.weight(1f)) {
                    Text("清空")
                }
                Button(
                    onClick = {
                        viewModel.fillConversationPrompt("请围绕当前领域里和“$query”相关的记忆、摘要、问题和成果，帮我继续梳理下一步问题。")
                    },
                    enabled = query.isNotBlank(),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("带着问题继续")
                }
            }
            when {
                query.isBlank() -> Text(
                    "搜索会同时查当前领域的记忆、摘要、开放问题和成果。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                totalResults == 0 -> Text("没有找到匹配资产。可以换一个关键词，或先总结本轮/生成成果。")

                else -> {
                    InlineMetricRow(
                        items = listOf(
                            "记忆" to "${memories.size}",
                            "摘要" to "${summaries.size}",
                            "问题" to "${questions.size}",
                            "成果" to "${artifacts.size}"
                        )
                    )
                    memories.forEach { memory ->
                        DomainSearchResultRow(
                            kind = "记忆",
                            title = memory.title,
                            excerpt = memory.summary.ifBlank { memory.content }.take(180),
                            actionLabel = "打开",
                            onAction = {
                                viewModel.openMemoryCard(memory)
                                viewModel.selectLibraryTab(LibraryTab.Memories)
                                viewModel.selectTab(AppTab.Library)
                            }
                        )
                    }
                    summaries.forEach { summary ->
                        DomainSearchResultRow(
                            kind = "摘要",
                            title = summary.title,
                            excerpt = summary.summary.take(180),
                            actionLabel = "查看",
                            onAction = {
                                viewModel.selectLibraryTab(LibraryTab.Summaries)
                                viewModel.selectTab(AppTab.Library)
                            }
                        )
                    }
                    questions.forEach { question ->
                        DomainSearchResultRow(
                            kind = openQuestionStatusLabel(question.status),
                            title = question.question,
                            excerpt = openQuestionStatusHint(question.status),
                            actionLabel = "继续",
                            onAction = { viewModel.continueFromOpenQuestion(question) }
                        )
                    }
                    artifacts.forEach { artifact ->
                        DomainSearchResultRow(
                            kind = artifactTypeLabel(artifact.type),
                            title = artifact.title,
                            excerpt = artifact.content.take(180),
                            actionLabel = "打开",
                            onAction = { viewModel.openArtifact(artifact) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DomainSearchResultRow(
    kind: String,
    title: String,
    excerpt: String,
    actionLabel: String,
    onAction: () -> Unit
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        HorizontalDivider()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title.ifBlank { "未命名资产" }, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(kind, style = MaterialTheme.typography.labelSmall)
        }
        if (excerpt.isNotBlank()) {
            Text(
                excerpt,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        OutlinedButton(onClick = onAction, modifier = Modifier.fillMaxWidth()) {
            Text(actionLabel)
        }
    }
}

private fun MemoryCardEntity.matchesDomainQuery(query: String): Boolean =
    domainSearchText(title, summary, content, keywords, topics, entities, projectTag.orEmpty(), type)
        .matchesDomainQuery(query)

private fun SessionSummaryEntity.matchesDomainQuery(query: String): Boolean =
    domainSearchText(title, summary, keyTakeaways, openQuestions, nextQuestions, nextActions)
        .matchesDomainQuery(query)

private fun OpenQuestionEntity.matchesDomainQuery(query: String): Boolean =
    domainSearchText(question, status, sourceTurnIds)
        .matchesDomainQuery(query)

private fun OutputArtifactEntity.matchesDomainQuery(query: String): Boolean =
    domainSearchText(title, content, type, status, sourceSessionIds, sourceMemoryIds)
        .matchesDomainQuery(query)

private fun domainSearchText(vararg parts: String): String =
    parts.joinToString(separator = "\n").lowercase()

private fun String.matchesDomainQuery(query: String): Boolean {
    val tokens = query.lowercase()
        .split(Regex("[\\s,，;；]+"))
        .map { it.trim() }
        .filter { it.isNotBlank() }
    return tokens.isNotEmpty() && tokens.all { contains(it) }
}

@Composable
private fun LibraryScreen(
    state: MainUiState,
    viewModel: MainViewModel,
    requestJsonBackupDocumentSave: () -> Unit,
    requestJsonBackupImport: () -> Unit,
    requestMaterialImport: () -> Unit
) {
    var showLibraryOverview by rememberSaveable { mutableStateOf(false) }
    val selectedMemory = state.allMemories.firstOrNull { it.id == state.selectedMemoryId }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Collapsible library overview
        item {
            LibraryOverviewToggle(
                expanded = showLibraryOverview,
                onToggle = { showLibraryOverview = !showLibraryOverview },
                state = state
            )
        }
        if (showLibraryOverview) {
            item {
                LibraryOverviewContent(state, viewModel, requestJsonBackupDocumentSave, requestJsonBackupImport, requestMaterialImport)
            }
        }

        // Memory detail card
        selectedMemory?.let { memory ->
            item {
                MemoryDetailCard(
                    memory = memory,
                    sourceTurns = state.selectedMemorySourceTurns,
                    pendingDelete = state.pendingDeleteMemoryId == memory.id,
                    viewModel = viewModel
                )
            }
        }

        // Memory create/edit form
        item {
            MemoryForm(state, viewModel)
        }

        // Search + memory list
        item { MemorySearchBar(state, viewModel) }
        item {
            memorySearchSummary(state)?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
        }
        items(state.visibleMemories, key = { it.id }) { memory ->
            MemoryRow(memory, state, viewModel)
        }
    }
}

@Composable
private fun LibraryOverviewToggle(
    expanded: Boolean,
    onToggle: () -> Unit,
    state: MainUiState
) {
    Card(
        onClick = onToggle,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (expanded) "▼ 记忆库概览" else "▶ 记忆库概览",
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "${state.allMemories.size} 条记忆 · ${state.selectedExportMemoryIds.size} 已选",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MemoryForm(state: MainUiState, viewModel: MainViewModel) {
    SectionTitle(if (state.editingMemoryId == null) "创建记忆" else "编辑记忆")
    OutlinedTextField(value = state.memoryTitle, onValueChange = viewModel::updateMemoryTitle, modifier = Modifier.fillMaxWidth(), label = { Text("标题") })
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(value = state.memoryType, onValueChange = viewModel::updateMemoryType, modifier = Modifier.fillMaxWidth(), label = { Text("类型") })
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(value = state.memoryProjectTag, onValueChange = viewModel::updateMemoryProjectTag, modifier = Modifier.fillMaxWidth(), label = { Text("项目标签") })
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(value = state.memoryContent, onValueChange = viewModel::updateMemoryContent, modifier = Modifier.fillMaxWidth(), label = { Text("内容") }, minLines = 3)
    Spacer(Modifier.height(8.dp))
    Button(onClick = viewModel::createMemoryCard, modifier = Modifier.fillMaxWidth(), enabled = state.memoryContent.isNotBlank()) {
        Text(if (state.editingMemoryId == null) "保存记忆" else "更新记忆")
    }
}

@Composable
private fun MemorySearchBar(state: MainUiState, viewModel: MainViewModel) {
    SectionTitle("搜索记忆")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = state.memorySearch, onValueChange = viewModel::updateMemorySearch, modifier = Modifier.weight(1f), label = { Text("关键词") }, singleLine = true)
        Button(onClick = viewModel::searchMemory) { Text("搜索") }
        if (state.memorySearchAppliedQuery.isNotBlank()) {
            OutlinedButton(onClick = viewModel::clearMemorySearch) { Text("清空") }
        }
    }
}

@Composable
private fun MemoryRow(memory: com.aiearbudmemory.data.MemoryCardEntity, state: MainUiState, viewModel: MainViewModel) {
    MemoryCardRow(
        memory = memory,
        viewModel = viewModel,
        inContext = memory.id in state.selectedContextMemoryIds,
        selectedForExport = memory.id in state.selectedExportMemoryIds
    )
}

@Composable
private fun LibraryOverviewContent(
    state: MainUiState,
    viewModel: MainViewModel,
    requestJsonBackupDocumentSave: () -> Unit,
    requestJsonBackupImport: () -> Unit,
    requestMaterialImport: () -> Unit
) {
    LibraryOverviewPanel(state, viewModel, requestJsonBackupDocumentSave, requestJsonBackupImport, requestMaterialImport)
}

@Composable
private fun LibraryOverviewPanel(
    state: MainUiState,
    viewModel: MainViewModel,
    requestJsonBackupDocumentSave: () -> Unit,
    requestJsonBackupImport: () -> Unit,
    requestMaterialImport: () -> Unit
) {
    var showAdvancedLibraryTools by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 12.dp)
    ) {
        SectionTitle("记忆库")
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("搜索、选择、调用和导出记忆", fontWeight = FontWeight.SemiBold)
                        Text("对话默认不会扫全库；只有你选中的记忆才会进入当前背景。", style = MaterialTheme.typography.bodySmall)
                    }
                    Text("${state.selectedExportMemoryIds.size} 已选", style = MaterialTheme.typography.labelMedium)
                }
                InlineMetricRow(
                    items = listOf(
                        "记忆" to "${state.allMemories.size}",
                        "当前背景" to "${state.selectedContextMemoryIds.size}",
                        "导出选择" to "${state.selectedExportMemoryIds.size}",
                        "会话" to "${state.sessionCount}"
                    )
                )
                Text("导出整理方式", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.memoryExportTemplate == MEMORY_EXPORT_TEMPLATE_RAW) {
                        Button(onClick = { viewModel.selectMemoryExportTemplate(MEMORY_EXPORT_TEMPLATE_RAW) }, modifier = Modifier.weight(1f)) {
                            Text("原始")
                        }
                    } else {
                        OutlinedButton(onClick = { viewModel.selectMemoryExportTemplate(MEMORY_EXPORT_TEMPLATE_RAW) }, modifier = Modifier.weight(1f)) {
                            Text("原始")
                        }
                    }
                    if (state.memoryExportTemplate == MEMORY_EXPORT_TEMPLATE_STUDY_NOTE) {
                        Button(onClick = { viewModel.selectMemoryExportTemplate(MEMORY_EXPORT_TEMPLATE_STUDY_NOTE) }, modifier = Modifier.weight(1f)) {
                            Text("笔记")
                        }
                    } else {
                        OutlinedButton(onClick = { viewModel.selectMemoryExportTemplate(MEMORY_EXPORT_TEMPLATE_STUDY_NOTE) }, modifier = Modifier.weight(1f)) {
                            Text("笔记")
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.memoryExportTemplate == MEMORY_EXPORT_TEMPLATE_QUESTION_TREE) {
                        Button(onClick = { viewModel.selectMemoryExportTemplate(MEMORY_EXPORT_TEMPLATE_QUESTION_TREE) }, modifier = Modifier.weight(1f)) {
                            Text("问题树")
                        }
                    } else {
                        OutlinedButton(onClick = { viewModel.selectMemoryExportTemplate(MEMORY_EXPORT_TEMPLATE_QUESTION_TREE) }, modifier = Modifier.weight(1f)) {
                            Text("问题树")
                        }
                    }
                    if (state.memoryExportTemplate == MEMORY_EXPORT_TEMPLATE_ACTION_PLAN) {
                        Button(onClick = { viewModel.selectMemoryExportTemplate(MEMORY_EXPORT_TEMPLATE_ACTION_PLAN) }, modifier = Modifier.weight(1f)) {
                            Text("行动清单")
                        }
                    } else {
                        OutlinedButton(onClick = { viewModel.selectMemoryExportTemplate(MEMORY_EXPORT_TEMPLATE_ACTION_PLAN) }, modifier = Modifier.weight(1f)) {
                            Text("行动清单")
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("包含来源原始对话", style = MaterialTheme.typography.labelMedium)
                        Text("关闭时只导出整理后的记忆内容。", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(
                        checked = state.memoryExportIncludeSourceDialogue,
                        onCheckedChange = viewModel::updateMemoryExportIncludeSourceDialogue
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = requestMaterialImport, modifier = Modifier.weight(1f)) {
                        Text("\u5bfc\u5165\u8d44\u6599")
                    }
                    OutlinedButton(onClick = { showAdvancedLibraryTools = !showAdvancedLibraryTools }, modifier = Modifier.weight(1f)) {
                        Text(if (showAdvancedLibraryTools) "隐藏高级" else "高级工具")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = viewModel::exportSelectedMemoriesMarkdown,
                        enabled = state.selectedExportMemoryIds.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("导出所选")
                    }
                    OutlinedButton(
                        onClick = viewModel::shareSelectedMemoriesMarkdown,
                        enabled = state.selectedExportMemoryIds.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("分享所选")
                    }
                }
                OutlinedButton(
                    onClick = viewModel::clearMemoryExportSelection,
                    enabled = state.selectedExportMemoryIds.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("清空选择")
                }
                if (showAdvancedLibraryTools) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = requestJsonBackupImport, modifier = Modifier.weight(1f)) {
                            Text("导入 JSON")
                        }
                        OutlinedButton(onClick = requestJsonBackupDocumentSave, modifier = Modifier.weight(1f)) {
                            Text("保存 JSON")
                        }
                    }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = viewModel::shareSelectedMemoriesObsidianZip,
                        enabled = state.selectedExportMemoryIds.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Obsidian ZIP")
                    }
                    OutlinedButton(
                        onClick = viewModel::exportSelectedMemoriesToNotion,
                        enabled = state.selectedExportMemoryIds.isNotEmpty() && !state.notionExporting,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (state.notionExporting) "Notion 中" else "Notion")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = viewModel::shareLocalDataJsonBackup, modifier = Modifier.weight(1f)) {
                        Text("分享 JSON")
                    }
                    OutlinedButton(onClick = viewModel::exportMemories, modifier = Modifier.weight(1f)) {
                        Text("完整备份")
                    }
                }
                }
                state.memoryExportResult?.let {
                    Text("导出：$it", style = MaterialTheme.typography.labelSmall)
                }
                state.domainBundleExportResult?.let {
                    Text("领域包：$it", style = MaterialTheme.typography.labelSmall)
                }
                state.obsidianFolderExportResult?.let {
                    Text("Obsidian 包：$it", style = MaterialTheme.typography.labelSmall)
                }
                state.obsidianTreeExportResult?.let {
                    Text("Obsidian 文件夹：$it", style = MaterialTheme.typography.labelSmall)
                }
                state.obsidianZipShareResult?.let {
                    Text("分享 ZIP：$it", style = MaterialTheme.typography.labelSmall)
                }
                state.obsidianZipDocumentSaveResult?.let {
                    Text("保存 ZIP：$it", style = MaterialTheme.typography.labelSmall)
                }
                state.materialImportResult?.let {
                    Text("\u5bfc\u5165\u8d44\u6599\uff1a$it", style = MaterialTheme.typography.labelSmall)
                }
                state.localDataImportResult?.let {
                    Text("导入 JSON：$it", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

private fun libraryTabHint(tab: LibraryTab): String =
    when (tab) {
        LibraryTab.Memories -> "长期记忆会被未来回答调用。"
        LibraryTab.Summaries -> "会话摘要用于继续上次。"
        LibraryTab.Questions -> "开放问题用于下一轮深挖。"
        LibraryTab.Artifacts -> "成果可以查看、编辑、复制和导出。"
    }

private fun domainProgressHint(
    memories: Int,
    summaries: Int,
    questions: Int,
    artifacts: Int
): String =
    when {
        summaries == 0 -> "建议先完成一轮对话并生成摘要，让这个领域可以继续上次。"
        memories == 0 -> "已有摘要，下一步可以把关键结论确认保存为长期记忆。"
        questions == 0 -> "已有记忆，下一步可以总结本轮生成开放问题。"
        artifacts == 0 -> "已有问题和记忆，下一步可以生成学习笔记或问题树。"
        else -> "这个领域已经形成摘要、记忆、问题和成果，可以持续迭代。"
    }

@Composable
private fun LibraryTabSelector(state: MainUiState, viewModel: MainViewModel) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        LibraryTab.entries.forEach { tab ->
            val selected = state.selectedLibraryTab == tab
            val modifier = Modifier.weight(1f)
            if (selected) {
                Button(onClick = { viewModel.selectLibraryTab(tab) }, modifier = modifier) {
                    Text(tab.label)
                }
            } else {
                OutlinedButton(onClick = { viewModel.selectLibraryTab(tab) }, modifier = modifier) {
                    Text(tab.label)
                }
            }
        }
    }
}

@Composable
private fun SummaryLibrary(state: MainUiState, onGoToConversation: () -> Unit = {}, modifier: Modifier = Modifier.fillMaxSize()) {
    val items = state.sessionSummaries.filter { it.domainId == state.activeDomainId }
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionTitle("会话摘要")
            Text("用于“继续上次”，不是长期记忆。")
        }
        if (items.isEmpty()) {
            item {
                EmptyStateCard(
                    message = "当前领域还没有摘要。完成对话后点总结本轮。",
                    actionLabel = "去对话页",
                    onAction = onGoToConversation
                )
            }
        } else {
            items(items, key = { it.id }) { summary ->
                SessionSummaryRow(summary)
            }
        }
    }
}

@Composable
private fun QuestionLibrary(
    state: MainUiState,
    viewModel: MainViewModel,
    modifier: Modifier = Modifier.fillMaxSize()
) {
    val items = state.openQuestions
        .filter { it.domainId == state.activeDomainId }
        .sortedWith(
            compareBy<OpenQuestionEntity> { openQuestionStatusRank(it.status) }
                .thenByDescending { it.updatedAt }
        )
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionTitle("开放问题")
            Text("这些问题来自本轮摘要，用来继续深挖当前领域。")
        }
        if (items.isEmpty()) {
            item {
                EmptyStateCard(
                    message = "当前领域还没有开放问题。完成对话后点「总结本轮」自动生成。",
                    actionLabel = "去对话页"
                )
            }
        } else {
            items(items, key = { it.id }) { question ->
                OpenQuestionRow(question, viewModel)
            }
        }
    }
}

@Composable
private fun ArtifactLibrary(
    state: MainUiState,
    viewModel: MainViewModel,
    modifier: Modifier = Modifier.fillMaxSize()
) {
    val items = state.outputArtifacts.filter { it.domainId == state.activeDomainId }
    val selectedArtifact = state.outputArtifacts.firstOrNull { it.id == state.selectedArtifactId }
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        state.licenseLimitNotice?.takeIf { it.kind == LicenseLimitKind.Artifact }?.let { notice ->
            item {
                LicenseLimitNoticeCard(notice, viewModel)
            }
        }
        item {
            SectionTitle("产出物")
            ArtifactTemplateSelector(state, viewModel)
        }
        selectedArtifact?.let { artifact ->
            item {
                ArtifactDetailCard(
                    artifact = artifact,
                    editContent = state.artifactEditContent,
                    pendingDelete = state.pendingDeleteArtifactId == artifact.id,
                    notionExporting = state.notionExporting,
                    notionExportResult = state.notionExportResult,
                    viewModel = viewModel
                )
            }
        }
        if (items.isEmpty()) {
            item {
                EmptyStateCard(
                    message = "当前领域还没有产出物。选择一个模板来生成本领域的第一个成果。",
                    actionLabel = "生成学习笔记",
                    onAction = { viewModel.generateStudyNote() },
                    secondaryActionLabel = "生成问题树",
                    onSecondaryAction = { viewModel.generateQuestionTree() }
                )
            }
        } else {
            items(items, key = { it.id }) { artifact ->
                OutputArtifactRow(artifact, viewModel)
            }
        }
    }
}

@Composable
private fun ArtifactDetailCard(
    artifact: OutputArtifactEntity,
    editContent: String,
    pendingDelete: Boolean,
    notionExporting: Boolean,
    notionExportResult: String?,
    viewModel: MainViewModel
) {
    SectionTitle("成果详情")
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(artifact.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(artifactTypeLabel(artifact.type), style = MaterialTheme.typography.labelMedium)
            }
            Text(artifactTypeDescription(artifact.type), style = MaterialTheme.typography.bodySmall)
            InlineMetricRow(
                items = listOf(
                    "状态" to artifactStatusLabel(artifact.status),
                    "会话" to "${countCsvValues(artifact.sourceSessionIds)}",
                    "记忆" to "${countCsvValues(artifact.sourceMemoryIds)}",
                    "字数" to "${editContent.length}"
                )
            )
            Text(
                "更新时间：${artifact.updatedAt}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = editContent,
                onValueChange = viewModel::updateArtifactEditContent,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Markdown 内容") },
                minLines = 8,
                singleLine = false
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = viewModel::saveArtifactEdits, modifier = Modifier.weight(1f)) {
                    Text("保存")
                }
                OutlinedButton(onClick = { viewModel.copyArtifactMarkdown(artifact.copy(content = editContent)) }, modifier = Modifier.weight(1f)) {
                    Text("复制")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { viewModel.exportArtifact(artifact.copy(content = editContent)) }, modifier = Modifier.weight(1f)) {
                    Text("导出 Markdown")
                }
                OutlinedButton(
                    onClick = viewModel::closeArtifactDetail,
                    enabled = true,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("关闭")
                }
            }
            OutlinedButton(
                onClick = { viewModel.exportArtifactToNotion(artifact.copy(content = editContent)) },
                enabled = !notionExporting,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (notionExporting) "Notion 中" else "导出 Notion")
            }
            notionExportResult?.let {
                Text("Notion：$it", style = MaterialTheme.typography.bodySmall)
            }
            OutlinedButton(onClick = { viewModel.continueFromArtifact(artifact.copy(content = editContent)) }, modifier = Modifier.fillMaxWidth()) {
                Text("基于这个成果继续提问")
            }
            if (pendingDelete) {
                Text("确认删除后，这个成果会从资料库移除。建议先导出备份。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { viewModel.confirmDeleteArtifact(artifact) }, modifier = Modifier.weight(1f)) {
                        Text("确认删除")
                    }
                    OutlinedButton(onClick = viewModel::cancelDeleteArtifact, modifier = Modifier.weight(1f)) {
                        Text("取消")
                    }
                }
            } else {
                OutlinedButton(onClick = { viewModel.requestDeleteArtifact(artifact) }, modifier = Modifier.fillMaxWidth()) {
                    Text("删除成果")
                }
            }
        }
    }
}

@Composable
private fun MemoryScreen(
    state: MainUiState,
    viewModel: MainViewModel,
    modifier: Modifier = Modifier.fillMaxSize()
) {
    val selectedMemory = state.allMemories.firstOrNull { it.id == state.selectedMemoryId }
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        state.licenseLimitNotice?.takeIf { it.kind == LicenseLimitKind.Memory }?.let { notice ->
            item {
                LicenseLimitNoticeCard(notice, viewModel)
            }
        }
        state.pendingMemorySave?.let { preview ->
            item {
                PendingMemorySaveCard(preview, viewModel)
            }
        }
        selectedMemory?.let { memory ->
            item {
                MemoryDetailCard(
                    memory = memory,
                    sourceTurns = state.selectedMemorySourceTurns,
                    pendingDelete = state.pendingDeleteMemoryId == memory.id,
                    viewModel = viewModel
                )
            }
        }
        item {
            SectionTitle(if (state.editingMemoryId == null) "创建记忆" else "编辑记忆")
            OutlinedTextField(
                value = state.memoryTitle,
                onValueChange = viewModel::updateMemoryTitle,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("标题") }
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = state.memoryType,
                onValueChange = viewModel::updateMemoryType,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("类型") }
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = state.memoryProjectTag,
                onValueChange = viewModel::updateMemoryProjectTag,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("项目 / 主题标签") }
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = state.memoryContent,
                onValueChange = viewModel::updateMemoryContent,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("内容") },
                minLines = 2
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = viewModel::createMemoryCard,
                enabled = state.memoryContent.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (state.editingMemoryId == null) "保存记忆" else "更新记忆")
            }
            if (state.editingMemoryId != null) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = viewModel::cancelMemoryEdit,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("取消编辑")
                }
            }
        }
        item {
            SectionTitle("搜索记忆")
            OutlinedTextField(
                value = state.memorySearch,
                onValueChange = viewModel::updateMemorySearch,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("关键词") }
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = viewModel::searchMemory,
                    enabled = state.memorySearch.isNotBlank(),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("搜索")
                }
                OutlinedButton(
                    onClick = viewModel::clearMemorySearch,
                    enabled = state.memorySearch.isNotBlank(),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("清空")
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = memorySearchSummary(state),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        item {
            PrivacyControls(state, viewModel)
        }
        items(state.visibleMemories, key = { it.id }) { memory ->
            MemoryCardRow(
                memory = memory,
                viewModel = viewModel,
                inContext = memory.id in state.selectedContextMemoryIds,
                selectedForExport = memory.id in state.selectedExportMemoryIds
            )
        }
    }
}

@Composable
private fun SettingsScreen(
    state: MainUiState,
    viewModel: MainViewModel,
    requestVoiceStart: () -> Unit
) {
    val settings = state.providerSettings
    val externalSettings = state.externalExportSettings
    var draftSettings by remember { mutableStateOf(settings) }
    var draftExternalSettings by remember { mutableStateOf(externalSettings) }
    var draftDirty by rememberSaveable { mutableStateOf(false) }
    var externalDraftDirty by rememberSaveable { mutableStateOf(false) }
    var useCloudStt by rememberSaveable { mutableStateOf(!settings.usesLocalStt()) }
    var useCloudEmbedding by rememberSaveable { mutableStateOf(!settings.usesLocalEmbedding()) }
    var showAdvanced by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(settings) {
        if (!draftDirty) {
            draftSettings = settings
            useCloudStt = !settings.usesLocalStt()
            useCloudEmbedding = !settings.usesLocalEmbedding()
        }
    }
    LaunchedEffect(externalSettings) {
        if (!externalDraftDirty) {
            draftExternalSettings = externalSettings
        }
    }
    val draftErrors = draftSettings.validationErrors()
    val externalDraftErrors = draftExternalSettings.validationErrors()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("试用模式", fontWeight = FontWeight.SemiBold)
                    Text(if (draftSettings.mockMode) "开启后不调用外部 LLM，适合先体验" else "已关闭，将使用你配置的 AI API")
                }
                Switch(
                    checked = draftSettings.mockMode,
                    onCheckedChange = { checked ->
                        draftSettings = draftSettings.copy(mockMode = checked)
                        draftDirty = true
                    }
                )
            }
        }
        item {
            SectionTitle("快速配置")
            Text(
                "推荐先用本地 STT、本地 Embedding、本地 Piper 朗读，只把 LLM 交给你自己的 DeepSeek/OpenAI-compatible API。联网搜索默认走 DuckDuckGo，无需搜索 API key。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            PromptPresetButton(
                label = "DeepSeek 学习路线",
                description = "填入 DeepSeek base URL 和推荐模型，关闭试用模式，开启本地语音/记忆与免费搜索；保留已输入的 LLM API key。",
                selected = draftSettings.usesDeepSeekLearningDefaults(),
                onClick = {
                    draftSettings = draftSettings.withDeepSeekLearningDefaults()
                    useCloudStt = false
                    useCloudEmbedding = false
                    draftDirty = true
                }
            )
            PromptPresetButton(
                label = "本地语音与记忆",
                description = "STT、Embedding 和默认 TTS 都回到本地/系统路线，减少外部 API 暴露面。",
                selected = draftSettings.usesLocalStt() &&
                    draftSettings.usesLocalEmbedding() &&
                    draftSettings.normalizedTtsProvider() == ProviderSettings.TTS_PROVIDER_LOCAL_PIPER_PROTOTYPE,
                onClick = {
                    draftSettings = draftSettings.withLocalSpeechAndMemoryDefaults()
                    useCloudStt = false
                    useCloudEmbedding = false
                    draftDirty = true
                }
            )
            PromptPresetButton(
                label = "免费联网搜索",
                description = "开启 DuckDuckGo 临时搜索；只有用户说“查一下/最新/搜索”时才进入回答上下文。",
                selected = draftSettings.usesFreeDuckDuckGoSearch(),
                onClick = {
                    draftSettings = draftSettings.withFreeDuckDuckGoSearch()
                    draftDirty = true
                }
            )
        }
        if (draftErrors.isNotEmpty()) {
            item {
                SectionTitle("配置检查")
                draftErrors.forEach { error ->
                    Text(
                        text = "${error.field}: ${error.message}",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
        item {
            SectionTitle("当前路线")
            ProviderRow("授权", state.licenseState.displayName())
            ProviderRow(
                "STT",
                if (draftSettings.usesLocalStt()) {
                    "本地 SenseVoice"
                } else {
                    "云端 OpenAI-compatible / ${draftSettings.sttModel}"
                }
            )
            ProviderRow(
                "Embedding",
                if (draftSettings.usesLocalEmbedding()) {
                    "本地 BGE-small-zh (${draftSettings.embeddingDim})"
                } else {
                    "云端 OpenAI-compatible / ${draftSettings.embeddingModel} (${draftSettings.embeddingDim})"
                }
            )
            ProviderRow(
                "Web Search",
                if (draftSettings.webSearchEnabled) {
                    "${draftSettings.webSearchProvider} / ${draftSettings.webSearchMaxResults} 条"
                } else {
                    "关闭"
                }
            )
            ProviderRow("TTS", draftSettings.ttsProviderLabel())
        }
        item {
            SectionTitle("TTS 朗读")
            Text(
                "默认使用本地 Piper 原型语音，先保证通话可用；Android 系统 TTS 仍可手动选择，失败时会自动回退到 Piper。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            PromptPresetButton(
                label = "Android 系统 TTS",
                description = "使用手机当前文字转语音引擎；如果系统 TTS 初始化失败，会自动回退到 Piper。",
                selected = draftSettings.normalizedTtsProvider() == ProviderSettings.TTS_PROVIDER_ANDROID_SYSTEM,
                onClick = {
                    draftSettings = draftSettings.copy(ttsProvider = ProviderSettings.TTS_PROVIDER_ANDROID_SYSTEM)
                    draftDirty = true
                }
            )
            PromptPresetButton(
                label = "Piper 原型语音",
                description = "本地离线朗读，当前用于恢复稳定通话；商业发布前必须替换或取得授权。",
                selected = draftSettings.normalizedTtsProvider() == ProviderSettings.TTS_PROVIDER_LOCAL_PIPER_PROTOTYPE,
                onClick = {
                    draftSettings = draftSettings.copy(ttsProvider = ProviderSettings.TTS_PROVIDER_LOCAL_PIPER_PROTOTYPE)
                    draftDirty = true
                }
            )
        }
        if (showAdvanced) item {
            CommercialEntitlementPanel(state, viewModel)
        }
        item {
            PrivacyDisclosurePanel(state, viewModel, draftSettings)
        }
        item {
            FeedbackSection()
        }
        item {
            SectionTitle("LLM")
            SettingsTextField(
                "LLM_BASE_URL",
                draftSettings.llmBaseUrl,
                onValueChange = { value ->
                    draftSettings = draftSettings.copy(llmBaseUrl = value)
                    draftDirty = true
                },
                keyboardType = KeyboardType.Uri
            )
            SettingsTextField(
                "LLM_API_KEY",
                draftSettings.llmApiKey,
                onValueChange = { value ->
                    draftSettings = draftSettings.copy(llmApiKey = value)
                    draftDirty = true
                },
                secure = true
            )
            SettingsTextField(
                "LLM_MODEL",
                draftSettings.llmModel,
                onValueChange = { value ->
                    draftSettings = draftSettings.copy(llmModel = value)
                    draftDirty = true
                }
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        viewModel.saveAndRunLlmSelfTest(draftSettings)
                        draftDirty = false
                    },
                    enabled = !state.llmTesting,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (state.llmTesting) "LLM 测试中" else "保存并测试 LLM")
                }
                OutlinedButton(
                    onClick = {
                        draftSettings = draftSettings.withDeepSeekLearningDefaults()
                        useCloudStt = false
                        useCloudEmbedding = false
                        draftDirty = true
                    },
                    enabled = !state.llmTesting,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("套用推荐")
                }
            }
            state.llmTestResult?.let {
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            SectionTitle("联网搜索")
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("联网搜索", fontWeight = FontWeight.SemiBold)
                    Text(if (draftSettings.webSearchEnabled) "已开启，默认使用 ${draftSettings.webSearchProvider}" else "关闭，回答不会临时联网")
                }
                Switch(
                    checked = draftSettings.webSearchEnabled,
                    onCheckedChange = { enabled ->
                        draftSettings = if (enabled && draftSettings.webSearchBaseUrl.isBlank()) {
                            draftSettings.copy(
                                webSearchEnabled = true,
                                webSearchProvider = ProviderSettings.WEB_SEARCH_PROVIDER_DUCKDUCKGO,
                                webSearchBaseUrl = ProviderSettings.DUCKDUCKGO_SEARCH_BASE_URL
                            )
                        } else {
                            draftSettings.copy(webSearchEnabled = enabled)
                        }
                        draftDirty = true
                    }
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        viewModel.saveAndRunWebSearchSelfTest(draftSettings)
                        draftDirty = false
                    },
                    enabled = !state.webSearchTesting,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (state.webSearchTesting) "搜索测试中" else "保存并测试搜索")
                }
                OutlinedButton(
                    onClick = {
                        draftSettings = draftSettings.withFreeDuckDuckGoSearch()
                        draftDirty = true
                    },
                    enabled = !state.webSearchTesting,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("免费联网搜索")
                }
            }
            state.webSearchTestResult?.let {
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            SectionTitle("回答风格")
            Text(
                "内置约束会先保证安全、隐私和产品行为；这里控制日常回答的风格。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            PromptPresetButton(
                label = "直接结构化",
                description = "回答短、清楚、可执行，适合日常使用。",
                selected = draftSettings.normalizedPromptPreset() == ProviderSettings.PROMPT_PRESET_DIRECT,
                onClick = {
                    draftSettings = draftSettings.copy(promptPreset = ProviderSettings.PROMPT_PRESET_DIRECT)
                    draftDirty = true
                }
            )
            PromptPresetButton(
                label = "研究分析",
                description = "适合行业学习和复杂决策，会拆目标、约束、选项、反方观点和最小试错。",
                selected = draftSettings.normalizedPromptPreset() == ProviderSettings.PROMPT_PRESET_RESEARCH,
                onClick = {
                    draftSettings = draftSettings.copy(promptPreset = ProviderSettings.PROMPT_PRESET_RESEARCH)
                    draftDirty = true
                }
            )
            PromptPresetButton(
                label = "苏格拉底追问",
                description = "适合钻到底层问题，会优先追问关键假设。",
                selected = draftSettings.normalizedPromptPreset() == ProviderSettings.PROMPT_PRESET_SOCRATIC,
                onClick = {
                    draftSettings = draftSettings.copy(promptPreset = ProviderSettings.PROMPT_PRESET_SOCRATIC)
                    draftDirty = true
                }
            )
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("高级设置", fontWeight = FontWeight.SemiBold)
                    Text(if (showAdvanced) "显示 API 细节、发布检查、测试指标和 Prompt" else "只显示日常配置")
                }
                Switch(checked = showAdvanced, onCheckedChange = { showAdvanced = it })
            }
        }
        if (showAdvanced) item {
            SectionTitle("高级云端路线")
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("云端 STT", fontWeight = FontWeight.SemiBold)
                    Text(if (useCloudStt) "使用外部 STT API" else "使用本地 SenseVoice")
                }
                Switch(
                    checked = useCloudStt,
                    onCheckedChange = { enabled ->
                        useCloudStt = enabled
                        draftSettings = if (enabled) {
                            draftSettings.copy(
                                sttBaseUrl = draftSettings.sttBaseUrl.takeUnless { draftSettings.usesLocalStt() } ?: "",
                                sttModel = draftSettings.sttModel.takeUnless { it == ProviderSettings.LOCAL_STT_MODEL } ?: ""
                            )
                        } else {
                            draftSettings.copy(
                                sttBaseUrl = ProviderSettings.LOCAL_STT_BASE_URL,
                                sttApiKey = "",
                                sttModel = ProviderSettings.LOCAL_STT_MODEL
                            )
                        }
                        draftDirty = true
                    }
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("云端 Embedding", fontWeight = FontWeight.SemiBold)
                    Text(if (useCloudEmbedding) "使用外部 Embedding API" else "使用本地 BGE-small-zh")
                }
                Switch(
                    checked = useCloudEmbedding,
                    onCheckedChange = { enabled ->
                        useCloudEmbedding = enabled
                        draftSettings = if (enabled) {
                            draftSettings.copy(
                                embeddingBaseUrl = draftSettings.embeddingBaseUrl
                                    .takeUnless { draftSettings.usesLocalEmbedding() } ?: "",
                                embeddingModel = draftSettings.embeddingModel
                                    .takeUnless { it == ProviderSettings.LOCAL_EMBEDDING_MODEL } ?: ""
                            )
                        } else {
                            draftSettings.copy(
                                embeddingBaseUrl = ProviderSettings.LOCAL_EMBEDDING_BASE_URL,
                                embeddingApiKey = "",
                                embeddingModel = ProviderSettings.LOCAL_EMBEDDING_MODEL,
                                embeddingDim = ProviderSettings.LOCAL_EMBEDDING_DIM
                            )
                        }
                        draftDirty = true
                    }
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("联网搜索", fontWeight = FontWeight.SemiBold)
                    Text(if (draftSettings.webSearchEnabled) "搜索命令会临时调用网页结果" else "关闭，不会联网搜索")
                }
                Switch(
                    checked = draftSettings.webSearchEnabled,
                    onCheckedChange = { enabled ->
                        draftSettings = if (enabled && draftSettings.webSearchBaseUrl.isBlank()) {
                            draftSettings.copy(
                                webSearchEnabled = true,
                                webSearchProvider = ProviderSettings.WEB_SEARCH_PROVIDER_DUCKDUCKGO,
                                webSearchBaseUrl = ProviderSettings.DUCKDUCKGO_SEARCH_BASE_URL
                            )
                        } else {
                            draftSettings.copy(webSearchEnabled = enabled)
                        }
                        draftDirty = true
                    }
                )
            }
        }
        if (showAdvanced) item {
            BetaReadinessPanel(state, viewModel)
        }
        if (showAdvanced) item {
            BetaMetricsPanel(state, viewModel)
        }
        if (showAdvanced && useCloudStt) {
            item {
                SectionTitle("STT API")
                SettingsTextField(
                    "STT_BASE_URL",
                    draftSettings.sttBaseUrl,
                    onValueChange = { value ->
                        draftSettings = draftSettings.copy(sttBaseUrl = value)
                        draftDirty = true
                    },
                    keyboardType = KeyboardType.Uri
                )
                SettingsTextField(
                    "STT_API_KEY",
                    draftSettings.sttApiKey,
                    onValueChange = { value ->
                        draftSettings = draftSettings.copy(sttApiKey = value)
                        draftDirty = true
                    },
                    secure = true
                )
                SettingsTextField(
                    "STT_MODEL",
                    draftSettings.sttModel,
                    onValueChange = { value ->
                        draftSettings = draftSettings.copy(sttModel = value)
                        draftDirty = true
                    }
                )
            }
        }
        if (showAdvanced && useCloudEmbedding) {
            item {
                SectionTitle("Embedding API")
                SettingsTextField(
                    "EMBEDDING_BASE_URL",
                    draftSettings.embeddingBaseUrl,
                    onValueChange = { value ->
                        draftSettings = draftSettings.copy(embeddingBaseUrl = value)
                        draftDirty = true
                    },
                    keyboardType = KeyboardType.Uri
                )
                SettingsTextField(
                    "EMBEDDING_API_KEY",
                    draftSettings.embeddingApiKey,
                    onValueChange = { value ->
                        draftSettings = draftSettings.copy(embeddingApiKey = value)
                        draftDirty = true
                    },
                    secure = true
                )
                SettingsTextField(
                    "EMBEDDING_MODEL",
                    draftSettings.embeddingModel,
                    onValueChange = { value ->
                        draftSettings = draftSettings.copy(embeddingModel = value)
                        draftDirty = true
                    }
                )
                SettingsTextField(
                    label = "EMBEDDING_DIM",
                    value = draftSettings.embeddingDim.toString(),
                    onValueChange = { value ->
                        draftSettings = draftSettings.copy(embeddingDim = value.trim().toIntOrNull() ?: 0)
                        draftDirty = true
                    },
                    keyboardType = KeyboardType.Number
                )
            }
        }
        item {
            SectionTitle("Notion Export")
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Notion", fontWeight = FontWeight.SemiBold)
                    Text(
                        if (draftExternalSettings.notionEnabled) {
                            "已开启，成果可导出为 Notion 子页面"
                        } else {
                            "关闭，不会连接 Notion API"
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Switch(
                    checked = draftExternalSettings.notionEnabled,
                    onCheckedChange = { enabled ->
                        draftExternalSettings = draftExternalSettings.copy(notionEnabled = enabled)
                        externalDraftDirty = true
                    }
                )
            }
            if (draftExternalSettings.notionEnabled || showAdvanced) {
                SettingsTextField(
                    "NOTION_API_TOKEN",
                    draftExternalSettings.notionApiToken,
                    onValueChange = { value ->
                        draftExternalSettings = draftExternalSettings.copy(notionApiToken = value)
                        externalDraftDirty = true
                    },
                    secure = true
                )
                SettingsTextField(
                    "NOTION_PARENT_PAGE_ID",
                    draftExternalSettings.notionParentPageId,
                    onValueChange = { value ->
                        draftExternalSettings = draftExternalSettings.copy(notionParentPageId = value)
                        externalDraftDirty = true
                    }
                )
            }
            if (showAdvanced) {
                SettingsTextField(
                    "NOTION_API_BASE_URL",
                    draftExternalSettings.notionApiBaseUrl,
                    onValueChange = { value ->
                        draftExternalSettings = draftExternalSettings.copy(notionApiBaseUrl = value)
                        externalDraftDirty = true
                    },
                    keyboardType = KeyboardType.Uri
                )
                SettingsTextField(
                    "NOTION_VERSION",
                    draftExternalSettings.notionVersion,
                    onValueChange = { value ->
                        draftExternalSettings = draftExternalSettings.copy(notionVersion = value)
                        externalDraftDirty = true
                    }
                )
            }
            externalDraftErrors.forEach { error ->
                Text(
                    text = "${error.field}: ${error.message}",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Button(
                onClick = {
                    viewModel.saveExternalExportSettings(draftExternalSettings)
                    externalDraftDirty = false
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("保存 Notion 导出设置")
            }
            state.notionExportResult?.let {
                Text("最近 Notion 导出：$it", style = MaterialTheme.typography.bodySmall)
            }
        }
        if (showAdvanced && draftSettings.webSearchEnabled) {
            item {
                SectionTitle("Web Search API")
                SettingsTextField(
                    "WEB_SEARCH_PROVIDER",
                    draftSettings.webSearchProvider,
                    onValueChange = { value ->
                        val normalized = value.trim().lowercase()
                        draftSettings = draftSettings.copy(
                            webSearchProvider = value,
                            webSearchBaseUrl = when (normalized) {
                                ProviderSettings.WEB_SEARCH_PROVIDER_DUCKDUCKGO -> ProviderSettings.DUCKDUCKGO_SEARCH_BASE_URL
                                ProviderSettings.WEB_SEARCH_PROVIDER_TAVILY -> ProviderSettings.TAVILY_SEARCH_BASE_URL
                                ProviderSettings.WEB_SEARCH_PROVIDER_BRAVE -> ProviderSettings.BRAVE_SEARCH_BASE_URL
                                else -> draftSettings.webSearchBaseUrl
                            }
                        )
                        draftDirty = true
                    }
                )
                SettingsTextField(
                    "WEB_SEARCH_BASE_URL",
                    draftSettings.webSearchBaseUrl,
                    onValueChange = { value ->
                        draftSettings = draftSettings.copy(webSearchBaseUrl = value)
                        draftDirty = true
                    },
                    keyboardType = KeyboardType.Uri
                )
                if (!draftSettings.webSearchProvider.equals(ProviderSettings.WEB_SEARCH_PROVIDER_DUCKDUCKGO, ignoreCase = true)) {
                    SettingsTextField(
                        "WEB_SEARCH_API_KEY",
                        draftSettings.webSearchApiKey,
                        onValueChange = { value ->
                            draftSettings = draftSettings.copy(webSearchApiKey = value)
                            draftDirty = true
                        },
                        secure = true
                    )
                }
                SettingsTextField(
                    label = "WEB_SEARCH_MAX_RESULTS",
                    value = draftSettings.webSearchMaxResults.toString(),
                    onValueChange = { value ->
                        draftSettings = draftSettings.copy(webSearchMaxResults = value.trim().toIntOrNull() ?: 0)
                        draftDirty = true
                    },
                    keyboardType = KeyboardType.Number
                )
            }
        }
        if (showAdvanced) item {
            SectionTitle("LLM Prompt")
            SettingsTextField(
                label = "CUSTOM_SYSTEM_PROMPT",
                value = draftSettings.customSystemPrompt,
                onValueChange = { value ->
                    draftSettings = draftSettings.copy(customSystemPrompt = value)
                    draftDirty = true
                },
                minLines = 5,
                singleLine = false
            )
        }
        if (showAdvanced) item {
            SetupChecklist(state, viewModel, requestVoiceStart)
        }
        if (showAdvanced) item {
            VoiceSessionPanel(state, viewModel, requestVoiceStart)
        }
        if (showAdvanced) item {
            DiagnosticsCompact(state, viewModel)
        }
        item {
            Button(
                onClick = {
                    viewModel.saveProviderSettings(draftSettings)
                    draftDirty = false
                },
                enabled = draftDirty,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (draftDirty) "保存设置" else "设置已保存")
            }
        }
        item {
            SectionTitle("当前提供方")
            ProviderRow(
                "STT",
                if (draftSettings.mockMode) {
                    "试用转写 / 不调用外部 STT"
                } else {
                    draftSettings.effectiveSttProviderName()
                }
            )
            ProviderRow(
                "LLM",
                if (draftSettings.mockMode) {
                    "试用回复 / 不调用外部 LLM"
                } else {
                    "OpenAI-compatible / ${draftSettings.llmModel}"
                }
            )
            ProviderRow("TTS", state.audioDiagnostics.ttsState)
            ProviderRow(
                "Embedding",
                if (draftSettings.usesLocalEmbedding()) {
                    "Local ONNX / ${draftSettings.embeddingModel} (${draftSettings.embeddingDim})"
                } else if (draftSettings.mockMode) {
                    "试用向量 / 不调用外部 Embedding"
                } else {
                    "OpenAI-compatible / ${draftSettings.embeddingModel} (${draftSettings.embeddingDim})"
                }
            )
            ProviderRow(
                "Web Search",
                when {
                    !draftSettings.webSearchEnabled -> "Disabled"
                    draftSettings.mockMode -> "试用搜索 / 不调用真实网页"
                    else -> "${draftSettings.webSearchProvider} / ${draftSettings.webSearchMaxResults} results"
                }
            )
            ProviderRow("Prompt", draftSettings.promptPresetLabel())
        }
    }
}

@Composable
private fun PromptPresetButton(
    label: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val modifier = Modifier
        .fillMaxWidth()
        .padding(bottom = 8.dp)
    if (selected) {
        Button(onClick = onClick, modifier = modifier) {
            Column(horizontalAlignment = Alignment.Start) {
                Text(label, fontWeight = FontWeight.SemiBold)
                Text(description, style = MaterialTheme.typography.bodySmall)
            }
        }
    } else {
        OutlinedButton(onClick = onClick, modifier = modifier) {
            Column(horizontalAlignment = Alignment.Start) {
                Text(label, fontWeight = FontWeight.SemiBold)
                Text(description, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun SettingsTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    secure: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    minLines: Int = 1,
    singleLine: Boolean = true
) {
    var fieldValue by rememberSaveable(label, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(value))
    }

    LaunchedEffect(value) {
        if (value != fieldValue.text) {
            fieldValue = TextFieldValue(value)
        }
    }

    OutlinedTextField(
        value = fieldValue,
        onValueChange = { updated ->
            fieldValue = updated
            onValueChange(updated.text)
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        label = { Text(label) },
        singleLine = singleLine,
        minLines = minLines,
        visualTransformation = if (secure) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            autoCorrect = false,
            keyboardType = keyboardType
        )
    )
}

@Composable
private fun DiagnosticsScreen(state: MainUiState, viewModel: MainViewModel) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionTitle("运行状态")
            DiagnosticLine("当前会话", state.sessionId ?: "未创建")
            DiagnosticLine("音频模式", state.audioDiagnostics.mode)
            DiagnosticLine("音频路由", state.audioDiagnostics.activeRoute)
            DiagnosticLine("语音会话", if (state.audioDiagnostics.voiceSessionActive) "运行中" else "未启动")
            DiagnosticLine("录音状态", "${state.audioDiagnostics.recorderState} (${state.audioDiagnostics.recorderBytes} bytes)")
            DiagnosticLine("TTS 状态", state.audioDiagnostics.ttsState)
            DiagnosticLine("TTS 提示", state.audioDiagnostics.ttsWarning ?: "无")
            DiagnosticLine("蓝牙通信设备", if (state.audioDiagnostics.bluetoothAvailable) "可用" else "未发现")
            DiagnosticLine("音频错误", state.audioDiagnostics.lastAudioError ?: "无")
            DiagnosticLine(
                "外部 API",
                when {
                    state.mockMode -> "试用模式开启"
                    state.providerConfigErrors.isNotEmpty() -> "配置不完整"
                    else -> "启用"
                }
            )
            DiagnosticLine(
                "联网搜索",
                when {
                    !state.providerSettings.webSearchEnabled -> "关闭"
                    state.mockMode -> "试用模式"
                    state.providerConfigErrors.any { it.field.startsWith("WEB_SEARCH") } -> "配置不完整"
                    else -> "启用"
                }
            )
        }
        item {
            SectionTitle("本地模型")
            Button(
                onClick = viewModel::runLocalEmbeddingSelfTest,
                enabled = !state.localEmbeddingTesting,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (state.localEmbeddingTesting) "Embedding 测试中" else "测试本地 Embedding")
            }
            state.localEmbeddingTestResult?.let {
                Spacer(Modifier.height(8.dp))
                Text(it)
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = viewModel::runLocalSttSelfTest,
                enabled = !state.localSpeechTesting,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (state.localSpeechTesting) "Speech 测试中" else "测试本地 STT")
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = viewModel::runLocalTtsSelfTest,
                enabled = !state.localSpeechTesting,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (state.localSpeechTesting) "Speech 测试中" else "测试当前 TTS 朗读")
            }
            state.localSpeechTestResult?.let {
                Spacer(Modifier.height(8.dp))
                Text(it)
            }
        }
        item {
            SectionTitle("权限")
            state.audioDiagnostics.permissions.forEach { permission ->
                DiagnosticLine(
                    permission.label,
                    if (permission.granted) "已授权 (${permission.requiredOn})" else "未授权 (${permission.requiredOn})"
                )
            }
        }
        item {
            SectionTitle("可用音频设备")
            if (state.audioDiagnostics.availableDevices.isEmpty()) {
                Text("暂无设备")
            } else {
                state.audioDiagnostics.availableDevices.forEach { device ->
                    DiagnosticLine(
                        device.displayLabel,
                        when {
                            state.audioDiagnostics.selectedDeviceId != device.id -> "可选择"
                            state.audioDiagnostics.voiceSessionActive -> "当前路由"
                            else -> "已预选"
                        }
                    )
                }
            }
        }
        item {
            SectionTitle("中文命令")
            Text(state.supportedCommands.joinToString(separator = " / "))
        }
        item {
            SectionTitle("最近 RAG")
            if (state.recentRagEvents.isEmpty()) {
                Text("暂无检索记录")
            } else {
                state.recentRagEvents.forEach { event ->
                    RagEventRow(event, state.allMemories)
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

private fun memorySearchSummary(state: MainUiState): String =
    if (state.memorySearch.isBlank()) {
        "当前显示全部 ${state.visibleMemories.size} 条记忆"
    } else if (state.memorySearch.trim() != state.memorySearchAppliedQuery) {
        "输入关键词后点击搜索"
    } else if (state.visibleMemories.isEmpty()) {
        "没有匹配记忆"
    } else {
        "已搜索“${state.memorySearchAppliedQuery}”，找到 ${state.visibleMemories.size} 条记忆"
    }

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(bottom = 8.dp)
    )
}

@Composable
private fun InlineMetricRow(items: List<Pair<String, String>>) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        items.forEach { (label, value) ->
            Column(modifier = Modifier.weight(1f)) {
                Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(label, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

// TurnRow moved to ui/components/ChatBubble.kt

@Composable
private fun DomainRow(domain: DomainEntity, selected: Boolean, onSelect: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            }
        )
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(domain.name, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(if (selected) "当前" else domain.status, style = MaterialTheme.typography.labelSmall)
            }
            if (domain.learningGoal.isNotBlank()) Text("目标：${domain.learningGoal}")
            if (domain.currentQuestion.isNotBlank()) Text("问题：${domain.currentQuestion}")
            if (domain.keywords.isNotBlank()) {
                Text(
                    "关键词：${domain.keywords}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedButton(
                onClick = onSelect,
                enabled = !selected,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (selected) "已选择" else "切换到这个领域")
            }
        }
    }
}

@Composable
private fun SessionSummaryRow(summary: SessionSummaryEntity) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(summary.title, fontWeight = FontWeight.SemiBold)
            Text(summary.summary)
            if (summary.keyTakeaways.isNotBlank()) {
                Text("关键收获", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                Text(summary.keyTakeaways, style = MaterialTheme.typography.bodySmall)
            }
            if (summary.nextQuestions.isNotBlank()) {
                Text("下一步问题", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                Text(summary.nextQuestions, style = MaterialTheme.typography.bodySmall)
            }
            Text(
                "session=${summary.sessionId.take(8)} · updated=${summary.updatedAt}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun OpenQuestionRow(question: OpenQuestionEntity, viewModel: MainViewModel) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(question.question, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(openQuestionStatusLabel(question.status), style = MaterialTheme.typography.labelSmall)
            }
            Text(
                openQuestionStatusHint(question.status),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            question.sessionId?.let {
                Text(
                    "来源会话 ${it.take(8)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Button(
                onClick = { viewModel.continueFromOpenQuestion(question) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("继续深挖")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (question.status == "resolved") {
                    OutlinedButton(onClick = { viewModel.reopenOpenQuestion(question) }, modifier = Modifier.weight(1f)) {
                        Text("重新打开")
                    }
                } else {
                    OutlinedButton(onClick = { viewModel.markOpenQuestionResolved(question) }, modifier = Modifier.weight(1f)) {
                        Text("标记完成")
                    }
                }
                OutlinedButton(onClick = { viewModel.archiveOpenQuestion(question) }, modifier = Modifier.weight(1f)) {
                    Text("归档")
                }
            }
        }
    }
}

private fun isActionableOpenQuestion(question: OpenQuestionEntity): Boolean =
    question.status != "resolved" && question.status != "archived"

private fun openQuestionStatusRank(status: String): Int =
    when (status) {
        "in_progress" -> 0
        "open" -> 1
        "resolved" -> 2
        "archived" -> 3
        else -> 1
    }

private fun openQuestionStatusLabel(status: String): String =
    when (status) {
        "open" -> "待深挖"
        "in_progress" -> "进行中"
        "resolved" -> "已处理"
        "archived" -> "已归档"
        else -> status.ifBlank { "待深挖" }
    }

private fun openQuestionStatusHint(status: String): String =
    when (status) {
        "in_progress" -> "这个问题已经进入当前学习路径，后续摘要和成果会围绕它沉淀。"
        "resolved" -> "这个问题暂时处理完了；需要继续时可以重新打开。"
        "archived" -> "这个问题已从当前待处理列表移除。"
        else -> "这是下一轮可以继续追问的入口。"
    }

@Composable
private fun OutputArtifactRow(artifact: OutputArtifactEntity, viewModel: MainViewModel) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(artifact.title, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(artifactTypeLabel(artifact.type), style = MaterialTheme.typography.labelSmall)
            }
            Text(
                artifact.content.take(700),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "${artifactStatusLabel(artifact.status)} · 来源会话 ${countCsvValues(artifact.sourceSessionIds)} · 来源记忆 ${countCsvValues(artifact.sourceMemoryIds)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { viewModel.openArtifact(artifact) }, modifier = Modifier.weight(1f)) {
                    Text("打开")
                }
                OutlinedButton(onClick = { viewModel.copyArtifactMarkdown(artifact) }, modifier = Modifier.weight(1f)) {
                    Text("复制")
                }
                OutlinedButton(onClick = { viewModel.exportArtifact(artifact) }, modifier = Modifier.weight(1f)) {
                    Text("导出")
                }
            }
        }
    }
}

private fun artifactTypeLabel(type: String): String =
    when (type) {
        "study_note" -> "学习笔记"
        "question_tree" -> "问题树"
        "industry_map" -> "行业地图"
        "decision_memo" -> "决策备忘录"
        "weekly_review" -> "周复盘"
        "source_summary" -> "资料摘要"
        "article_draft" -> "文章草稿"
        "action_plan" -> "行动计划"
        else -> type.ifBlank { "成果" }
    }

private fun artifactTypeDescription(type: String): String =
    when (type) {
        "study_note" -> "适合阅读、复习和导出到外部笔记。"
        "question_tree" -> "用于组织这个领域从表层到本质的问题结构。"
        "industry_map" -> "用于整理产业链、关键玩家、变量、约束和待验证假设。"
        "decision_memo" -> "用于比较选项、风险、反方观点和下一步判断。"
        "weekly_review" -> "用于把当前领域最近学习沉淀成进展、收获、问题和下周行动。"
        "source_summary" -> "用于把导入资料整理成摘要、关键要点和下一步开放问题。"
        "article_draft" -> "用于把领域学习转成可继续编辑的文章或报告草稿。"
        "action_plan" -> "用于把讨论转成可执行步骤和复盘点。"
        else -> "这是从当前领域学习过程生成的 Markdown 成果。"
    }

private fun artifactStatusLabel(status: String): String =
    when (status) {
        "draft" -> "草稿"
        "edited" -> "已编辑"
        "exported" -> "已导出"
        else -> status.ifBlank { "草稿" }
    }

private fun countCsvValues(value: String): Int =
    value.split(",")
        .map { it.trim() }
        .count { it.isNotBlank() }

@Composable
private fun DiagnosticsCompact(state: MainUiState, viewModel: MainViewModel) {
    SectionTitle("高级诊断")
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DiagnosticLine("当前会话", state.sessionId ?: "未创建")
            DiagnosticLine("音频路由", state.audioDiagnostics.activeRoute)
            DiagnosticLine("语音会话", if (state.audioDiagnostics.voiceSessionActive) "运行中" else "未启动")
            DiagnosticLine("录音状态", "${state.audioDiagnostics.recorderState} (${state.audioDiagnostics.recorderBytes} bytes)")
            DiagnosticLine("TTS 状态", state.audioDiagnostics.ttsState)
            DiagnosticLine("蓝牙通信设备", if (state.audioDiagnostics.bluetoothAvailable) "可用" else "未发现")
            DiagnosticLine("音频错误", state.audioDiagnostics.lastAudioError ?: "无")
            DiagnosticLine("本地崩溃", state.crashReportSummary.label())
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = viewModel::runLocalEmbeddingSelfTest,
                    enabled = !state.localEmbeddingTesting,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("测 Embedding")
                }
                OutlinedButton(
                    onClick = viewModel::runLocalSttSelfTest,
                    enabled = !state.localSpeechTesting,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("测 STT")
                }
            }
            Button(
                onClick = viewModel::runLocalTtsSelfTest,
                enabled = !state.localSpeechTesting,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("测试当前 TTS 朗读")
            }
            OutlinedButton(onClick = viewModel::exportDiagnostics, modifier = Modifier.fillMaxWidth()) {
                Text("导出诊断信息")
            }
            OutlinedButton(onClick = viewModel::exportProblemReport, modifier = Modifier.fillMaxWidth()) {
                Text("导出问题报告")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = viewModel::exportCrashReports, modifier = Modifier.weight(1f)) {
                    Text("导出崩溃日志")
                }
                OutlinedButton(onClick = viewModel::clearCrashReports, modifier = Modifier.weight(1f)) {
                    Text("清空崩溃日志")
                }
            }
            state.localEmbeddingTestResult?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            state.localSpeechTestResult?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            state.crashReportExportResult?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            state.problemReportExportResult?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            state.diagnosticsExportResult?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun PrivacyControls(state: MainUiState, viewModel: MainViewModel) {
    PrivacyDisclosurePanel(state, viewModel, state.providerSettings)
}

@Composable
private fun MemoryDetailCard(
    memory: MemoryCardEntity,
    sourceTurns: List<TurnEntity>,
    pendingDelete: Boolean,
    viewModel: MainViewModel
) {
    SectionTitle("记忆详情")
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(memory.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(memoryTypeLabel(memory.type), style = MaterialTheme.typography.labelMedium)
            }
            Text(memoryUseHint(memory), style = MaterialTheme.typography.bodySmall)
            if (memory.summary.isNotBlank()) Text(memory.summary)
            Text(memory.content)
            InlineMetricRow(
                items = listOf(
                    "置信度" to "%.2f".format(Locale.US, memory.confidence),
                    "关键词" to "${countCsvValues(memory.keywords)}",
                    "主题" to "${countCsvValues(memory.topics)}",
                    "来源" to "${memorySourceCount(memory)}"
                )
            )
            MemoryMetadataLine("关键词", memory.keywords)
            MemoryMetadataLine("主题", memory.topics)
            MemoryMetadataLine("实体", memory.entities)
            memory.projectTag?.takeIf { it.isNotBlank() }?.let { MemoryMetadataLine("项目", it) }
            Text(
                "来源：${memory.sourceTurnIds.ifBlank { memory.sourceTurnId.orEmpty() }.ifBlank { "手动创建" }}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "索引：${memory.embeddingStatus} · 更新：${memory.updatedAt}${memory.lastUsedAt?.let { " · 最近调用：$it" }.orEmpty()}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { viewModel.continueFromMemory(memory) }, modifier = Modifier.weight(1f)) {
                    Text("基于记忆继续问")
                }
                OutlinedButton(onClick = { viewModel.editMemoryCard(memory) }, modifier = Modifier.weight(1f)) {
                    Text("编辑")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { viewModel.toggleMemoryContext(memory) }, modifier = Modifier.weight(1f)) {
                    Text("加入当前背景")
                }
                OutlinedButton(onClick = { viewModel.toggleMemoryExportSelection(memory) }, modifier = Modifier.weight(1f)) {
                    Text("选为导出")
                }
            }
            if (sourceTurns.isNotEmpty()) {
                HorizontalDivider()
                Text("来源原始对话", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                sourceTurns.take(8).forEach { turn ->
                    Text(
                        "${turn.role}: ${turn.content.trim().replace(Regex("\\s+"), " ").take(220)}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (sourceTurns.size > 8) {
                    Text("还有 ${sourceTurns.size - 8} 条来源对话，可在导出时选择包含。", style = MaterialTheme.typography.labelSmall)
                }
            } else if (memorySourceCount(memory) > 0) {
                Text("来源对话未加载或不在本机；导出时仍会保留来源 turn 信息。", style = MaterialTheme.typography.bodySmall)
            }
            if (memory.type == "source") {
                Button(
                    onClick = { viewModel.generateStudyPlanFromMaterial(memory) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("生成资料摘要和问题")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { viewModel.toggleMemoryPinned(memory) }, modifier = Modifier.weight(1f)) {
                    Text(if (memory.userPinned) "取消置顶" else "置顶")
                }
                OutlinedButton(onClick = viewModel::closeMemoryDetail, modifier = Modifier.weight(1f)) {
                    Text("关闭")
                }
            }
            if (pendingDelete) {
                Text("确认删除后，这条长期记忆不会再被未来回答调用。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { viewModel.confirmDeleteMemoryCard(memory) }, modifier = Modifier.weight(1f)) {
                        Text("确认删除")
                    }
                    OutlinedButton(onClick = viewModel::cancelDeleteMemoryCard, modifier = Modifier.weight(1f)) {
                        Text("取消")
                    }
                }
            } else {
                OutlinedButton(onClick = { viewModel.requestDeleteMemoryCard(memory) }, modifier = Modifier.fillMaxWidth()) {
                    Text("删除记忆")
                }
            }
        }
    }
}

@Composable
private fun MemoryMetadataLine(label: String, value: String) {
    if (value.isNotBlank()) {
        Text("$label：$value", style = MaterialTheme.typography.bodySmall)
    }
}

private fun memoryTypeLabel(type: String): String =
    when (type) {
        "concept" -> "概念"
        "conclusion" -> "结论"
        "question" -> "问题"
        "method" -> "方法"
        "source" -> "资料"
        "task" -> "待办"
        "preference" -> "偏好"
        "conversation" -> "对话"
        "project" -> "项目"
        "long_term" -> "长期"
        "note" -> "笔记"
        else -> type.ifBlank { "记忆" }
    }

private fun memoryUseHint(memory: MemoryCardEntity): String =
    if (memory.userPinned) {
        "置顶记忆在搜索和手动选择时更容易被看到。"
    } else {
        "只有当你打开、选择或明确调用相关记忆时，它才会进入对话背景。"
    }

private fun memorySourceCount(memory: MemoryCardEntity): Int {
    val sourceTurns = countCsvValues(memory.sourceTurnIds)
    return when {
        sourceTurns > 0 -> sourceTurns
        !memory.sourceTurnId.isNullOrBlank() -> 1
        else -> 0
    }
}

@Composable
private fun MemoryCardRow(
    memory: MemoryCardEntity,
    viewModel: MainViewModel,
    inContext: Boolean = false,
    selectedForExport: Boolean = false
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(memory.title, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(if (memory.userPinned) "置顶" else memoryTypeLabel(memory.type), style = MaterialTheme.typography.labelSmall)
            }
            if (memory.summary.isNotBlank()) Text(memory.summary)
            Text(memory.content.take(360))
            if (memory.keywords.isNotBlank()) Text("关键词：${memory.keywords}", style = MaterialTheme.typography.bodySmall)
            Text(
                "${memoryUseHint(memory)} · 更新 ${memory.updatedAt}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { viewModel.openMemoryCard(memory) }, modifier = Modifier.weight(1f)) {
                    Text("打开")
                }
                OutlinedButton(onClick = { viewModel.continueFromMemory(memory) }, modifier = Modifier.weight(1f)) {
                    Text("继续问")
                }
                OutlinedButton(onClick = { viewModel.toggleMemoryContext(memory) }, modifier = Modifier.weight(1f)) {
                    Text(if (inContext) "移出背景" else "作背景")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { viewModel.toggleMemoryExportSelection(memory) }, modifier = Modifier.weight(1f)) {
                    Text(if (selectedForExport) "取消导出" else "选为导出")
                }
                OutlinedButton(onClick = { viewModel.toggleMemoryPinned(memory) }, modifier = Modifier.weight(1f)) {
                    Text(if (memory.userPinned) "取消置顶" else "置顶")
                }
            }
        }
    }
}

@Composable
private fun ProviderRow(kind: String, provider: String) {
    DiagnosticLine(kind, provider)
}

@Composable
private fun DiagnosticLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, fontWeight = FontWeight.SemiBold)
        Text(value)
    }
}

@Composable
private fun RagEventRow(event: RagEventEntity, memories: List<MemoryCardEntity>) {
    val scopeDomain = event.strategy.substringAfter("domain_hybrid_fts_cosine:", missingDelimiterValue = "")
    val memoryIds = event.selectedMemoryIds.extractRagMemoryIds()
    val selectedMemories = memoryIds.mapNotNull { id -> memories.firstOrNull { it.id == id } }
    val hasCrossDomainHit = scopeDomain.isNotBlank() && selectedMemories.any { it.domainId != scopeDomain }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(ragStrategyLabel(event.strategy), fontWeight = FontWeight.SemiBold)
                Text(if (scopeDomain.isBlank()) "全部领域" else "领域 ${scopeDomain.take(12)}", style = MaterialTheme.typography.labelSmall)
            }
            Text("查询：${event.query.take(120)}", style = MaterialTheme.typography.bodySmall)
            Text(
                "命中 ${memoryIds.size} 条记忆${if (selectedMemories.isEmpty() && memoryIds.isNotEmpty()) "，部分记忆已不在当前活跃列表" else ""}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            selectedMemories.take(4).forEach { memory ->
                Text(
                    "· ${memory.title} / ${memory.domainId}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (scopeDomain.isNotBlank() && memory.domainId != scopeDomain) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
            if (hasCrossDomainHit) {
                Text(
                    "警告：这次检索命中了其他领域记忆，需要检查 RAG 过滤。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

private fun ragStrategyLabel(strategy: String): String =
    when {
        strategy.startsWith("domain_hybrid_fts_cosine:") -> "领域内混合检索"
        strategy == "hybrid_fts_cosine" -> "全库混合检索"
        else -> strategy.ifBlank { "检索" }
    }

private fun String.extractRagMemoryIds(): List<String> =
    Regex("\"([^\"]+)\"").findAll(this).map { it.groupValues[1] }.toList()

