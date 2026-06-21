package com.aiearbudmemory.conversation

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import com.aiearbudmemory.R
import com.aiearbudmemory.app.AiEarbudMemoryApplication
import com.aiearbudmemory.diagnostics.AiEarbudLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class ConversationService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action ?: ACTION_START) {
            ACTION_START -> {
                val foregroundStarted = runCatching {
                    startForegroundCompat()
                }.onFailure { error ->
                    appContainer.voiceSessionController.reportVoiceSessionError(
                        message = "前台语音服务启动失败：${error.safeMessage()}",
                        error = error
                    )
                    Log.w(AiEarbudLog.AUDIO_ROUTE, "service_start_foreground_failed error=${error.safeMessage()}", error)
                    stopSelf(startId)
                }.isSuccess
                if (!foregroundStarted) return START_NOT_STICKY
                scope.launch {
                    val ok = appContainer.voiceSessionController.startVoiceSessionFromService()
                    Log.i(AiEarbudLog.AUDIO_ROUTE, "service_start_route ok=$ok")
                }
            }

            ACTION_STOP -> {
                scope.launch {
                    appContainer.voiceSessionController.stopVoiceSessionFromService()
                    stopForegroundCompat()
                    stopSelf()
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        appContainer.voiceSessionController.stopVoiceSessionFromService()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private val appContainer
        get() = (application as AiEarbudMemoryApplication).container

    private fun startForegroundCompat() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    private fun buildNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setSmallIcon(R.drawable.ic_stat_mic)
            .setContentTitle("AiEarbudMemory 语音会话")
            .setContentText("耳机助手保持监听；停顿后自动发送，可回到 App 打断或结束。")
            .setOngoing(true)
            .build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Voice session",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Active voice session and microphone foreground service"
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        const val ACTION_START = "com.aiearbudmemory.action.START_VOICE_SESSION"
        const val ACTION_STOP = "com.aiearbudmemory.action.STOP_VOICE_SESSION"
        private const val CHANNEL_ID = "voice_session"
        private const val NOTIFICATION_ID = 1001
    }
}

private fun Throwable.safeMessage(): String =
    (message ?: this::class.java.simpleName).take(180)

