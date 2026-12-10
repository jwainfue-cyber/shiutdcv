package com.example.access

import android.content.Context
import android.os.SystemClock
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.MemoryCacheSettings
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom

object FirestoreProvider {
    @Volatile
    private var configured = false

    fun get(context: Context): FirebaseFirestore {
        val appCtx = context.applicationContext
        val dbId = appCtx.getString(R.string.firestore_database_id)
        val db = FirebaseFirestore.getInstance(dbId)
        if (!configured) {
            synchronized(this) {
                if (!configured) {
                    runCatching {
                        db.firestoreSettings = FirebaseFirestoreSettings.Builder()
                            .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build())
                            .build()
                    }
                    configured = true
                }
            }
        }
        return db
    }
}

class AccessRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(FirestoreProvider.get(context))

    private val random = SecureRandom()

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private fun requireEmail(): String {
        val email = LicenseCatalog.resolvedEmail(auth.currentUser)
        require(email.length >= 3) { "Verified Google email is required." }
        return email
    }

    private fun currentDisplayName(): String {
        return auth.currentUser?.displayName?.trim().orEmpty().take(100)
    }

    fun observeUserAccess(userId: String): Flow<UserAccessRecord?> = flow {
        if (userId.isBlank()) {
            emit(null)
            return@flow
        }
        withTimeoutOrNull(4_000L) {
            auth.currentUser?.getIdToken(false)?.awaitTask()
        }
        val path = "users/$userId"
        emitAll(
            db.collection("users").document(userId)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            UserAccessRecord::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else {
                        null
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    private fun isTransientFirestoreFailure(error: Throwable): Boolean {
        if (error is kotlinx.coroutines.TimeoutCancellationException) return true
        val root = extractFirestoreRootError(error)
        return root is FirebaseFirestoreException && (
            root.code == FirebaseFirestoreException.Code.UNAVAILABLE ||
                root.code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED ||
                root.code == FirebaseFirestoreException.Code.ABORTED ||
                root.code == FirebaseFirestoreException.Code.UNAUTHENTICATED
            )
    }

    suspend fun ensureUserProfileAndSyncServerClock(deviceFingerprint: String): Result<ServerSyncSnapshot> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val currentUser = auth.currentUser
                ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
            val uid = requireUserId()
            // Warm auth token on cold start after process kill so Firestore gRPC attaches fresh credentials immediately
            withTimeoutOrNull(4_000L) {
                currentUser.getIdToken(false).awaitTask()
            }
            val email = requireEmail()
            val displayName = currentDisplayName()
            require(deviceFingerprint.length in 16..128) { "Invalid device fingerprint" }

            val userRef = db.collection("users").document(uid)
            docPath = userRef.path

            var lastAttemptError: Exception? = null
            var syncedSnapshot: ServerSyncSnapshot? = null

            for (attempt in 0..1) {
                try {
                    val freshServerSnap = withTimeout(SERVER_OP_TIMEOUT_MS) {
                        val existingSnap = userRef.get(Source.SERVER).awaitTask()
                        if (!existingSnap.exists()) {
                            val createPayload = mapOf(
                                "userId" to uid,
                                "email" to email,
                                "displayName" to displayName,
                                "blocked" to false,
                                "deviceId" to deviceFingerprint,
                                "activeLicenseKey" to "",
                                "licenseDurationDays" to 0L,
                                "lastSeenServerAt" to FieldValue.serverTimestamp(),
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                            userRef.set(createPayload).awaitTask()
                        } else {
                            try {
                                userRef.update(
                                    mapOf(
                                        "email" to email,
                                        "displayName" to displayName,
                                        "lastSeenServerAt" to FieldValue.serverTimestamp(),
                                        "updatedAt" to FieldValue.serverTimestamp()
                                    )
                                ).awaitTask()
                            } catch (updateErr: Exception) {
                                val root = extractFirestoreRootError(updateErr)
                                if (root is FirebaseFirestoreException &&
                                    root.code == FirebaseFirestoreException.Code.NOT_FOUND
                                ) {
                                    val createPayload = mapOf(
                                        "userId" to uid,
                                        "email" to email,
                                        "displayName" to displayName,
                                        "blocked" to false,
                                        "deviceId" to deviceFingerprint,
                                        "activeLicenseKey" to "",
                                        "licenseDurationDays" to 0L,
                                        "lastSeenServerAt" to FieldValue.serverTimestamp(),
                                        "createdAt" to FieldValue.serverTimestamp(),
                                        "updatedAt" to FieldValue.serverTimestamp()
                                    )
                                    userRef.set(createPayload).awaitTask()
                                } else {
                                    throw updateErr
                                }
                            }
                        }

                        runCatching { db.waitForPendingWrites().awaitTask() }
                        userRef.get(Source.SERVER).awaitTask()
                    }
                    var record = freshServerSnap.toObject(
                        UserAccessRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.NONE
                    ) ?: throw IllegalStateException("Failed to deserialize user access profile.")

                    if (record.deviceId.isBlank() && !record.blocked) {
                        withTimeout(SERVER_OP_TIMEOUT_MS) {
                            userRef.update(
                                mapOf(
                                    "deviceId" to deviceFingerprint,
                                    "lastSeenServerAt" to FieldValue.serverTimestamp(),
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            ).awaitTask()
                        }
                        record = record.copy(deviceId = deviceFingerprint)
                    }

                    val serverNowSeconds = freshServerSnap.getTimestamp("lastSeenServerAt")?.seconds
                        ?: freshServerSnap.getTimestamp("updatedAt")?.seconds
                        ?: freshServerSnap.getTimestamp(
                            "lastSeenServerAt",
                            DocumentSnapshot.ServerTimestampBehavior.PREVIOUS
                        )?.seconds
                        ?: freshServerSnap.getTimestamp(
                            "updatedAt",
                            DocumentSnapshot.ServerTimestampBehavior.PREVIOUS
                        )?.seconds
                        ?: fetchGoogleServerTimeSeconds()
                        ?: throw IllegalStateException("Server timestamp unavailable.")
                    val anchorElapsedSeconds = SystemClock.elapsedRealtime() / 1000L

                    syncedSnapshot = ServerSyncSnapshot(
                        record = record,
                        serverNowSeconds = serverNowSeconds,
                        anchorElapsedSeconds = anchorElapsedSeconds
                    )
                    break
                } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                    lastAttemptError = IllegalStateException("Server verification timed out. Please retry.", e)
                    if (attempt == 0) {
                        withTimeoutOrNull(4_000L) {
                            currentUser.getIdToken(true).awaitTask()
                        }
                        delay(250L)
                    } else {
                        throw lastAttemptError
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastAttemptError = e
                    val root = extractFirestoreRootError(e)
                    val isAuthIssue = root is FirebaseFirestoreException && (
                        root.code == FirebaseFirestoreException.Code.UNAUTHENTICATED ||
                            root.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                        )
                    if (attempt == 0 && (isTransientFirestoreFailure(e) || isAuthIssue)) {
                        withTimeoutOrNull(4_000L) {
                            currentUser.getIdToken(true).awaitTask()
                        }
                        delay(300L)
                    } else {
                        throw e
                    }
                }
            }

            Result.success(syncedSnapshot ?: throw (lastAttemptError ?: IllegalStateException("Sync failed")))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun redeemLicenseKey(rawKey: String, deviceFingerprint: String): Result<RedeemLicenseResult> {
        val normalizedKey = LicenseCatalog.normalizeKey(rawKey)
        var docPath = "license_keys/$normalizedKey"
        return try {
            val uid = requireUserId()
            val email = requireEmail()
            val displayName = currentDisplayName()
            require(deviceFingerprint.length in 16..128) { "Invalid device fingerprint" }
            require(normalizedKey.length in 6..64 && normalizedKey.matches(Regex("^[a-zA-Z0-9_\\-]+$"))) {
                "Enter a valid license key format (e.g. MB1D-XXXX-XXXX)."
            }

            val userRef = db.collection("users").document(uid)
            val keyRef = db.collection("license_keys").document(normalizedKey)
            docPath = keyRef.path

            // Ensure user profile exists on server before running atomic redemption transaction
            withTimeoutOrNull(4_000L) {
                auth.currentUser?.getIdToken(false)?.awaitTask()
            }
            val preCheckSnap = withTimeout(SERVER_OP_TIMEOUT_MS) {
                userRef.get(Source.SERVER).awaitTask()
            }
            if (!preCheckSnap.exists()) {
                ensureUserProfileAndSyncServerClock(deviceFingerprint).getOrThrow()
            }

            var redeemedDays: Int? = null
            var lastTxError: Exception? = null
            for (attempt in 0..1) {
                try {
                    redeemedDays = db.runTransaction { transaction ->
                        val userSnap = transaction.get(userRef)
                        if (!userSnap.exists()) {
                            throw IllegalStateException("User profile not initialized. Please retry.")
                        }
                        if (userSnap.getBoolean("blocked") == true) {
                            throw IllegalStateException("Your account is blocked by admin.")
                        }

                        val keySnap = transaction.get(keyRef)
                        val durationDays: Long = if (keySnap.exists()) {
                            val alreadyUsed = keySnap.getBoolean("used") == true
                            if (alreadyUsed) {
                                throw IllegalStateException("This license key has already been used.")
                            }
                            val days = keySnap.getLong("durationDays") ?: 0L
                            if (days !in listOf(1L, 7L, 30L)) {
                                throw IllegalStateException("License key has invalid duration.")
                            }
                            days
                        } else {
                            val presetDays = LicenseCatalog.findPresetDuration(normalizedKey)
                                ?: throw IllegalStateException("Invalid or unknown license key.")
                            presetDays.toLong()
                        }

                        if (keySnap.exists()) {
                            transaction.update(
                                keyRef,
                                mapOf(
                                    "used" to true,
                                    "redeemedByUid" to uid,
                                    "redeemedByEmail" to email,
                                    "redeemedDeviceId" to deviceFingerprint,
                                    "redeemedAt" to FieldValue.serverTimestamp()
                                )
                            )
                        } else {
                            transaction.set(
                                keyRef,
                                mapOf(
                                    "durationDays" to durationDays,
                                    "used" to true,
                                    "createdAt" to FieldValue.serverTimestamp(),
                                    "redeemedByUid" to uid,
                                    "redeemedByEmail" to email,
                                    "redeemedDeviceId" to deviceFingerprint,
                                    "redeemedAt" to FieldValue.serverTimestamp()
                                )
                            )
                        }

                        transaction.update(
                            userRef,
                            mapOf(
                                "activeLicenseKey" to normalizedKey,
                                "licenseDurationDays" to durationDays,
                                "licenseActivatedAt" to FieldValue.serverTimestamp(),
                                "deviceId" to deviceFingerprint,
                                "lastSeenServerAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp(),
                                "email" to email,
                                "displayName" to displayName
                            )
                        )

                        durationDays.toInt()
                    }.awaitTask()
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastTxError = e
                    if (attempt == 0 && isTransientFirestoreFailure(e)) {
                        delay(350L)
                    } else {
                        throw e
                    }
                }
            }

            val finalDays = redeemedDays ?: throw (lastTxError ?: IllegalStateException("License activation failed."))

            // Best-effort authoritative server snapshot right after transaction commit
            val syncSnapshot = runCatching {
                val freshSnap = withTimeout(SERVER_OP_TIMEOUT_MS) {
                    userRef.get(Source.SERVER).awaitTask()
                }
                val record = freshSnap.toObject(
                    UserAccessRecord::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.NONE
                )
                val serverNowSeconds = freshSnap.getTimestamp("lastSeenServerAt")?.seconds
                    ?: freshSnap.getTimestamp("licenseActivatedAt")?.seconds
                    ?: freshSnap.getTimestamp(
                        "lastSeenServerAt",
                        DocumentSnapshot.ServerTimestampBehavior.PREVIOUS
                    )?.seconds
                    ?: fetchGoogleServerTimeSeconds()
                if (record != null && serverNowSeconds != null) {
                    ServerSyncSnapshot(
                        record = record,
                        serverNowSeconds = serverNowSeconds,
                        anchorElapsedSeconds = SystemClock.elapsedRealtime() / 1000L
                    )
                } else {
                    null
                }
            }.getOrNull()

            Result.success(RedeemLicenseResult(durationDays = finalDays, syncSnapshot = syncSnapshot))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            val root = extractFirestoreRootError(e)
            val friendly = when {
                root is FirebaseFirestoreException && (
                    root.code == FirebaseFirestoreException.Code.UNAVAILABLE ||
                        root.code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED
                    ) -> IllegalStateException(
                    "Network issue while verifying license key. Check your internet connection and try again.",
                    e
                )
                else -> e
            }
            Result.failure(friendly)
        }
    }

    // --- Admin Control Methods (mda800039@gmail.com only) ---

    fun observeAllUsers(): Flow<List<UserAccessRecord>> = flow {
        val uid = requireUserId()
        check(LicenseCatalog.isAdminUser(auth.currentUser)) { "Admin privileges required." }
        emitAll(
            db.collection("users")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        UserAccessRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt?.seconds ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, "users")
                    }
                    throw error
                }
        )
    }

    fun observeAllLicenseKeys(): Flow<List<LicenseKeyRecord>> = flow {
        val uid = requireUserId()
        check(LicenseCatalog.isAdminUser(auth.currentUser)) { "Admin privileges required." }
        emitAll(
            db.collection("license_keys")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        LicenseKeyRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedWith(compareBy<LicenseKeyRecord> { it.used }.thenBy { it.durationDays }.thenBy { it.id })
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, "license_keys")
                    }
                    throw error
                }
        )
    }

    suspend fun setUserBlocked(targetUid: String, blocked: Boolean, reason: String = ""): Result<Unit> {
        val path = "users/$targetUid"
        return try {
            requireUserId()
            check(LicenseCatalog.isAdminUser(auth.currentUser)) { "Admin privileges required." }
            require(targetUid.isNotBlank()) { "Target user ID required." }
            val cleanReason = reason.trim().take(200)
            val updates = mutableMapOf<String, Any>(
                "blocked" to blocked,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (blocked) {
                updates["blockedReason"] = cleanReason.ifBlank { "Blocked by admin" }
            } else {
                updates["blockedReason"] = ""
            }
            db.collection("users").document(targetUid).update(updates).awaitTask()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun resetUserDeviceBinding(targetUid: String): Result<Unit> {
        val path = "users/$targetUid"
        return try {
            requireUserId()
            check(LicenseCatalog.isAdminUser(auth.currentUser)) { "Admin privileges required." }
            require(targetUid.isNotBlank()) { "Target user ID required." }
            db.collection("users").document(targetUid).update(
                mapOf(
                    "deviceId" to "",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).awaitTask()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun seedPresetLicenseKeysIfMissing(): Result<Int> {
        return try {
            requireUserId()
            check(LicenseCatalog.isAdminUser(auth.currentUser)) { "Admin privileges required." }

            val existingSnap = db.collection("license_keys").get(Source.SERVER).awaitTask()
            val existingIds = existingSnap.documents.map { it.id }.toSet()
            val missing = LicenseCatalog.allPresetKeys.filter { it.code !in existingIds }
            if (missing.isEmpty()) {
                return Result.success(0)
            }

            val batch = db.batch()
            missing.forEach { preset ->
                val ref = db.collection("license_keys").document(preset.code)
                batch.set(
                    ref,
                    mapOf(
                        "durationDays" to preset.durationDays.toLong(),
                        "used" to false,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().awaitTask()
            Result.success(missing.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "license_keys")
            Result.failure(e)
        }
    }

    suspend fun createCustomLicenseKey(durationDays: Int): Result<String> {
        return try {
            requireUserId()
            check(LicenseCatalog.isAdminUser(auth.currentUser)) { "Admin privileges required." }
            require(durationDays in listOf(1, 7, 30)) { "Duration must be 1, 7, or 30 days." }

            val prefix = when (durationDays) {
                1 -> "MB1D"
                7 -> "MB7D"
                else -> "MB1M"
            }
            val code = "$prefix-${randomBlock(4)}-${randomBlock(4)}"
            db.collection("license_keys").document(code).set(
                mapOf(
                    "durationDays" to durationDays.toLong(),
                    "used" to false,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).awaitTask()
            Result.success(code)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "license_keys")
            Result.failure(e)
        }
    }

    private fun randomBlock(len: Int): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val sb = StringBuilder(len)
        repeat(len) {
            sb.append(chars[random.nextInt(chars.length)])
        }
        return sb.toString()
    }

    private suspend fun fetchGoogleServerTimeSeconds(): Long? = withContext(Dispatchers.IO) {
        val endpoints = listOf(
            "https://clients3.google.com/generate_204",
            "https://www.google.com/generate_204"
        )
        for (url in endpoints) {
            val ts = runCatching {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "HEAD"
                    connectTimeout = 4_000
                    readTimeout = 4_000
                    useCaches = false
                }
                try {
                    conn.connect()
                    val dateMs = conn.date
                    if (dateMs > 1_700_000_000_000L) dateMs / 1000L else null
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
            if (ts != null) return@withContext ts
        }
        null
    }

    private companion object {
        const val SERVER_OP_TIMEOUT_MS = 8_000L
    }
}
