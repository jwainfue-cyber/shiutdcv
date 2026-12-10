package com.example.access

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class UserAccessRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val email: String = "",
    val displayName: String = "",
    val blocked: Boolean = false,
    val blockedReason: String = "",
    val deviceId: String = "",
    val activeLicenseKey: String = "",
    val licenseDurationDays: Long = 0L,
    @ServerTimestamp val licenseActivatedAt: Timestamp? = null,
    @ServerTimestamp val lastSeenServerAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class LicenseKeyRecord(
    @DocumentId val id: String = "",
    val durationDays: Long = 0L,
    val used: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    val redeemedByUid: String = "",
    val redeemedByEmail: String = "",
    val redeemedDeviceId: String = "",
    @ServerTimestamp val redeemedAt: Timestamp? = null
)

data class ServerSyncSnapshot(
    val record: UserAccessRecord,
    val serverNowSeconds: Long,
    val anchorElapsedSeconds: Long
)

data class RedeemLicenseResult(
    val durationDays: Int,
    val syncSnapshot: ServerSyncSnapshot?
)

sealed interface AccessGateState {
    data object Unauthenticated : AccessGateState
    data object Verifying : AccessGateState
    data class ClonerDetected(val reason: String) : AccessGateState
    data class Blocked(val email: String, val reason: String) : AccessGateState
    data class DeviceMismatch(val email: String, val boundDeviceHint: String) : AccessGateState
    data class NeedsLicenseKey(
        val email: String,
        val expiredKey: String? = null,
        val wasExpired: Boolean = false
    ) : AccessGateState
    data class NetworkVerificationRequired(val message: String) : AccessGateState
    data class Unlocked(
        val email: String,
        val isAdmin: Boolean,
        val activeKey: String,
        val durationDays: Int,
        val remainingSeconds: Long,
        val expiresAtServerSeconds: Long
    ) : AccessGateState
    data class Error(val message: String) : AccessGateState
}

sealed interface AdminStreamState<out T> {
    data object Loading : AdminStreamState<Nothing>
    data class Success<T>(val data: T) : AdminStreamState<T>
    data class Error(val message: String) : AdminStreamState<Nothing>
}
