package com.aiearbudmemory.audio

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.aiearbudmemory.diagnostics.AiEarbudLog
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

class AndroidTtsPlayer(context: Context) : TextToSpeech.OnInitListener {
    private val appContext = context.applicationContext
    private val _state = MutableStateFlow(TtsDiagnostics(state = "Initializing"))
    val state: StateFlow<TtsDiagnostics> = _state.asStateFlow()
    private val utteranceLock = Any()
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pendingInitStatus: Int? = null
    private var activeUtteranceId: String? = null
    private var activeUtteranceCompletion: CompletableDeferred<Boolean>? = null

    init {
        tts = createTextToSpeech()
        pendingInitStatus?.let { status ->
            pendingInitStatus = null
            handleInit(status)
        }
    }

    override fun onInit(status: Int) {
        if (tts == null) {
            pendingInitStatus = status
            return
        }
        handleInit(status)
    }

    private fun handleInit(status: Int) {
        Log.d(AiEarbudLog.TTS, "android_tts_init status=$status engine=${configuredEnginePackage() ?: "system-default"}")
        if (status == TextToSpeech.SUCCESS) {
            val engine = tts ?: return
            engine.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            val languageResult = engine.setLanguage(Locale.CHINA)
            Log.d(AiEarbudLog.TTS, "android_tts_set_language locale=zh_CN result=$languageResult")
            engine.setOnUtteranceProgressListener(
                object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _state.value = _state.value.copy(state = "Speaking")
                    }

                    override fun onDone(utteranceId: String?) {
                        _state.value = _state.value.copy(state = "Ready")
                        completeUtterance(utteranceId, ok = true)
                    }

                    @Deprecated("Deprecated by Android SDK")
                    override fun onError(utteranceId: String?) {
                        _state.value = _state.value.copy(state = "Error", lastError = "TTS 播放失败")
                        Log.w(AiEarbudLog.TTS, "android_tts_utterance_error id=$utteranceId")
                        completeUtterance(utteranceId, ok = false)
                    }
                }
            )
            ready = languageResult != TextToSpeech.LANG_MISSING_DATA &&
                languageResult != TextToSpeech.LANG_NOT_SUPPORTED
            _state.value = if (ready) {
                TtsDiagnostics(state = "Ready")
            } else {
                TtsDiagnostics(state = "Error", lastError = withTtsEngineHint("系统 TTS 不支持中文语音"))
            }
        } else {
            _state.value = TtsDiagnostics(state = "Error", lastError = withTtsEngineHint("系统 TTS 初始化失败"))
        }
    }

    suspend fun speakAndWait(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return true
        val engine = tts
        if (!ready || engine == null) {
            val lastError = _state.value.lastError ?: withTtsEngineHint("TTS 尚未就绪")
            _state.value = _state.value.copy(state = "Error", lastError = lastError)
            Log.w(AiEarbudLog.TTS, "android_tts_speak_skipped ready=$ready engineNull=${engine == null} error=$lastError")
            return false
        }
        val utteranceId = UUID.randomUUID().toString()
        val completion = CompletableDeferred<Boolean>()
        registerUtterance(utteranceId, completion)
        _state.value = TtsDiagnostics(state = "Queued", lastUtterance = trimmed.take(40))
        Log.d(AiEarbudLog.TTS, "android_tts_speak_queued id=$utteranceId textChars=${trimmed.length}")
        val result = engine.speak(trimmed, TextToSpeech.QUEUE_FLUSH, Bundle(), utteranceId)
        val ok = result == TextToSpeech.SUCCESS
        if (!ok) {
            _state.value = _state.value.copy(state = "Error", lastError = "TTS speak 调用失败")
            Log.w(AiEarbudLog.TTS, "android_tts_speak_failed result=$result")
            completeUtterance(utteranceId, ok = false)
        }
        if (!ok) return false
        val completed = withTimeoutOrNull(ttsTimeoutMs(trimmed)) {
            completion.await()
        }
        if (completed == null) {
            Log.w(AiEarbudLog.TTS, "android_tts_speak_timeout id=$utteranceId textChars=${trimmed.length}")
            stop()
            return false
        }
        return completed
    }

    fun stop() {
        runCatching {
            tts?.stop()
        }
        completeUtterance(null, ok = false)
        if (ready) {
            _state.value = _state.value.copy(state = "Ready")
        }
        Log.d(AiEarbudLog.TTS, "android_tts_stop_requested")
    }

    fun shutdown() {
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        ready = false
        completeUtterance(null, ok = false)
        _state.value = TtsDiagnostics(state = "Shutdown")
    }

    private fun registerUtterance(utteranceId: String, completion: CompletableDeferred<Boolean>) {
        val previous = synchronized(utteranceLock) {
            val pending = activeUtteranceCompletion
            activeUtteranceId = utteranceId
            activeUtteranceCompletion = completion
            pending
        }
        previous?.complete(false)
    }

    private fun completeUtterance(utteranceId: String?, ok: Boolean) {
        val completion = synchronized(utteranceLock) {
            if (utteranceId != null && utteranceId != activeUtteranceId) {
                null
            } else {
                val pending = activeUtteranceCompletion
                activeUtteranceId = null
                activeUtteranceCompletion = null
                pending
            }
        }
        completion?.complete(ok)
    }

    private fun ttsTimeoutMs(text: String): Long =
        (10_000L + text.length * 350L).coerceIn(30_000L, 180_000L)

    private fun createTextToSpeech(): TextToSpeech {
        val enginePackage = configuredEnginePackage()
        Log.d(AiEarbudLog.TTS, "android_tts_create engine=${enginePackage ?: "system-default"}")
        return if (enginePackage.isNullOrBlank()) {
            TextToSpeech(appContext, this)
        } else {
            TextToSpeech(appContext, this, enginePackage)
        }
    }

    private fun configuredEnginePackage(): String? =
        Settings.Secure.getString(
            appContext.contentResolver,
            Settings.Secure.TTS_DEFAULT_SYNTH
        )

    private fun withTtsEngineHint(message: String): String {
        val defaultEngine = configuredEnginePackage()
        return if (defaultEngine.isNullOrBlank()) {
            "$message：未配置默认语音引擎"
        } else {
            "$message：$defaultEngine"
        }
    }
}

