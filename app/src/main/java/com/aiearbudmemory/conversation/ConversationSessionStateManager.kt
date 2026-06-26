package com.aiearbudmemory.conversation

/**
 * Manages per-session mutable state for the conversation repository.
 *
 * This includes:
 * - Disabled memory sessions (LLM responses skip memory context).
 * - Manually selected memory IDs for each session.
 * - Pending recall memory IDs awaiting user confirmation.
 */
class ConversationSessionStateManager {

    private val disabledMemorySessions = mutableSetOf<String>()
    private val manualMemoryIdsBySession = mutableMapOf<String, List<String>>()
    private val pendingRecallMemoryIdsBySession = mutableMapOf<String, List<String>>()

    // ── Disabled memory ──────────────────────────────────────────

    /** Whether memory context is disabled for the given session. */
    fun isMemoryDisabled(sessionId: String): Boolean =
        sessionId in disabledMemorySessions

    /** Disable memory context retrieval for this session. */
    fun disableMemory(sessionId: String) {
        disabledMemorySessions += sessionId
        manualMemoryIdsBySession.remove(sessionId)
        pendingRecallMemoryIdsBySession.remove(sessionId)
    }

    /** Re-enable memory context retrieval for this session. */
    fun enableMemory(sessionId: String) {
        disabledMemorySessions.remove(sessionId)
    }

    /** Mark the session as ended: release all state. */
    fun endSession(sessionId: String) {
        disabledMemorySessions.remove(sessionId)
        manualMemoryIdsBySession.remove(sessionId)
        pendingRecallMemoryIdsBySession.remove(sessionId)
    }

    // ── Manual context memory IDs ────────────────────────────────

    /** Replace the manually selected memory IDs for this session. */
    fun setContextMemoryIds(sessionId: String, memoryIds: List<String>) {
        val cleanIds = memoryIds.filter { it.isNotBlank() }.distinct()
        if (cleanIds.isEmpty()) {
            manualMemoryIdsBySession.remove(sessionId)
        } else {
            manualMemoryIdsBySession[sessionId] = cleanIds
            disabledMemorySessions.remove(sessionId)
        }
    }

    /** Add a single memory ID to the session's manual context. */
    fun addContextMemoryId(sessionId: String, memoryId: String) {
        if (memoryId.isBlank()) return
        setContextMemoryIds(sessionId, getContextMemoryIds(sessionId) + memoryId)
    }

    /** Clear all manually selected memory IDs for this session. */
    fun clearContextMemoryIds(sessionId: String) {
        manualMemoryIdsBySession.remove(sessionId)
        pendingRecallMemoryIdsBySession.remove(sessionId)
    }

    /** Return the list of manually selected memory IDs, or empty. */
    fun getContextMemoryIds(sessionId: String): List<String> =
        manualMemoryIdsBySession[sessionId].orEmpty()

    /** Return the first manually selected memory ID, if any. */
    fun firstContextMemoryId(sessionId: String): String? =
        manualMemoryIdsBySession[sessionId]?.firstOrNull()

    // ── Pending recall memory IDs ────────────────────────────────

    /** Set the pending recall candidates for a session. */
    fun setPendingRecallIds(sessionId: String, memoryIds: List<String>) {
        pendingRecallMemoryIdsBySession[sessionId] = memoryIds
    }

    /** Return pending recall IDs, or empty. */
    fun getPendingRecallIds(sessionId: String): List<String> =
        pendingRecallMemoryIdsBySession[sessionId].orEmpty()

    /** Clear the pending recall state for a session. */
    fun clearPendingRecall(sessionId: String) {
        pendingRecallMemoryIdsBySession.remove(sessionId)
    }
}
