package com.aiearbudmemory.audio

object AudioRouteSelector {
    fun choose(
        devices: List<AudioDeviceDescriptor>,
        preferredDeviceId: Int?
    ): AudioDeviceDescriptor? =
        preferredDeviceId
            ?.let { id -> devices.firstOrNull { it.id == id } }
            ?: devices.firstOrNull { it.isBluetoothCommunication }
            ?: devices.firstOrNull { it.typeLabel.contains("earpiece", ignoreCase = true) }
            ?: devices.firstOrNull { it.typeLabel.contains("speaker", ignoreCase = true) }
            ?: devices.firstOrNull()
}

