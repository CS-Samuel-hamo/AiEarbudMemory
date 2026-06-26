package com.aiearbudmemory.audio

import android.media.ToneGenerator
import android.media.AudioManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Plays short auditory cues for voice session state changes.
 * Uses Android ToneGenerator so no audio asset files are needed.
 */
object VoiceSoundFeedback {
    private var generator: ToneGenerator? = null

    private fun ensureGenerator(): ToneGenerator {
        return generator ?: synchronized(this) {
            generator ?: ToneGenerator(AudioManager.STREAM_NOTIFICATION, 60).also { generator = it }
        }
    }

    /** Short rising tone — voice recording has started. */
    suspend fun playStartTone() = withContext(Dispatchers.IO) {
        try {
            val g = ensureGenerator()
            g.startTone(ToneGenerator.TONE_PROP_ACK, 150)
        } catch (_: Exception) { /* best-effort */ }
    }

    /** Short descending tone — voice recording has stopped. */
    suspend fun playStopTone() = withContext(Dispatchers.IO) {
        try {
            val g = ensureGenerator()
            g.startTone(ToneGenerator.TONE_PROP_NACK, 200)
        } catch (_: Exception) { /* best-effort */ }
    }

    /** Double beep — processing is complete / reply is ready. */
    suspend fun playDoneTone() = withContext(Dispatchers.IO) {
        try {
            val g = ensureGenerator()
            g.startTone(ToneGenerator.TONE_PROP_ACK, 100)
            Thread.sleep(120)
            g.startTone(ToneGenerator.TONE_PROP_ACK, 150)
        } catch (_: Exception) { /* best-effort */ }
    }

    /** Release resources. */
    fun release() {
        synchronized(this) {
            generator?.release()
            generator = null
        }
    }
}
