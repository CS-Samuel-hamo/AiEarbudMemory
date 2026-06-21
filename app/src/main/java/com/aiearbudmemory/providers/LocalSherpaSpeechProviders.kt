package com.aiearbudmemory.providers

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import android.util.Log
import com.aiearbudmemory.diagnostics.AiEarbudLog
import com.aiearbudmemory.settings.ProviderConfigException
import com.aiearbudmemory.settings.ProviderSettings
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlin.math.max
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class LocalSenseVoiceSttProvider(
    context: Context
) : SttProvider {
    private val appContext = context.applicationContext
    private val lock = Any()
    private val recognizer: OfflineRecognizer by lazy {
        OfflineRecognizer(appContext.assets, senseVoiceConfig())
    }

    override suspend fun transcribe(request: SttRequest): SttResult =
        withContext(Dispatchers.IO) {
            val startedAt = SystemClock.elapsedRealtime()
            val pcm = request.audio.toPcm16Mono()
            Log.i(
                AiEarbudLog.STT,
                "local_stt_start session=${request.sessionId.take(8)} bytes=${request.audio.bytes.size} sampleRate=${pcm.sampleRate} durationMs=${pcm.durationMs}"
            )
            if (pcm.samples.isEmpty()) {
                Log.w(AiEarbudLog.STT, "local_stt_failed reason=empty_audio session=${request.sessionId.take(8)}")
                throw ProviderConfigException("No audio samples were captured for local STT.")
            }
            if (pcm.sampleRate != EXPECTED_SAMPLE_RATE) {
                Log.w(AiEarbudLog.STT, "local_stt_failed reason=bad_sample_rate got=${pcm.sampleRate}")
                throw ProviderConfigException("Local SenseVoice STT expects 16 kHz PCM, got ${pcm.sampleRate} Hz.")
            }
            val text = synchronized(lock) {
                val stream = recognizer.createStream()
                try {
                    stream.acceptWaveform(pcm.samples, pcm.sampleRate)
                    recognizer.decode(stream)
                    recognizer.getResult(stream).text.trim()
                } finally {
                    stream.release()
                }
            }
            if (text.isBlank()) {
                Log.w(
                    AiEarbudLog.STT,
                    "local_stt_failed reason=empty_text elapsedMs=${SystemClock.elapsedRealtime() - startedAt}"
                )
                throw ProviderConfigException("Local SenseVoice STT returned empty text.")
            }
            Log.i(
                AiEarbudLog.STT,
                "local_stt_success textChars=${text.length} audioMs=${pcm.durationMs} elapsedMs=${SystemClock.elapsedRealtime() - startedAt}"
            )
            SttResult(
                text = text,
                confidence = null,
                durationMs = pcm.durationMs
            )
        }

    private fun senseVoiceConfig(): OfflineRecognizerConfig =
        OfflineRecognizerConfig().apply {
            modelConfig = OfflineModelConfig().apply {
                senseVoice = OfflineSenseVoiceModelConfig().apply {
                    model = "$SENSEVOICE_DIR/model.int8.onnx"
                    language = "zh"
                    useInverseTextNormalization = true
                }
                tokens = "$SENSEVOICE_DIR/tokens.txt"
                numThreads = 2
                provider = "cpu"
                debug = false
            }
            decodingMethod = "greedy_search"
        }

    private companion object {
        private const val EXPECTED_SAMPLE_RATE = 16_000
        private const val SENSEVOICE_DIR = "models/sensevoice-int8"
    }
}

class LocalPiperTtsProvider(
    context: Context
) : InterruptibleTtsProvider {
    private val appContext = context.applicationContext
    private val lock = Any()
    private val playbackLock = Any()
    @Volatile private var stopRequested = false
    private var activeTrack: AudioTrack? = null
    private val tts: OfflineTts by lazy {
        OfflineTts(appContext.assets, piperConfig())
    }

    override suspend fun synthesize(request: TtsRequest): TtsResult =
        withContext(Dispatchers.IO) {
            stopRequested = false
            val startedAt = SystemClock.elapsedRealtime()
            val text = request.text.trim()
            if (text.isBlank()) {
                Log.w(AiEarbudLog.TTS, "local_tts_skipped reason=empty_text")
                throw ProviderConfigException("Local TTS text is empty.")
            }
            Log.i(AiEarbudLog.TTS, "local_tts_start textChars=${text.length} voice=${request.voice ?: "default"}")
            val generated = synchronized(lock) {
                tts.generate(text, 0, 1.0f)
            }
            val samples = generated.samples
            val sampleRate = generated.sampleRate
            if (samples.isEmpty() || sampleRate <= 0) {
                Log.w(AiEarbudLog.TTS, "local_tts_failed reason=empty_audio sampleRate=$sampleRate")
                throw ProviderConfigException("Local Piper TTS returned empty audio.")
            }
            val pcm = samples.toPcm16Bytes()
            playPcm16(pcm, samples.size, sampleRate)
            Log.i(
                AiEarbudLog.TTS,
                "local_tts_success audioBytes=${pcm.size} sampleRate=$sampleRate durationMs=${samples.size * 1000L / sampleRate} elapsedMs=${SystemClock.elapsedRealtime() - startedAt}"
            )
            TtsResult(
                audio = AudioSource(
                    bytes = pcm,
                    mimeType = "audio/pcm;rate=$sampleRate"
                ),
                durationMs = samples.size * 1000L / sampleRate
            )
        }

    override fun stopSpeaking() {
        stopRequested = true
        val track = synchronized(playbackLock) { activeTrack }
        if (track != null) {
            runCatching { track.pause() }
            runCatching { track.flush() }
            runCatching { track.stop() }
            Log.i(AiEarbudLog.TTS, "local_tts_stop_requested")
        }
    }

    private fun piperConfig(): OfflineTtsConfig =
        OfflineTtsConfig().apply {
            model = OfflineTtsModelConfig().apply {
                vits = OfflineTtsVitsModelConfig().apply {
                    model = "$PIPER_DIR/zh_CN-xiao_ya-medium.onnx"
                    lexicon = "$PIPER_DIR/lexicon.txt"
                    tokens = "$PIPER_DIR/tokens.txt"
                    dataDir = PIPER_DIR
                    dictDir = ""
                    noiseScale = 0.667f
                    noiseScaleW = 0.8f
                    lengthScale = 1.0f
                }
                numThreads = 2
                provider = "cpu"
                debug = false
            }
            ruleFsts = "$PIPER_DIR/date.fst,$PIPER_DIR/number.fst,$PIPER_DIR/phone.fst"
            maxNumSentences = 1
            silenceScale = 0.2f
        }

    private fun playPcm16(pcm: ByteArray, sampleCount: Int, sampleRate: Int) {
        val minBuffer = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuffer <= 0) {
            throw ProviderConfigException("AudioTrack could not create a playback buffer.")
        }
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(max(minBuffer * 2, 4096))
            .build()

        try {
            synchronized(playbackLock) {
                activeTrack = track
            }
            track.play()
            Log.i(
                AiEarbudLog.TTS,
                "audio_track_play usage=VOICE_COMMUNICATION sampleRate=$sampleRate buffer=${max(minBuffer * 2, 4096)} routed=${track.routedDevice?.typeLabel() ?: "unknown"}"
            )
            var offset = 0
            while (offset < pcm.size) {
                if (stopRequested) {
                    throw CancellationException("TTS playback interrupted.")
                }
                val writeLength = minOf(pcm.size - offset, max(minBuffer, 4096))
                val written = track.write(pcm, offset, writeLength)
                if (written <= 0) {
                    if (stopRequested) {
                        throw CancellationException("TTS playback interrupted.")
                    }
                    Log.w(AiEarbudLog.TTS, "audio_track_write_failed code=$written offset=$offset")
                    throw ProviderConfigException("AudioTrack write failed with code $written.")
                }
                offset += written
            }
            val deadline = System.currentTimeMillis() + (sampleCount * 1000L / sampleRate) + 500L
            while (track.playbackHeadPosition < sampleCount && System.currentTimeMillis() < deadline) {
                if (stopRequested) {
                    throw CancellationException("TTS playback interrupted.")
                }
                Thread.sleep(20)
            }
        } finally {
            synchronized(playbackLock) {
                if (activeTrack === track) {
                    activeTrack = null
                }
            }
            runCatching { track.stop() }
            track.release()
            Log.d(AiEarbudLog.TTS, "audio_track_released")
        }
    }

    private companion object {
        private const val PIPER_DIR = "models/piper-zh-xiao-ya-medium-int8"
    }
}

private data class PcmAudio(
    val samples: FloatArray,
    val sampleRate: Int,
    val durationMs: Long
)

private fun AudioSource.toPcm16Mono(): PcmAudio =
    if (mimeType.contains("wav", ignoreCase = true) || bytes.startsWithAscii("RIFF")) {
        bytes.decodeWavPcm16Mono()
    } else {
        val sampleRate = Regex("rate=(\\d+)").find(mimeType)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 16_000
        bytes.decodeRawPcm16Mono(sampleRate)
    }

private fun ByteArray.decodeRawPcm16Mono(sampleRate: Int): PcmAudio {
    val usableBytes = size - (size % 2)
    val samples = FloatArray(usableBytes / 2)
    var outputIndex = 0
    var inputIndex = 0
    while (inputIndex + 1 < usableBytes) {
        samples[outputIndex++] = readPcm16(inputIndex)
        inputIndex += 2
    }
    return PcmAudio(
        samples = samples,
        sampleRate = sampleRate,
        durationMs = samples.size * 1000L / sampleRate
    )
}

private fun ByteArray.decodeWavPcm16Mono(): PcmAudio {
    if (!startsWithAscii("RIFF") || size < 44 || !hasAsciiAt("WAVE", 8)) {
        throw ProviderConfigException("Unsupported WAV audio.")
    }

    var offset = 12
    var sampleRate = 0
    var channels = 0
    var bitsPerSample = 0
    var dataStart = -1
    var dataSize = 0

    while (offset + 8 <= size) {
        val chunkId = asciiAt(offset, 4)
        val chunkSize = readIntLe(offset + 4)
        val chunkDataStart = offset + 8
        val nextChunk = chunkDataStart + chunkSize + (chunkSize % 2)
        if (chunkDataStart + chunkSize > size) break

        when (chunkId) {
            "fmt " -> {
                channels = readShortLe(chunkDataStart + 2)
                sampleRate = readIntLe(chunkDataStart + 4)
                bitsPerSample = readShortLe(chunkDataStart + 14)
            }
            "data" -> {
                dataStart = chunkDataStart
                dataSize = chunkSize
            }
        }
        offset = nextChunk
    }

    if (sampleRate <= 0 || channels <= 0 || bitsPerSample != 16 || dataStart < 0 || dataSize <= 0) {
        throw ProviderConfigException("Only 16-bit PCM WAV audio is supported for local STT.")
    }

    val bytesPerFrame = channels * 2
    val frameCount = dataSize / bytesPerFrame
    val samples = FloatArray(frameCount)
    for (frame in 0 until frameCount) {
        samples[frame] = readPcm16(dataStart + frame * bytesPerFrame)
    }
    return PcmAudio(
        samples = samples,
        sampleRate = sampleRate,
        durationMs = samples.size * 1000L / sampleRate
    )
}

private fun FloatArray.toPcm16Bytes(): ByteArray {
    val output = ByteArray(size * 2)
    forEachIndexed { index, sample ->
        val value = (sample.coerceIn(-1.0f, 1.0f) * Short.MAX_VALUE).toInt()
        output[index * 2] = (value and 0xff).toByte()
        output[index * 2 + 1] = ((value ushr 8) and 0xff).toByte()
    }
    return output
}

private fun ByteArray.readPcm16(offset: Int): Float =
    readShortLe(offset).toShort() / 32768.0f

private fun ByteArray.readShortLe(offset: Int): Int =
    (this[offset].toInt() and 0xff) or (this[offset + 1].toInt() shl 8)

private fun ByteArray.readIntLe(offset: Int): Int =
    (this[offset].toInt() and 0xff) or
        ((this[offset + 1].toInt() and 0xff) shl 8) or
        ((this[offset + 2].toInt() and 0xff) shl 16) or
        ((this[offset + 3].toInt() and 0xff) shl 24)

private fun ByteArray.startsWithAscii(prefix: String): Boolean =
    hasAsciiAt(prefix, 0)

private fun ByteArray.hasAsciiAt(value: String, offset: Int): Boolean =
    offset >= 0 &&
        offset + value.length <= size &&
        value.indices.all { index -> this[offset + index].toInt().toChar() == value[index] }

private fun ByteArray.asciiAt(offset: Int, length: Int): String =
    buildString(length) {
        repeat(length) { append(this@asciiAt[offset + it].toInt().toChar()) }
    }

private fun android.media.AudioDeviceInfo.typeLabel(): String =
    when (type) {
        android.media.AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Built-in earpiece"
        android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Built-in speaker"
        android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth SCO"
        android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired headset"
        android.media.AudioDeviceInfo.TYPE_USB_HEADSET -> "USB headset"
        else -> "Audio device $type"
    }

fun ProviderSettings.effectiveSttProviderName(): String =
    when {
        usesLocalStt() -> "Local SenseVoice / $sttModel"
        mockMode -> "MockSttProvider"
        else -> "HTTP STT / $sttModel"
    }
