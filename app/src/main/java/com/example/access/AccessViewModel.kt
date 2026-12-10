package com.example.access

import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class AccessViewModel(
    private val repository: AccessRepository,
    private val currentUserId: String,
    private val deviceFingerprint: String,
    private val clonerViolation: String?,
    private val bootAnchorStore: BootAnchorStore? = null
) : ViewModel() {

    private val auth = Firebase.auth
    val isAdmin: Boolean = LicenseCatalog.isAdminUser(auth.currentUser)

    private val _gateState = MutableStateFlow<AccessGateState>(AccessGateState.Verifying)
    val gateState: StateFlow<AccessGateState> = _gateState.asStateFlow()

    private val _activationInProgress = MutableStateFlow(false)
    val activationInProgress: StateFlow<Boolean> = _activationInProgress.asStateFlow()

    private val _actionMessage = MutableStateFlow<String?>(null)
    val actionMessage: StateFlow<String?> = _actionMessage.asStateFlow()

    private var latestRecord: UserAccessRecord? = null
    private var serverNowAnchorSec: Long? = null
    private var elapsedAnchorSec: Long? = null
    private var consecutiveSyncFailures: Int = 0
    private var syncFailureMessage: String? = null
    private var syncErrorMessage: String? = null
    private var syncJob: Job? = null
    private var heartbeatJob: Job? = null
    private var countdownJob: Job? = null

    val adminUsersState: StateFlow<AdminStreamState<List<UserAccessRecord>>> =
        if (isAdmin) {
            repository.observeAllUsers()
                .map<List<UserAccessRecord>, AdminStreamState<List<UserAccessRecord>>> {
                    AdminStreamState.Success(it)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val rootError = firestoreError ?: error
                    Log.w(TAG, "Admin users stream error", rootError)
                    emit(AdminStreamState.Error(rootError.message ?: "Failed to load users"))
                }
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                    initialValue = AdminStreamState.Loading
                )
        } else {
            MutableStateFlow<AdminStreamState<List<UserAccessRecord>>>(
                AdminStreamState.Success(emptyList())
            ).asStateFlow()
        }

    val adminKeysState: StateFlow<AdminStreamState<List<LicenseKeyRecord>>> =
        if (isAdmin) {
            repository.observeAllLicenseKeys()
                .map<List<LicenseKeyRecord>, AdminStreamState<List<LicenseKeyRecord>>> {
                    AdminStreamState.Success(it)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val rootError = firestoreError ?: error
                    Log.w(TAG, "Admin keys stream error", rootError)
                    emit(AdminStreamState.Error(rootError.message ?: "Failed to load license keys"))
                }
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                    initialValue = AdminStreamState.Loading
                )
        } else {
            MutableStateFlow<AdminStreamState<List<LicenseKeyRecord>>>(
                AdminStreamState.Success(emptyList())
            ).asStateFlow()
        }

    init {
        if (isAdmin) {
            updateGateState(
                AccessGateState.Unlocked(
                    email = LicenseCatalog.resolvedEmail(auth.currentUser),
                    isAdmin = true,
                    activeKey = "ADMIN-MASTER",
                    durationDays = 0,
                    remainingSeconds = Long.MAX_VALUE,
                    expiresAtServerSeconds = Long.MAX_VALUE
                )
            )
        } else {
            val cached = MainProcessAccessState.getCachedAnchor(currentUserId)
                ?: bootAnchorStore?.restore(currentUserId, deviceFingerprint)
            if (cached != null) {
                latestRecord = cached.record
                serverNowAnchorSec = cached.serverNowSeconds
                elapsedAnchorSec = cached.anchorElapsedSeconds
                MainProcessAccessState.cacheVerifiedAnchor(currentUserId, cached)
                evaluateGateState()
                ensureBackgroundLoopsRunning()
            }
        }
        startObservingUser()
        syncWithServer(forceLockOnFailure = !isAdmin && serverNowAnchorSec == null)
        if (isAdmin) {
            viewModelScope.launch {
                repository.seedPresetLicenseKeysIfMissing()
            }
        }
    }

    private fun startObservingUser() {
        viewModelScope.launch {
            repository.observeUserAccess(currentUserId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val rootError = firestoreError ?: error
                    Log.w(TAG, "User stream error", rootError)
                    if (!isAdmin && serverNowAnchorSec == null) {
                        val msg = rootError.message ?: "Failed to verify account access."
                        syncErrorMessage = msg
                        updateGateState(AccessGateState.Error(msg))
                    }
                }
                .collect { record ->
                    if (record != null) {
                        latestRecord = record
                        MainProcessAccessState.updateCachedRecord(currentUserId, record)
                        bootAnchorStore?.updateRecord(currentUserId, deviceFingerprint, record)
                        evaluateGateState()
                    }
                }
        }
    }

    private fun updateGateState(newState: AccessGateState) {
        _gateState.value = newState
        if (newState is AccessGateState.Unlocked) {
            MainProcessAccessState.markUnlocked(newState)
        } else {
            MainProcessAccessState.clearAccessOnly()
        }
    }

    fun syncWithServer(forceLockOnFailure: Boolean = true) {
        if (!isAdmin && clonerViolation != null) {
            updateGateState(AccessGateState.ClonerDetected(clonerViolation))
            stopBackgroundLoops()
            return
        }

        if (syncJob?.isActive == true) {
            if (!forceLockOnFailure || serverNowAnchorSec != null) {
                return
            }
            syncJob?.cancel()
        }

        syncJob = viewModelScope.launch {
            if (forceLockOnFailure && !isAdmin && serverNowAnchorSec == null) {
                syncFailureMessage = null
                syncErrorMessage = null
                updateGateState(AccessGateState.Verifying)
            }
            val result = repository.ensureUserProfileAndSyncServerClock(deviceFingerprint)
            result.onSuccess { sync ->
                consecutiveSyncFailures = 0
                syncFailureMessage = null
                syncErrorMessage = null
                latestRecord = sync.record
                serverNowAnchorSec = sync.serverNowSeconds
                elapsedAnchorSec = sync.anchorElapsedSeconds
                MainProcessAccessState.cacheVerifiedAnchor(currentUserId, sync)
                bootAnchorStore?.save(currentUserId, deviceFingerprint, sync)
                evaluateGateState()
                ensureBackgroundLoopsRunning()
            }.onFailure { err ->
                consecutiveSyncFailures++
                if (isAdmin) {
                    return@onFailure
                }
                val root = extractFirestoreRootError(err)
                val isPermissionDenied = root is FirebaseFirestoreException &&
                    root.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                if (isPermissionDenied) {
                    val msg = root.message ?: "Access denied by security rules."
                    syncErrorMessage = msg
                    syncFailureMessage = null
                    updateGateState(AccessGateState.Error(msg))
                    stopBackgroundLoops()
                } else if (serverNowAnchorSec == null) {
                    val msg = err.message
                        ?: "Internet connection is required to verify server time and license validity."
                    syncFailureMessage = msg
                    syncErrorMessage = null
                    updateGateState(AccessGateState.NetworkVerificationRequired(msg))
                    stopBackgroundLoops()
                }
            }
        }
    }

    private fun currentServerTimeSeconds(): Long? {
        val anchorServer = serverNowAnchorSec ?: return null
        val anchorElapsed = elapsedAnchorSec ?: return null
        val nowElapsed = SystemClock.elapsedRealtime() / 1000L
        val delta = (nowElapsed - anchorElapsed).coerceAtLeast(0L)
        return anchorServer + delta
    }

    private fun evaluateGateState() {
        if (!isAdmin && clonerViolation != null) {
            updateGateState(AccessGateState.ClonerDetected(clonerViolation))
            stopBackgroundLoops()
            return
        }

        val record = latestRecord ?: return
        val email = record.email.ifBlank { LicenseCatalog.resolvedEmail(auth.currentUser) }

        if (record.blocked && !isAdmin) {
            updateGateState(
                AccessGateState.Blocked(
                    email = email,
                    reason = record.blockedReason.ifBlank { "Your access has been blocked by the administrator." }
                )
            )
            return
        }

        if (isAdmin) {
            updateGateState(
                AccessGateState.Unlocked(
                    email = email,
                    isAdmin = true,
                    activeKey = "ADMIN-MASTER",
                    durationDays = 0,
                    remainingSeconds = Long.MAX_VALUE,
                    expiresAtServerSeconds = Long.MAX_VALUE
                )
            )
            return
        }

        if (record.deviceId.isNotBlank() && record.deviceId != deviceFingerprint) {
            updateGateState(
                AccessGateState.DeviceMismatch(
                    email = email,
                    boundDeviceHint = record.deviceId.take(10)
                )
            )
            return
        }

        val durationDays = record.licenseDurationDays.toInt()
        val activatedAt = record.licenseActivatedAt
        if (durationDays !in listOf(1, 7, 30) || activatedAt == null || record.activeLicenseKey.isBlank()) {
            updateGateState(
                AccessGateState.NeedsLicenseKey(
                    email = email,
                    expiredKey = null,
                    wasExpired = false
                )
            )
            return
        }

        val serverNow = currentServerTimeSeconds()
        if (serverNow == null) {
            when {
                syncErrorMessage != null -> {
                    updateGateState(AccessGateState.Error(syncErrorMessage!!))
                }
                syncFailureMessage != null -> {
                    updateGateState(AccessGateState.NetworkVerificationRequired(syncFailureMessage!!))
                }
                else -> {
                    updateGateState(AccessGateState.Verifying)
                }
            }
            return
        }

        val expiresAtSec = activatedAt.seconds + durationDays.toLong() * SECONDS_PER_DAY
        val remaining = expiresAtSec - serverNow
        if (remaining <= 0L) {
            updateGateState(
                AccessGateState.NeedsLicenseKey(
                    email = email,
                    expiredKey = record.activeLicenseKey,
                    wasExpired = true
                )
            )
        } else {
            updateGateState(
                AccessGateState.Unlocked(
                    email = email,
                    isAdmin = false,
                    activeKey = record.activeLicenseKey,
                    durationDays = durationDays,
                    remainingSeconds = remaining,
                    expiresAtServerSeconds = expiresAtSec
                )
            )
        }
    }

    private fun ensureBackgroundLoopsRunning() {
        if (countdownJob?.isActive != true) {
            countdownJob = viewModelScope.launch {
                while (isActive) {
                    delay(1000L)
                    if (latestRecord != null && serverNowAnchorSec != null) {
                        evaluateGateState()
                    }
                }
            }
        }
        if (heartbeatJob?.isActive != true) {
            heartbeatJob = viewModelScope.launch {
                while (isActive) {
                    delay(SERVER_HEARTBEAT_INTERVAL_MS)
                    syncWithServer(forceLockOnFailure = false)
                }
            }
        }
    }

    private fun stopBackgroundLoops() {
        countdownJob?.cancel()
        countdownJob = null
        heartbeatJob?.cancel()
        heartbeatJob = null
    }

    fun redeemLicenseKey(rawKey: String) {
        if (!isAdmin && clonerViolation != null) {
            updateGateState(AccessGateState.ClonerDetected(clonerViolation))
            return
        }
        viewModelScope.launch {
            _activationInProgress.value = true
            _actionMessage.value = null
            val res = repository.redeemLicenseKey(rawKey, deviceFingerprint)
            res.onSuccess { redeemResult ->
                _actionMessage.value = "Activated ${LicenseCatalog.durationLabel(redeemResult.durationDays)} license!"
                val sync = redeemResult.syncSnapshot
                if (sync != null) {
                    consecutiveSyncFailures = 0
                    syncFailureMessage = null
                    syncErrorMessage = null
                    latestRecord = sync.record
                    serverNowAnchorSec = sync.serverNowSeconds
                    elapsedAnchorSec = sync.anchorElapsedSeconds
                    MainProcessAccessState.cacheVerifiedAnchor(currentUserId, sync)
                    bootAnchorStore?.save(currentUserId, deviceFingerprint, sync)
                    evaluateGateState()
                    ensureBackgroundLoopsRunning()
                } else {
                    syncWithServer(forceLockOnFailure = false)
                }
            }.onFailure { err ->
                val root = extractFirestoreRootError(err)
                _actionMessage.value = err.message ?: root.message ?: "Failed to redeem license key."
            }
            _activationInProgress.value = false
        }
    }

    fun clearActionMessage() {
        _actionMessage.value = null
    }

    // --- Admin Actions ---

    fun toggleUserBlock(target: UserAccessRecord) {
        if (!isAdmin) return
        if (LicenseCatalog.isAdminEmail(target.email)) {
            _actionMessage.value = "Admin account cannot be blocked."
            return
        }
        viewModelScope.launch {
            val newBlocked = !target.blocked
            val res = repository.setUserBlocked(
                targetUid = target.userId,
                blocked = newBlocked,
                reason = if (newBlocked) "Blocked by Admin" else ""
            )
            res.onSuccess {
                _actionMessage.value = if (newBlocked) {
                    "Blocked ${target.email}"
                } else {
                    "Unblocked ${target.email}"
                }
            }.onFailure { err ->
                _actionMessage.value = extractFirestoreRootError(err).message ?: "Action failed"
            }
        }
    }

    fun resetUserDevice(target: UserAccessRecord) {
        if (!isAdmin) return
        viewModelScope.launch {
            val res = repository.resetUserDeviceBinding(target.userId)
            res.onSuccess {
                _actionMessage.value = "Device binding reset for ${target.email}"
            }.onFailure { err ->
                _actionMessage.value = extractFirestoreRootError(err).message ?: "Reset failed"
            }
        }
    }

    fun seedPresetKeys() {
        if (!isAdmin) return
        viewModelScope.launch {
            val res = repository.seedPresetLicenseKeysIfMissing()
            res.onSuccess { added ->
                _actionMessage.value = if (added > 0) {
                    "Added $added missing preset license keys."
                } else {
                    "All 30 preset keys are already synced."
                }
            }.onFailure { err ->
                _actionMessage.value = extractFirestoreRootError(err).message ?: "Failed to seed keys"
            }
        }
    }

    fun generateExtraKey(durationDays: Int) {
        if (!isAdmin) return
        viewModelScope.launch {
            val res = repository.createCustomLicenseKey(durationDays)
            res.onSuccess { code ->
                _actionMessage.value = "Created ${LicenseCatalog.durationLabel(durationDays)} key: $code"
            }.onFailure { err ->
                _actionMessage.value = extractFirestoreRootError(err).message ?: "Failed to create key"
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        syncJob?.cancel()
        stopBackgroundLoops()
        MainProcessAccessState.clearAccessOnly()
    }

    private companion object {
        const val TAG = "AccessVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
        const val SECONDS_PER_DAY = 86_400L
        const val SERVER_HEARTBEAT_INTERVAL_MS = 45_000L
    }
}
