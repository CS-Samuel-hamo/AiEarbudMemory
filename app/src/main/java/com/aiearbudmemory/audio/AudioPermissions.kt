package com.aiearbudmemory.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

object AudioPermissions {
    fun runtimePermissionsForVoiceSession(): Array<String> =
        buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()

    fun hasRequiredRuntimePermissions(context: Context): Boolean =
        runtimePermissionsForVoiceSession().all { permission ->
            context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        }

    fun snapshot(context: Context): List<AudioPermissionStatus> =
        buildList {
            add(
                AudioPermissionStatus(
                    name = Manifest.permission.RECORD_AUDIO,
                    label = "RECORD_AUDIO",
                    granted = context.hasPermission(Manifest.permission.RECORD_AUDIO),
                    requiredOn = "All Android versions"
                )
            )
            add(
                AudioPermissionStatus(
                    name = Manifest.permission.MODIFY_AUDIO_SETTINGS,
                    label = "MODIFY_AUDIO_SETTINGS",
                    granted = context.hasPermission(Manifest.permission.MODIFY_AUDIO_SETTINGS),
                    requiredOn = "All Android versions"
                )
            )
            add(
                AudioPermissionStatus(
                    name = Manifest.permission.BLUETOOTH_CONNECT,
                    label = "BLUETOOTH_CONNECT",
                    granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                        context.hasPermission(Manifest.permission.BLUETOOTH_CONNECT),
                    requiredOn = "Android 12+"
                )
            )
            add(
                AudioPermissionStatus(
                    name = Manifest.permission.POST_NOTIFICATIONS,
                    label = "POST_NOTIFICATIONS",
                    granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                        context.hasPermission(Manifest.permission.POST_NOTIFICATIONS),
                    requiredOn = "Android 13+"
                )
            )
            add(
                AudioPermissionStatus(
                    name = Manifest.permission.FOREGROUND_SERVICE_MICROPHONE,
                    label = "FOREGROUND_SERVICE_MICROPHONE",
                    granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
                        context.hasPermission(Manifest.permission.FOREGROUND_SERVICE_MICROPHONE),
                    requiredOn = "Android 14+"
                )
            )
        }

    private fun Context.hasPermission(permission: String): Boolean =
        checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
}

