package com.example.browser

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.example.MainActivity
import java.io.File
import java.io.FileInputStream
import java.security.SecureRandom

/**
 * Creates an installable clone APK of this app with a new package ID and app label,
 * signs it using APK Signature Scheme v2, and commits it to Android's PackageInstaller.
 */
object ApkCloneManager {

    private const val PREFS_NAME = "popup_cloner_prefs"
    private const val KEY_CLONE_COUNTER = "clone_counter"
    private val PACKAGE_ID_REGEX = Regex("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$")
    private val random = SecureRandom()

    data class CloneIdentity(
        val packageId: String,
        val appLabel: String
    )

    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun unknownSourcesSettingsIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            )
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS)
        }
    }

    fun generateDefaultIdentity(context: Context): CloneIdentity {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val nextNum = prefs.getInt(KEY_CLONE_COUNTER, 1) + 1
        val suffix = buildRandomSuffix(6)
        val basePrefix = context.packageName.substringBeforeLast('.', "com.aistudio.multibrowser")
        val pkgId = "$basePrefix.c$suffix"
        val label = "Multi Browser $nextNum"
        return CloneIdentity(packageId = pkgId, appLabel = label)
    }

    fun incrementCloneCounter(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val cur = prefs.getInt(KEY_CLONE_COUNTER, 1)
        prefs.edit().putInt(KEY_CLONE_COUNTER, cur + 1).apply()
    }

    fun validateIdentity(context: Context, packageId: String, appLabel: String): String? =
        validateIdentity(
            currentPackageName = context.packageName,
            packageId = packageId,
            appLabel = appLabel
        )

    fun validateIdentity(
        currentPackageName: String,
        packageId: String,
        appLabel: String
    ): String? {
        val cleanPkg = packageId.trim()
        val cleanLabel = appLabel.trim()
        if (cleanLabel.isEmpty()) return "App name cannot be empty"
        if (cleanLabel.length > 30) return "App name must be 30 characters or less"
        if (!PACKAGE_ID_REGEX.matches(cleanPkg)) {
            return "Use lowercase package ID like com.aistudio.popup.clone2"
        }
        if (cleanPkg == currentPackageName) {
            return "New package ID must differ from $currentPackageName"
        }
        return null
    }

    fun buildAndInstallClone(
        context: Context,
        newPackageId: String,
        newAppLabel: String,
        onProgress: (String) -> Unit
    ) {
        val sourcePath = context.applicationInfo.sourceDir
        require(!sourcePath.isNullOrBlank()) { "Source APK path unavailable" }
        val sourceApk = File(sourcePath)
        require(sourceApk.exists() && sourceApk.canRead()) { "Cannot read installed APK" }

        val cloneDir = File(context.cacheDir, "clones").apply {
            if (exists()) {
                listFiles()?.forEach { it.delete() }
            } else {
                mkdirs()
            }
        }
        val outApk = File(cloneDir, "popup_${System.currentTimeMillis()}.apk")

        ApkV2Signer.repackageAndSign(
            sourceApk = sourceApk,
            outputSignedApk = outApk,
            oldPackageName = context.packageName,
            newPackageName = newPackageId.trim(),
            newAppLabel = newAppLabel.trim(),
            onProgress = onProgress
        )

        onProgress("Opening Android installer...")
        commitToPackageInstaller(
            context = context,
            apkFile = outApk,
            newPackageId = newPackageId.trim(),
            newAppLabel = newAppLabel.trim()
        )
    }

    fun cleanupCachedApks(context: Context) {
        runCatching {
            File(context.cacheDir, "clones").listFiles()?.forEach { it.delete() }
        }
    }

    private fun commitToPackageInstaller(
        context: Context,
        apkFile: File,
        newPackageId: String,
        newAppLabel: String
    ) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(newPackageId)
            setAppLabel(newAppLabel)
            setSize(apkFile.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
            }
        }

        val sessionId = installer.createSession(params)
        val session = installer.openSession(sessionId)
        try {
            session.openWrite("base.apk", 0L, apkFile.length()).use { out ->
                FileInputStream(apkFile).use { input ->
                    input.copyTo(out, bufferSize = 64 * 1024)
                }
                session.fsync(out)
            }

            val statusIntent = Intent(context, MainActivity::class.java).apply {
                action = MainActivity.actionCloneInstallStatus(context)
                putExtra(MainActivity.EXTRA_CLONE_PACKAGE_ID, newPackageId)
                putExtra(MainActivity.EXTRA_CLONE_LABEL, newAppLabel)
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val pendingFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val callbackPi = PendingIntent.getActivity(
                context,
                sessionId,
                statusIntent,
                pendingFlags
            )
            session.commit(callbackPi.intentSender)
        } catch (t: Throwable) {
            runCatching { session.abandon() }
            throw t
        } finally {
            runCatching { session.close() }
        }
    }

    private fun buildRandomSuffix(length: Int): String {
        val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"
        val sb = StringBuilder(length)
        repeat(length) {
            sb.append(alphabet[random.nextInt(alphabet.length)])
        }
        return sb.toString()
    }
}
