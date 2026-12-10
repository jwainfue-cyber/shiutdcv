package com.example.access

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import com.example.BuildConfig
import java.security.MessageDigest

object DeviceSecurityHelper {

    private val clonerPathMarkers = listOf(
        "parallel",
        "dualspace",
        "dual_space",
        "multiapp",
        "lbe",
        "virtual",
        "xposed",
        "ludashi",
        "excelliance",
        "clone"
    )

    @SuppressLint("HardwareIds")
    fun computeDeviceFingerprint(context: Context): String {
        val appCtx = context.applicationContext
        val androidId = runCatching {
            Settings.Secure.getString(appCtx.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty().ifBlank { "unknown_android_id" }

        val filesPath = runCatching { appCtx.filesDir.canonicalPath }.getOrNull().orEmpty()
        val raw = listOf(
            androidId,
            appCtx.packageName,
            filesPath,
            Build.BOARD.orEmpty(),
            Build.BRAND.orEmpty(),
            Build.DEVICE.orEmpty(),
            Build.MODEL.orEmpty()
        ).joinToString("|")

        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun detectClonerViolation(context: Context): String? {
        val appCtx = context.applicationContext
        val runtimePkg = appCtx.packageName
        if (runtimePkg != BuildConfig.APPLICATION_ID) {
            return "Cloned package detected ($runtimePkg). Only the official app installation is permitted."
        }

        val canonicalFilesPath = runCatching { appCtx.filesDir.canonicalPath }.getOrNull().orEmpty()
        if (canonicalFilesPath.isNotBlank()) {
            val lowerPath = canonicalFilesPath.lowercase()
            if (clonerPathMarkers.any { marker -> lowerPath.contains(marker) }) {
                return "Virtual app / cloner sandbox detected. Running inside cloners is not allowed."
            }

            // Detect Dual Apps / Work Profile user IDs like /data/user/999/...
            val userMatch = Regex("^/data/user/(\\d+)/([^/]+)").find(canonicalFilesPath)
            if (userMatch != null) {
                val androidUserId = userMatch.groupValues[1]
                val pathPkg = userMatch.groupValues[2]
                if (androidUserId != "0") {
                    return "Secondary profile / dual-app environment (user $androidUserId) is not permitted."
                }
                if (pathPkg != BuildConfig.APPLICATION_ID) {
                    return "Sandboxed package path mismatch detected."
                }
            }
        }

        return null
    }
}
