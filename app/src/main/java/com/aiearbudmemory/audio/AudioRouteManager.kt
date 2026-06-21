package com.aiearbudmemory.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.util.Log
import com.aiearbudmemory.diagnostics.AiEarbudLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AudioRouteManager(
    private val context: Context,
    private val audioManager: AudioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
) {
    private var previousMode: Int? = null
    private var preferredDeviceId: Int? = null
    private val _state = MutableStateFlow(
        snapshot(
            active = false,
            selectedDeviceId = null
        )
    )
    val state: StateFlow<AudioRouteSnapshot> = _state.asStateFlow()

    fun refreshDevices() {
        Log.d(AiEarbudLog.AUDIO_ROUTE, "refresh active=${_state.value.active} preferred=$preferredDeviceId")
        if (_state.value.active && preferredDeviceId == null) {
            applyCurrentPreference(reason = "refresh")
        } else {
            _state.value = snapshot(
                active = _state.value.active,
                selectedDeviceId = preferredDeviceId ?: _state.value.selectedDeviceId,
                lastError = _state.value.lastError
            )
        }
    }

    fun setPreferredDevice(deviceId: Int?) {
        Log.d(AiEarbudLog.AUDIO_ROUTE, "preferred_device id=$deviceId active=${_state.value.active}")
        preferredDeviceId = deviceId
        if (_state.value.active) {
            selectDevice(deviceId)
        } else {
            _state.value = snapshot(active = false, selectedDeviceId = deviceId)
        }
    }

    fun startSession(): Boolean {
        return runCatching {
            if (previousMode == null) previousMode = audioManager.mode
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            val permissionWarning = if (!canUseBluetoothApis()) {
                "缺少 BLUETOOTH_CONNECT 权限，已退回手机通信路由。"
            } else {
                null
            }
            val selection = if (permissionWarning == null) selectBestDevice() else RouteSelection(null, null)
            val modeWarning = if (audioManager.mode != AudioManager.MODE_IN_COMMUNICATION) {
                "系统未进入通信音频模式，请确认 MODIFY_AUDIO_SETTINGS 权限和系统通话音频策略。"
            } else {
                null
            }
            _state.value = snapshot(
                active = true,
                selectedDeviceId = selection.device?.id,
                selectedRoute = selection.device?.displayLabel ?: "Phone route",
                lastError = selection.warning ?: permissionWarning ?: modeWarning
            )
            Log.i(
                AiEarbudLog.AUDIO_ROUTE,
                "session_start ok=true previousMode=$previousMode currentMode=${audioManager.mode} selected=${selection.device?.displayLabel ?: "phone"} warning=${selection.warning ?: permissionWarning ?: modeWarning ?: "none"}"
            )
            true
        }.getOrElse { error ->
            _state.value = snapshot(active = false, lastError = error.message ?: "启动音频路由失败")
            Log.w(AiEarbudLog.AUDIO_ROUTE, "session_start ok=false error=${error.safeMessage()}", error)
            false
        }
    }

    fun selectDevice(deviceId: Int?): Boolean {
        preferredDeviceId = deviceId
        if (!_state.value.active) {
            _state.value = snapshot(active = false, selectedDeviceId = deviceId)
            return true
        }
        return applyCurrentPreference(reason = "select_device", requestedDeviceId = deviceId)
    }

    fun selectBluetoothDevice(): Boolean {
        val bluetooth = availableDevices().firstOrNull { it.isBluetoothCommunication }
        if (bluetooth == null) {
            _state.value = snapshot(
                active = _state.value.active,
                selectedDeviceId = preferredDeviceId ?: _state.value.selectedDeviceId,
                lastError = "未发现蓝牙通信设备，请确认耳机已连接通话音频。"
            )
            Log.w(AiEarbudLog.AUDIO_ROUTE, "select_bluetooth failed reason=no_bluetooth_device")
            return false
        }
        Log.i(AiEarbudLog.AUDIO_ROUTE, "select_bluetooth requested=${bluetooth.displayLabel}")
        return selectDevice(bluetooth.id)
    }

    fun selectPhoneDevice(): Boolean {
        val phone = availableDevices().firstOrNull { it.typeLabel.contains("earpiece", ignoreCase = true) }
            ?: availableDevices().firstOrNull { it.typeLabel.contains("speaker", ignoreCase = true) }
            ?: availableDevices().firstOrNull { !it.isBluetoothCommunication }
        if (phone == null) {
            _state.value = snapshot(
                active = _state.value.active,
                selectedDeviceId = preferredDeviceId ?: _state.value.selectedDeviceId,
                lastError = "未发现手机通信设备。"
            )
            Log.w(AiEarbudLog.AUDIO_ROUTE, "select_phone failed reason=no_phone_device")
            return false
        }
        Log.i(AiEarbudLog.AUDIO_ROUTE, "select_phone requested=${phone.displayLabel}")
        return selectDevice(phone.id)
    }

    fun stopSession() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && canUseBluetoothApis()) {
                audioManager.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                audioManager.stopBluetoothSco()
                @Suppress("DEPRECATION")
                audioManager.isBluetoothScoOn = false
            }
            previousMode?.let { audioManager.mode = it }
        }.onFailure { error ->
            _state.value = snapshot(active = false, lastError = error.message ?: "停止音频路由失败")
            previousMode = null
            Log.w(AiEarbudLog.AUDIO_ROUTE, "session_stop failed error=${error.safeMessage()}", error)
            return
        }
        Log.i(AiEarbudLog.AUDIO_ROUTE, "session_stop ok=true restoredMode=${audioManager.mode}")
        previousMode = null
        _state.value = snapshot(active = false, lastError = null)
    }

    private fun applyCurrentPreference(
        reason: String,
        requestedDeviceId: Int? = preferredDeviceId
    ): Boolean =
        runCatching {
            val selection = selectBestDevice(requestedDeviceId)
            _state.value = snapshot(
                active = true,
                selectedDeviceId = selection.device?.id,
                selectedRoute = selection.device?.displayLabel ?: "Phone route",
                lastError = selection.warning
            )
            Log.i(
                AiEarbudLog.AUDIO_ROUTE,
                "$reason requested=$requestedDeviceId selected=${selection.device?.displayLabel ?: "phone"} warning=${selection.warning ?: "none"}"
            )
            true
        }.getOrElse { error ->
            _state.value = snapshot(active = true, lastError = error.message ?: "切换音频设备失败")
            Log.w(AiEarbudLog.AUDIO_ROUTE, "$reason failed requested=$requestedDeviceId error=${error.safeMessage()}", error)
            false
        }

    private fun selectBestDevice(requestedDeviceId: Int? = preferredDeviceId): RouteSelection {
        val devices = availableDevices()
        val selected = AudioRouteSelector.choose(devices, requestedDeviceId)
        val info = selected?.let { descriptor ->
            communicationDeviceInfos().firstOrNull { it.id == descriptor.id }
        }
        if (info == null) return RouteSelection(null, null)
        val selectedDevice = selected
        val applied = applyDevice(info)
        if (applied) return RouteSelection(selectedDevice, null)

        val fallback = devices.firstOrNull { !it.isBluetoothCommunication && it.id != selectedDevice.id }
        val fallbackInfo = fallback?.let { descriptor ->
            communicationDeviceInfos().firstOrNull { it.id == descriptor.id }
        }
        if (fallbackInfo != null && applyDevice(fallbackInfo)) {
            return RouteSelection(
                device = fallback,
                warning = "系统拒绝切换到 ${selectedDevice.displayLabel}，已退回 ${fallback.displayLabel}。"
            )
        }
        return RouteSelection(
            device = selectedDevice,
            warning = "系统拒绝切换到 ${selectedDevice.displayLabel}，将继续使用系统默认通信路由。"
        )
    }

    private fun applyDevice(deviceInfo: AudioDeviceInfo): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val ok = audioManager.setCommunicationDevice(deviceInfo)
            Log.d(AiEarbudLog.AUDIO_ROUTE, "apply_device api=setCommunicationDevice id=${deviceInfo.id} type=${deviceInfo.typeLabel()} ok=$ok")
            ok
        } else if (deviceInfo.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
            @Suppress("DEPRECATION")
            audioManager.startBluetoothSco()
            @Suppress("DEPRECATION")
            audioManager.isBluetoothScoOn = true
            Log.d(AiEarbudLog.AUDIO_ROUTE, "apply_device api=startBluetoothSco id=${deviceInfo.id} type=${deviceInfo.typeLabel()} ok=true")
            true
        } else {
            Log.d(AiEarbudLog.AUDIO_ROUTE, "apply_device api=legacy_default id=${deviceInfo.id} type=${deviceInfo.typeLabel()} ok=true")
            true
        }
    }

    private fun snapshot(
        active: Boolean,
        selectedDeviceId: Int? = _state.value.selectedDeviceId,
        selectedRoute: String? = null,
        lastError: String? = null
    ): AudioRouteSnapshot {
        val devices = if (canUseBluetoothApis()) availableDevices() else emptyList()
        val selected = AudioRouteSelector.choose(
            devices = devices,
            preferredDeviceId = selectedDeviceId ?: preferredDeviceId
        )
        val resolvedDeviceId = selected?.id
        val resolvedRoute = selectedRoute ?: when {
            active -> selected?.displayLabel ?: "Phone route"
            selected != null -> "未启动（已预选：${selected.displayLabel}）"
            else -> "Not selected"
        }
        return AudioRouteSnapshot(
            active = active,
            previousMode = previousMode,
            currentMode = audioManager.mode,
            selectedDeviceId = resolvedDeviceId,
            selectedRoute = resolvedRoute,
            availableDevices = devices,
            lastError = lastError
        )
    }

    private fun availableDevices(): List<AudioDeviceDescriptor> =
        communicationDeviceInfos()
            .distinctBy { it.id }
            .map { info ->
                AudioDeviceDescriptor(
                    id = info.id,
                    label = info.displayLabel(),
                    typeLabel = info.typeLabel(),
                    isBluetoothCommunication = info.isBluetoothCommunication()
                )
            }

    private fun communicationDeviceInfos(): List<AudioDeviceInfo> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audioManager.availableCommunicationDevices
        } else {
            audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS or AudioManager.GET_DEVICES_OUTPUTS)
                .filter { info ->
                    info.type in setOf(
                        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
                        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
                        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                        AudioDeviceInfo.TYPE_WIRED_HEADSET,
                        AudioDeviceInfo.TYPE_USB_HEADSET
                    )
                }
        }

    private fun canUseBluetoothApis(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
}

private data class RouteSelection(
    val device: AudioDeviceDescriptor?,
    val warning: String?
)

private fun Throwable.safeMessage(): String =
    (message ?: this::class.java.simpleName).take(160)

private fun AudioDeviceInfo.displayLabel(): String =
    productName?.toString()?.takeIf { it.isNotBlank() } ?: typeLabel()

private fun AudioDeviceInfo.typeLabel(): String =
    when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Built-in earpiece"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Built-in speaker"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth SCO"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired headset"
        AudioDeviceInfo.TYPE_USB_HEADSET -> "USB headset"
        else -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && type == AudioDeviceInfo.TYPE_BLE_HEADSET) {
            "Bluetooth LE headset"
        } else {
            "Audio device $type"
        }
    }

private fun AudioDeviceInfo.isBluetoothCommunication(): Boolean =
    type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && type == AudioDeviceInfo.TYPE_BLE_HEADSET)

