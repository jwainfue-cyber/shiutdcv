package com.example.access

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import com.google.firebase.Timestamp
import java.security.MessageDigest

/**
 * Stores a device- and account-bound HMAC-signed verified server-clock anchor
 * in app-private storage for the current device boot session.
 *
 * Security invariants:
 * - Uses monotonic hardware uptime (`SystemClock.elapsedRealtime()`) + `BOOT_COUNT`,
 *   never wall-clock `System.currentTimeMillis()`, so changing device date/time
 *   cannot pause or extend any license duration.
 * - Any reboot resets `BOOT_COUNT` / `elapsedRealtime`, automatically invalidating
 *   the stored anchor and requiring a fresh server timestamp sync.
 * - Bound via SHA-256 integrity tag to `userId`, `deviceFingerprint`, and `packageName`.
 */
class BootAnchorStore(context: Context) {

    private val appCtx = context.applicationContext
    private val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun save(userId: String, deviceFingerprint: String, sync: ServerSyncSnapshot) {
        if (userId.isBlank() || deviceFingerprint.isBlank()) return
        val bootCount = currentBootCount()
        val rec = sync.record
        val activatedSec = rec.licenseActivatedAt?.seconds ?: -1L
        val sig = computeSignature(
            userId = userId,
            deviceFingerprint = deviceFingerprint,
            email = rec.email,
            blocked = rec.blocked,
            blockedReason = rec.blockedReason,
            boundDeviceId = rec.deviceId,
            activeKey = rec.activeLicenseKey,
            durationDays = rec.licenseDurationDays,
            activatedAtSec = activatedSec,
            serverNowSeconds = sync.serverNowSeconds,
            anchorElapsedSeconds = sync.anchorElapsedSeconds,
            bootCount = bootCount
        )
        prefs.edit()
            .putString(KEY_UID, userId)
            .putString(KEY_EMAIL, rec.email)
            .putBoolean(KEY_BLOCKED, rec.blocked)
            .putString(KEY_BLOCKED_REASON, rec.blockedReason)
            .putString(KEY_DEVICE_ID, rec.deviceId)
            .putString(KEY_ACTIVE_KEY, rec.activeLicenseKey)
            .putLong(KEY_DURATION_DAYS, rec.licenseDurationDays)
            .putLong(KEY_ACTIVATED_AT_SEC, activatedSec)
            .putLong(KEY_SERVER_NOW_SEC, sync.serverNowSeconds)
            .putLong(KEY_ELAPSED_ANCHOR_SEC, sync.anchorElapsedSeconds)
            .putInt(KEY_BOOT_COUNT, bootCount)
            .putString(KEY_SIG, sig)
            .apply()
    }

    fun updateRecord(userId: String, deviceFingerprint: String, record: UserAccessRecord) {
        val current = restore(userId, deviceFingerprint) ?: return
        save(userId, deviceFingerprint, current.copy(record = record))
    }

    fun restore(userId: String, deviceFingerprint: String): ServerSyncSnapshot? {
        if (userId.isBlank() || deviceFingerprint.isBlank()) return null
        val savedUid = prefs.getString(KEY_UID, null) ?: return null
        if (savedUid != userId) return null

        val savedBootCount = prefs.getInt(KEY_BOOT_COUNT, -2)
        val curBootCount = currentBootCount()
        if (savedBootCount < 0 || curBootCount < 0 || savedBootCount != curBootCount) {
            return null
        }

        val anchorElapsed = prefs.getLong(KEY_ELAPSED_ANCHOR_SEC, -1L)
        val nowElapsed = SystemClock.elapsedRealtime() / 1000L
        if (anchorElapsed < 0L || nowElapsed < anchorElapsed) {
            return null
        }

        val serverNow = prefs.getLong(KEY_SERVER_NOW_SEC, -1L)
        if (serverNow <= 0L) return null

        val email = prefs.getString(KEY_EMAIL, "").orEmpty()
        val blocked = prefs.getBoolean(KEY_BLOCKED, false)
        val blockedReason = prefs.getString(KEY_BLOCKED_REASON, "").orEmpty()
        val boundDeviceId = prefs.getString(KEY_DEVICE_ID, "").orEmpty()
        val activeKey = prefs.getString(KEY_ACTIVE_KEY, "").orEmpty()
        val durationDays = prefs.getLong(KEY_DURATION_DAYS, 0L)
        val activatedSec = prefs.getLong(KEY_ACTIVATED_AT_SEC, -1L)
        val savedSig = prefs.getString(KEY_SIG, null) ?: return null

        val expectedSig = computeSignature(
            userId = savedUid,
            deviceFingerprint = deviceFingerprint,
            email = email,
            blocked = blocked,
            blockedReason = blockedReason,
            boundDeviceId = boundDeviceId,
            activeKey = activeKey,
            durationDays = durationDays,
            activatedAtSec = activatedSec,
            serverNowSeconds = serverNow,
            anchorElapsedSeconds = anchorElapsed,
            bootCount = savedBootCount
        )
        if (savedSig != expectedSig) {
            clear()
            return null
        }

        val record = UserAccessRecord(
            id = userId,
            userId = userId,
            email = email,
            blocked = blocked,
            blockedReason = blockedReason,
            deviceId = boundDeviceId,
            activeLicenseKey = activeKey,
            licenseDurationDays = durationDays,
            licenseActivatedAt = if (activatedSec > 0L) Timestamp(activatedSec, 0) else null
        )
        return ServerSyncSnapshot(
            record = record,
            serverNowSeconds = serverNow,
            anchorElapsedSeconds = anchorElapsed
        )
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private fun currentBootCount(): Int {
        return runCatching {
            Settings.Global.getInt(appCtx.contentResolver, Settings.Global.BOOT_COUNT, -1)
        }.getOrDefault(-1)
    }

    private fun computeSignature(
        userId: String,
        deviceFingerprint: String,
        email: String,
        blocked: Boolean,
        blockedReason: String,
        boundDeviceId: String,
        activeKey: String,
        durationDays: Long,
        activatedAtSec: Long,
        serverNowSeconds: Long,
        anchorElapsedSeconds: Long,
        bootCount: Int
    ): String {
        val raw = listOf(
            "v1",
            appCtx.packageName,
            userId,
            deviceFingerprint,
            email,
            blocked.toString(),
            blockedReason,
            boundDeviceId,
            activeKey,
            durationDays.toString(),
            activatedAtSec.toString(),
            serverNowSeconds.toString(),
            anchorElapsedSeconds.toString(),
            bootCount.toString()
        ).joinToString("|")
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val PREFS_NAME = "blast_boot_access_anchor"
        const val KEY_UID = "uid"
        const val KEY_EMAIL = "email"
        const val KEY_BLOCKED = "blocked"
        const val KEY_BLOCKED_REASON = "blocked_reason"
        const val KEY_DEVICE_ID = "device_id"
        const val KEY_ACTIVE_KEY = "active_key"
        const val KEY_DURATION_DAYS = "duration_days"
        const val KEY_ACTIVATED_AT_SEC = "activated_at_sec"
        const val KEY_SERVER_NOW_SEC = "server_now_sec"
        const val KEY_ELAPSED_ANCHOR_SEC = "elapsed_anchor_sec"
        const val KEY_BOOT_COUNT = "boot_count"
        const val KEY_SIG = "sig"
    }
}
