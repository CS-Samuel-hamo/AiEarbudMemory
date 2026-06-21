package com.aiearbudmemory.audio

data class AudioDeviceDescriptor(
    val id: Int,
    val label: String,
    val typeLabel: String,
    val isBluetoothCommunication: Boolean
) {
    val displayLabel: String
        get() = "$label · $typeLabel"
}

data class AudioPermissionStatus(
    val name: String,
    val label: String,
    val granted: Boolean,
    val requiredOn: String
)

data class RecorderDiagnostics(
    val state: String = "Idle",
    val capturedBytes: Int = 0,
    val lastError: String? = null
)

data class TtsDiagnostics(
    val state: String = "Not initialized",
    val lastUtterance: String? = null,
    val lastError: String? = null
)

data class AudioDiagnostics(
    val voiceSessionActive: Boolean = false,
    val mode: String = "Phase B voice foundation",
    val activeRoute: String = "Not selected",
    val selectedDeviceId: Int? = null,
    val availableDevices: List<AudioDeviceDescriptor> = emptyList(),
    val bluetoothAvailable: Boolean = false,
    val recorderState: String = "Idle",
    val recorderBytes: Int = 0,
    val ttsState: String = "Not initialized",
    val ttsWarning: String? = null,
    val permissions: List<AudioPermissionStatus> = emptyList(),
    val lastAudioError: String? = null,
    val note: String = "Bluetooth routing uses Android communication audio APIs."
)

data class AudioRouteSnapshot(
    val active: Boolean,
    val previousMode: Int?,
    val currentMode: Int,
    val selectedDeviceId: Int?,
    val selectedRoute: String,
    val availableDevices: List<AudioDeviceDescriptor>,
    val lastError: String?
)

