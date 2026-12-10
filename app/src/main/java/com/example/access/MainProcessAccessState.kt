package com.example.access

import android.os.SystemClock

/**
 * Atomic in-memory access snapshot and verified boot-session clock anchor
 * owned by the main application process.
 * Queried over IPC by the isolated :telegram process via TelegramBridgeProvider
 * so :telegram never opens a competing Firestore persistence instance.
 */
object MainProcessAccessState {

    private data class Snapshot(
        val isAdmin: Boolean,
        val expiresAtServerSeconds: Long,
        val anchorServerSeconds: Long,
        val anchorElapsedSeconds: Long
    )

    data class VerifiedAnchor(
        val userId: String,
        val sync: ServerSyncSnapshot
    )

    @Volatile
    private var snapshot: Snapshot? = null

    @Volatile
    private var cachedAnchor: VerifiedAnchor? = null

    fun markUnlocked(state: AccessGateState.Unlocked) {
        val nowElapsed = SystemClock.elapsedRealtime() / 1000L
        val estimatedServerNow = if (state.isAdmin || state.expiresAtServerSeconds == Long.MAX_VALUE) {
            0L
        } else {
            (state.expiresAtServerSeconds - state.remainingSeconds).coerceAtLeast(0L)
        }
        snapshot = Snapshot(
            isAdmin = state.isAdmin,
            expiresAtServerSeconds = state.expiresAtServerSeconds,
            anchorServerSeconds = estimatedServerNow,
            anchorElapsedSeconds = nowElapsed
        )
    }

    fun clearAccessOnly() {
        snapshot = null
    }

    fun clear() {
        snapshot = null
        cachedAnchor = null
    }

    fun cacheVerifiedAnchor(userId: String, sync: ServerSyncSnapshot) {
        if (userId.isBlank()) return
        cachedAnchor = VerifiedAnchor(userId = userId, sync = sync)
    }

    fun updateCachedRecord(userId: String, record: UserAccessRecord) {
        val existing = cachedAnchor ?: return
        if (existing.userId != userId) return
        cachedAnchor = existing.copy(sync = existing.sync.copy(record = record))
    }

    fun getCachedAnchor(userId: String): ServerSyncSnapshot? {
        val existing = cachedAnchor ?: return null
        if (existing.userId != userId) return null
        val nowElapsed = SystemClock.elapsedRealtime() / 1000L
        if (nowElapsed < existing.sync.anchorElapsedSeconds) {
            // Device rebooted or monotonic clock reset; require fresh server sync
            cachedAnchor = null
            return null
        }
        return existing.sync
    }

    fun isCurrentlyUnlocked(): Boolean {
        val current = snapshot ?: return false
        if (current.isAdmin || current.expiresAtServerSeconds == Long.MAX_VALUE) return true
        val elapsedDelta = ((SystemClock.elapsedRealtime() / 1000L) - current.anchorElapsedSeconds).coerceAtLeast(0L)
        val estimatedServerNow = current.anchorServerSeconds + elapsedDelta
        return estimatedServerNow < current.expiresAtServerSeconds
    }
}
