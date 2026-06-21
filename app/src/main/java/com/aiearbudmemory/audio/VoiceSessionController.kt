package com.aiearbudmemory.audio

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.aiearbudmemory.conversation.ConversationService
import com.aiearbudmemory.diagnostics.AiEarbudLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class VoiceSessionController(
    private val context: Context,
    private val routeManager: AudioRouteManager = AudioRouteManager(context),
    private val recorder: PushToTalkRecorder,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) {
    private var ttsStateLabel: String = "Android 系统 TTS"
    private var ttsWarning: String? = null
    private val _diagnostics = MutableStateFlow(buildDiagnostics())
    val diagnostics: StateFlow<AudioDiagnostics> = _diagnostics.asStateFlow()
    private var controllerError: String? = null

    init {
        scope.launch {
            routeManager.state.collect { publishDiagnostics() }
        }
        scope.launch {
            recorder.state.collect { publishDiagnostics() }
        }
    }

    fun requestStartVoiceSession() {
        controllerError = null
        val intent = Intent(context, ConversationService::class.java)
            .setAction(ConversationService.ACTION_START)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }.onSuccess {
            Log.i(AiEarbudLog.AUDIO_ROUTE, "foreground_service_start_requested")
        }.onFailure { error ->
            controllerError = "语音服务启动失败：${error.safeMessage()}"
            Log.w(AiEarbudLog.AUDIO_ROUTE, "foreground_service_start_failed error=${error.safeMessage()}", error)
        }
        publishDiagnostics()
    }

    fun requestStopVoiceSession() {
        runCatching {
            context.startService(
                Intent(context, ConversationService::class.java)
                    .setAction(ConversationService.ACTION_STOP)
            )
        }.onFailure { error ->
            controllerError = "语音服务停止失败：${error.safeMessage()}"
            Log.w(AiEarbudLog.AUDIO_ROUTE, "foreground_service_stop_failed error=${error.safeMessage()}", error)
        }
        publishDiagnostics()
    }

    fun startVoiceSessionFromService(): Boolean {
        controllerError = null
        val ok = routeManager.startSession()
        if (!ok) controllerError = routeManager.state.value.lastError ?: "音频路由启动失败"
        if (ok) schedulePostStartRouteRefresh()
        publishDiagnostics()
        return ok
    }

    fun stopVoiceSessionFromService() {
        routeManager.stopSession()
        publishDiagnostics()
    }

    fun reportVoiceSessionError(message: String, error: Throwable? = null) {
        controllerError = message
        if (error == null) {
            Log.w(AiEarbudLog.AUDIO_ROUTE, "voice_session_error message=$message")
        } else {
            Log.w(AiEarbudLog.AUDIO_ROUTE, "voice_session_error message=$message error=${error.safeMessage()}", error)
        }
        publishDiagnostics()
    }

    fun refresh() {
        routeManager.refreshDevices()
        publishDiagnostics()
    }

    fun selectDevice(deviceId: Int?) {
        routeManager.setPreferredDevice(deviceId)
        publishDiagnostics()
    }

    fun selectBluetoothDevice(): Boolean {
        val ok = routeManager.selectBluetoothDevice()
        publishDiagnostics()
        return ok
    }

    fun selectPhoneDevice(): Boolean {
        val ok = routeManager.selectPhoneDevice()
        publishDiagnostics()
        return ok
    }

    fun startPushToTalk(): Boolean {
        val ok = recorder.start()
        publishDiagnostics()
        return ok
    }

    fun startAutoListening(): Boolean {
        val ok = recorder.start(autoStopOnSilence = true)
        publishDiagnostics()
        return ok
    }

    suspend fun stopPushToTalk() =
        recorder.stop().also { publishDiagnostics() }

    suspend fun waitForAutoListeningResult() =
        recorder.waitUntilStoppedAndCollect().also { publishDiagnostics() }

    fun isRecording(): Boolean = recorder.isRecording()

    fun latestDiagnostics(): AudioDiagnostics =
        buildDiagnostics()

    fun updateTtsRouteDiagnostics(label: String, warning: String?) {
        ttsStateLabel = label
        ttsWarning = warning
        publishDiagnostics()
    }

    private fun publishDiagnostics() {
        _diagnostics.value = buildDiagnostics()
    }

    private fun schedulePostStartRouteRefresh() {
        scope.launch {
            listOf(500L, 1500L, 3000L).forEach { delayMs ->
                delay(delayMs)
                routeManager.refreshDevices()
                publishDiagnostics()
            }
        }
    }

    private fun buildDiagnostics(): AudioDiagnostics {
        val route = routeManager.state.value
        val recorderState = recorder.state.value
        val permissions = AudioPermissions.snapshot(context)
        return AudioDiagnostics(
            voiceSessionActive = route.active,
            mode = audioModeLabel(route.currentMode),
            activeRoute = route.selectedRoute,
            selectedDeviceId = route.selectedDeviceId,
            availableDevices = route.availableDevices,
            bluetoothAvailable = route.availableDevices.any { it.isBluetoothCommunication },
            recorderState = recorderState.state,
            recorderBytes = recorderState.capturedBytes,
            ttsState = ttsStateLabel,
            ttsWarning = ttsWarning,
            permissions = permissions,
            lastAudioError = listOfNotNull(controllerError, route.lastError, recorderState.lastError).firstOrNull()
        )
    }
}

class AudioDiagnosticsRepository(
    private val voiceSessionController: VoiceSessionController
) {
    val diagnostics: StateFlow<AudioDiagnostics> = voiceSessionController.diagnostics

    fun snapshot(): AudioDiagnostics = voiceSessionController.latestDiagnostics()

    fun refresh() = voiceSessionController.refresh()
}

private fun audioModeLabel(mode: Int): String =
    when (mode) {
        android.media.AudioManager.MODE_NORMAL -> "MODE_NORMAL"
        android.media.AudioManager.MODE_RINGTONE -> "MODE_RINGTONE"
        android.media.AudioManager.MODE_IN_CALL -> "MODE_IN_CALL"
        android.media.AudioManager.MODE_IN_COMMUNICATION -> "MODE_IN_COMMUNICATION"
        else -> "MODE_$mode"
    }

private fun Throwable.safeMessage(): String =
    (message ?: this::class.java.simpleName).take(180)

