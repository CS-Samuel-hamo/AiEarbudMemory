package com.aiearbudmemory.conversation

/**
 * Centralized prompt configuration constants for LLM interactions.
 */
object PromptDefaults {
    // ── Token limits ───────────────────────────────────────────
    const val MAX_TOKENS_SUMMARY = 700
    const val MAX_TOKENS_ARTIFACT = 1200
    const val MAX_TOKENS_WEEKLY_REVIEW = 1600
    const val MAX_TOKENS_MEMORY_EXTRACT = 520
    const val MAX_TOKENS_CONVERSATION = 320

    // ── Temperature ────────────────────────────────────────────
    const val TEMPERATURE_SUMMARY = 0.0
    const val TEMPERATURE_ARTIFACT = 0.2
    const val TEMPERATURE_MEMORY_EXTRACT = 0.0
    const val TEMPERATURE_CONVERSATION = 0.2
}
