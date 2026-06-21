package com.aiearbudmemory

import com.aiearbudmemory.audio.AudioDeviceDescriptor
import com.aiearbudmemory.audio.AudioRouteSelector
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioRouteSelectorTest {
    @Test
    fun prefersExplicitDeviceWhenAvailable() {
        val devices = listOf(
            AudioDeviceDescriptor(1, "Phone speaker", "Built-in speaker", false),
            AudioDeviceDescriptor(2, "Earbuds", "Bluetooth SCO", true)
        )

        val selected = AudioRouteSelector.choose(devices, preferredDeviceId = 1)

        assertEquals(1, selected?.id)
    }

    @Test
    fun prefersBluetoothCommunicationDeviceByDefault() {
        val devices = listOf(
            AudioDeviceDescriptor(1, "Phone speaker", "Built-in speaker", false),
            AudioDeviceDescriptor(2, "Earbuds", "Bluetooth SCO", true)
        )

        val selected = AudioRouteSelector.choose(devices, preferredDeviceId = null)

        assertEquals(2, selected?.id)
    }
}

