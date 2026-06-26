package com.aiearbudmemory.audio

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.session.MediaSession
import android.os.Build
import android.util.Log
import android.view.KeyEvent
import com.aiearbudmemory.diagnostics.AiEarbudLog

/**
 * Listens for Bluetooth headset button presses (KEYCODE_HEADSETHOOK)
 * and triggers a callback to toggle the voice session.
 */
class HeadsetButtonController(private val context: Context) {

    private var mediaSession: MediaSession? = null
    private var onToggle: (() -> Unit)? = null

    /** Start listening for headset button events. */
    fun start(listener: () -> Unit) {
        onToggle = listener
        try {
            val session = MediaSession(context, TAG).apply {
                setCallback(object : MediaSession.Callback() {
                    override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                        val handled = handleMediaButton(mediaButtonIntent)
                        if (handled) return true
                        return super.onMediaButtonEvent(mediaButtonIntent)
                    }
                })
                isActive = true
            }
            mediaSession = session
            Log.i(AiEarbudLog.AUDIO_ROUTE, "headset_button_controller_started")
        } catch (e: Exception) {
            Log.w(AiEarbudLog.AUDIO_ROUTE, "headset_button_controller_failed error=${e.message}")
        }
    }

    /** Stop listening and release the media session. */
    fun stop() {
        mediaSession?.isActive = false
        mediaSession?.release()
        mediaSession = null
        onToggle = null
    }

    private fun handleMediaButton(intent: android.content.Intent): Boolean {
        val event = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT)
        }
        if (event == null) return false
        if (event.action != KeyEvent.ACTION_DOWN) return false

        return when (event.keyCode) {
            KeyEvent.KEYCODE_HEADSETHOOK -> {
                Log.i(AiEarbudLog.AUDIO_ROUTE, "headset_button_pressed")
                onToggle?.invoke()
                true
            }
            else -> false
        }
    }

    companion object {
        private const val TAG = "HeadsetButton"
    }
}
