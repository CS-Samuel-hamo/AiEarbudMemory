package com.aiearbudmemory.voice

data class TurnAssemblyInput(
    val transcript: String,
    val confidence: Float? = null,
    val durationMs: Long? = null,
    val audioBytes: Int = 0
)

sealed class TurnAssemblyDecision {
    data class Ignore(
        val rawText: String,
        val reason: String,
        val pendingText: String? = null
    ) : TurnAssemblyDecision()

    data class Hold(
        val pendingText: String,
        val reason: String
    ) : TurnAssemblyDecision()

    data class Send(
        val text: String,
        val reason: String,
        val usedPending: Boolean
    ) : TurnAssemblyDecision()
}

class TurnAssembler(
    private val isCommand: (String) -> Boolean = { false }
) {
    private var pendingText: String? = null

    fun reset() {
        pendingText = null
    }

    fun submit(input: TurnAssemblyInput): TurnAssemblyDecision {
        val transcript = input.transcript.cleanTranscript()
        val signal = transcript.voiceSignal()
        val pending = pendingText

        if (signal.isBlank()) {
            return TurnAssemblyDecision.Ignore(
                rawText = input.transcript,
                reason = "empty_or_punctuation",
                pendingText = pending
            )
        }
        if (signal.length <= MIN_SIGNAL_CHARS && pending == null && !isCommand(transcript)) {
            return TurnAssemblyDecision.Ignore(
                rawText = transcript,
                reason = "too_little_signal",
                pendingText = null
            )
        }
        if (input.isLowConfidenceShortSignal(signal) && pending == null && !isCommand(transcript)) {
            return TurnAssemblyDecision.Ignore(
                rawText = transcript,
                reason = "low_confidence_short_signal",
                pendingText = null
            )
        }

        val candidate = listOfNotNull(pending, transcript)
            .joinToString(separator = "，")
            .cleanTranscript()
        val usedPending = pending != null

        if (isCommand(candidate) || isCommand(transcript)) {
            pendingText = null
            return TurnAssemblyDecision.Send(
                text = candidate,
                reason = "command",
                usedPending = usedPending
            )
        }

        val score = candidate.completenessScore(input, usedPending)
        if (score >= SEND_SCORE_THRESHOLD) {
            pendingText = null
            return TurnAssemblyDecision.Send(
                text = candidate,
                reason = "complete_score_$score",
                usedPending = usedPending
            )
        }

        if (candidate.voiceSignal().length <= MAX_PENDING_SIGNAL_CHARS) {
            pendingText = candidate
            return TurnAssemblyDecision.Hold(
                pendingText = candidate,
                reason = "awaiting_more_context_score_$score"
            )
        }

        pendingText = null
        return TurnAssemblyDecision.Send(
            text = candidate,
            reason = "max_pending_reached_score_$score",
            usedPending = usedPending
        )
    }

    private fun TurnAssemblyInput.isLowConfidenceShortSignal(signal: String): Boolean {
        val confidence = confidence ?: return false
        val duration = durationMs ?: 0L
        return confidence < LOW_CONFIDENCE_THRESHOLD &&
            signal.length <= SHORT_SIGNAL_CHARS &&
            duration <= SHORT_AUDIO_MS
    }

    private fun String.completenessScore(input: TurnAssemblyInput, usedPending: Boolean): Int {
        val signal = voiceSignal()
        var score = 0
        when {
            signal.length >= LONG_SIGNAL_CHARS -> score += 2
            signal.length >= MEDIUM_SIGNAL_CHARS -> score += 1
        }
        if (hasTerminalPunctuation()) score += 2
        if (hasQuestionShape()) score += 1
        if ((input.durationMs ?: 0L) >= COMPLETE_AUDIO_MS) score += 1
        if ((input.confidence ?: 1.0f) >= GOOD_CONFIDENCE_THRESHOLD) score += 1
        if ((input.confidence ?: 1.0f) < LOW_CONFIDENCE_THRESHOLD) score -= 1
        if (usedPending) score += 1
        if (signal.length <= SHORT_SIGNAL_CHARS && !hasTerminalPunctuation()) score -= 1
        return score
    }

    private fun String.hasTerminalPunctuation(): Boolean =
        trimEnd().lastOrNull() in TERMINAL_PUNCTUATION

    private fun String.hasQuestionShape(): Boolean {
        val signal = voiceSignal()
        if (signal.endsWith("吗") || signal.endsWith("么") || signal.endsWith("呢")) return true
        return QUESTION_WORDS.any { it in signal }
    }

    companion object {
        private const val MIN_SIGNAL_CHARS = 1
        private const val SHORT_SIGNAL_CHARS = 6
        private const val MEDIUM_SIGNAL_CHARS = 8
        private const val LONG_SIGNAL_CHARS = 12
        private const val MAX_PENDING_SIGNAL_CHARS = 18
        private const val SHORT_AUDIO_MS = 1_800L
        private const val COMPLETE_AUDIO_MS = 1_800L
        private const val LOW_CONFIDENCE_THRESHOLD = 0.35f
        private const val GOOD_CONFIDENCE_THRESHOLD = 0.65f
        private const val SEND_SCORE_THRESHOLD = 2
        private val TERMINAL_PUNCTUATION = setOf('。', '！', '？', '.', '!', '?')
        private val QUESTION_WORDS = listOf("什么", "怎么", "为什么", "哪些", "多少", "是否", "能不能", "可不可以")
    }
}

private fun String.cleanTranscript(): String =
    trim()
        .replace(Regex("\\s+"), " ")
        .trim('，', ',', '。', '.', '；', ';', '：', ':')

private fun String.voiceSignal(): String =
    lowercase()
        .replace(Regex("[\\s\\p{Punct}，。！？、；：,.!?;:~…“”‘’（）()【】\\[\\]《》<>-]+"), "")
