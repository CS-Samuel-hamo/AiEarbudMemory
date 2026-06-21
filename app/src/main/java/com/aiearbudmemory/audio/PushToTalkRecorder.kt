package com.aiearbudmemory.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import android.util.Log
import com.aiearbudmemory.diagnostics.AiEarbudLog
import com.aiearbudmemory.providers.AudioSource
import java.io.ByteArrayOutputStream
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PushToTalkRecorder(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val _state = MutableStateFlow(RecorderDiagnostics())
    val state: StateFlow<RecorderDiagnostics> = _state.asStateFlow()

    private var audioRecord: AudioRecord? = null
    private var readJob: Job? = null
    private var output: ByteArrayOutputStream? = null
    @Volatile private var recording = false
    @Volatile private var autoStopReason: String? = null

    fun start(autoStopOnSilence: Boolean = false): Boolean {
        Log.d(AiEarbudLog.RECORDER, "start requested")
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            _state.value = RecorderDiagnostics(state = "Permission missing", lastError = "缺少 RECORD_AUDIO 权限")
            Log.w(AiEarbudLog.RECORDER, "start denied reason=RECORD_AUDIO_missing")
            return false
        }
        if (recording) {
            Log.d(AiEarbudLog.RECORDER, "start ignored reason=already_recording")
            return true
        }

        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuffer <= 0) {
            _state.value = RecorderDiagnostics(state = "Error", lastError = "无法创建录音缓冲区")
            Log.w(AiEarbudLog.RECORDER, "start failed reason=invalid_min_buffer value=$minBuffer")
            return false
        }

        return runCatching {
            @Suppress("DEPRECATION")
            val recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuffer * 2
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                error("AudioRecord 初始化失败")
            }
            audioRecord = recorder
            output = ByteArrayOutputStream()
            recording = true
            autoStopReason = null
            recorder.startRecording()
            _state.value = RecorderDiagnostics(state = "Recording")
            Log.i(
                AiEarbudLog.RECORDER,
                "recording_started sampleRate=$SAMPLE_RATE minBuffer=$minBuffer autoStopOnSilence=$autoStopOnSilence"
            )
            readJob = scope.launch(Dispatchers.IO) {
                readLoop(recorder, minBuffer, autoStopOnSilence)
            }
            true
        }.getOrElse { error ->
            cleanupRecorder()
            _state.value = RecorderDiagnostics(state = "Error", lastError = error.message ?: "开始录音失败")
            Log.w(AiEarbudLog.RECORDER, "start failed error=${error.safeMessage()}", error)
            false
        }
    }

    suspend fun stop(): AudioSource? {
        Log.d(AiEarbudLog.RECORDER, "stop requested recording=$recording")
        if (!recording && audioRecord == null) return null
        recording = false
        withContext(Dispatchers.IO) {
            runCatching { audioRecord?.stop() }
                .onFailure { Log.w(AiEarbudLog.RECORDER, "stop AudioRecord failed error=${it.safeMessage()}") }
        }
        readJob?.cancelAndJoin()
        readJob = null
        val bytes = output?.toByteArray() ?: ByteArray(0)
        withContext(Dispatchers.IO) {
            cleanupRecorder()
        }
        val tooShort = bytes.size < MIN_CAPTURE_BYTES
        _state.value = RecorderDiagnostics(
            state = "Idle",
            capturedBytes = bytes.size,
            lastError = if (tooShort) "录音太短或没有收到麦克风数据，请按住后再说话。" else null
        )
        Log.i(
            AiEarbudLog.RECORDER,
            "recording_stopped bytes=${bytes.size} durationMs=${bytes.size / PCM_BYTES_PER_MS} tooShort=$tooShort"
        )
        return AudioSource(bytes = bytes, mimeType = "audio/pcm;rate=$SAMPLE_RATE")
    }

    fun isRecording(): Boolean = recording

    suspend fun waitUntilStoppedAndCollect(): AudioSource? {
        while (isRecording()) {
            delay(RECORDING_POLL_MS)
        }
        return stop()
    }

    private fun readLoop(recorder: AudioRecord, minBuffer: Int, autoStopOnSilence: Boolean) {
        val buffer = ByteArray(minBuffer)
        var firstSpeechAtMs = 0L
        var lastSpeechAtMs = 0L
        while (recording) {
            val read = recorder.read(buffer, 0, buffer.size)
            if (read > 0) {
                val sink = output ?: return
                val nowMs = SystemClock.elapsedRealtime()
                val speechLike = !autoStopOnSilence || isLikelySpeech(buffer, read)
                val shouldWrite = !autoStopOnSilence || speechLike || firstSpeechAtMs > 0L
                if (speechLike && autoStopOnSilence) {
                    if (firstSpeechAtMs == 0L) firstSpeechAtMs = nowMs
                    lastSpeechAtMs = nowMs
                }
                if (shouldWrite && sink.size() < MAX_CAPTURE_BYTES) {
                    val remaining = MAX_CAPTURE_BYTES - sink.size()
                    sink.write(buffer, 0, read.coerceAtMost(remaining))
                    _state.value = RecorderDiagnostics(state = "Recording", capturedBytes = sink.size())
                }
                if (autoStopOnSilence && firstSpeechAtMs > 0L) {
                    val silenceMs = nowMs - lastSpeechAtMs
                    val speechWindowMs = nowMs - firstSpeechAtMs
                    val reason = when {
                        sink.size() >= MAX_CAPTURE_BYTES -> "max_bytes"
                        speechWindowMs >= MAX_CAPTURE_AFTER_SPEECH_MS -> "max_duration"
                        silenceMs >= AUTO_STOP_SILENCE_MS -> "silence_after_speech"
                        else -> null
                    }
                    if (reason != null) {
                        autoStopReason = reason
                        recording = false
                        Log.i(
                            AiEarbudLog.RECORDER,
                            "auto_recording_stop reason=$reason bytes=${sink.size()} silenceMs=$silenceMs speechWindowMs=$speechWindowMs"
                        )
                    }
                }
            } else if (read < 0) {
                _state.value = RecorderDiagnostics(state = "Error", lastError = "AudioRecord read failed: $read")
                Log.w(AiEarbudLog.RECORDER, "read failed code=$read")
                recording = false
            }
        }
    }

    private fun cleanupRecorder() {
        runCatching { audioRecord?.release() }
        audioRecord = null
        output = null
    }

    private fun isLikelySpeech(buffer: ByteArray, length: Int): Boolean {
        var sumSquares = 0.0
        var peak = 0
        var samples = 0
        var index = 0
        while (index + 1 < length) {
            val low = buffer[index].toInt() and 0xFF
            val high = buffer[index + 1].toInt()
            val sample = ((high shl 8) or low).toShort().toInt()
            val abs = kotlin.math.abs(sample)
            peak = maxOf(peak, abs)
            sumSquares += sample.toDouble() * sample.toDouble()
            samples += 1
            index += 2
        }
        if (samples == 0) return false
        val rms = sqrt(sumSquares / samples)
        return rms >= SPEECH_RMS_THRESHOLD || peak >= SPEECH_PEAK_THRESHOLD
    }

    companion object {
        private const val SAMPLE_RATE = 16_000
        private const val MAX_CAPTURE_BYTES = 16_000 * 2 * 30
        const val MIN_CAPTURE_BYTES = 16_000
        private const val PCM_BYTES_PER_MS = 32
        private const val RECORDING_POLL_MS = 80L
        private const val AUTO_STOP_SILENCE_MS = 1_000L
        private const val MAX_CAPTURE_AFTER_SPEECH_MS = 30_000L
        private const val SPEECH_RMS_THRESHOLD = 650.0
        private const val SPEECH_PEAK_THRESHOLD = 2_500
    }
}

private fun Throwable.safeMessage(): String =
    (message ?: this::class.java.simpleName).take(160)

