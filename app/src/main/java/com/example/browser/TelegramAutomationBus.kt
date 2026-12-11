package com.example.browser

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

enum class AutomationPhase {
    IDLE,
    RUNNING_TASKL1,
    RUNNING_PAYGO,
    REFRESH_PAYGO_EMAIL,
    IG_SIGNUP,
    NEED_OTP,
    OTP_READY,
    SEND_COOKIES
}

enum class XAutomationPhase {
    IDLE,
    WAIT_MMX_CREDS,
    WAIT_TAKSLY_EMAIL,
    X_SIGNUP,
    NEED_X_SIGNUP_OTP,
    X_SIGNUP_OTP_READY,
    X_TWO_FACTOR_ENROLL,
    NEED_X_2FA_OTP,
    X_2FA_OTP_READY,
    SEND_MMX_2FA_AND_COOKIES
}

data class AutomationBridgeState(
    val autoEnabled: Boolean = false,
    val phase: AutomationPhase = AutomationPhase.IDLE,
    val cycleId: Long = 0L,
    val igUser: String = "",
    val igEmail: String = "",
    val igOtp: String = "",
    val igBlockedOtpsJson: String = "[]",
    val igLastFilledOtp: String = "",
    val capturedCookies: String = "",
    val statusMessage: String = "",
    val igEmailRefreshNonce: Long = 0L,
    val igGetCodeClickedAtMs: Long = 0L,
    val xAutoEnabled: Boolean = false,
    val xPhase: XAutomationPhase = XAutomationPhase.IDLE,
    val xCycleId: Long = 0L,
    val xUsername: String = "",
    val xPassword: String = "",
    val xEmail: String = "",
    val xSignupOtp: String = "",
    val x2faOtp: String = "",
    val xBlockedOtpsJson: String = "[]",
    val xLastFilledSignupOtp: String = "",
    val xLastFilled2faOtp: String = "",
    val x2faKey: String = "",
    val x2faTotpCode: String = "",
    val xCookies: String = "",
    val x2faOtpRetryNonce: Long = 0L,
    val x2faConfirmed: Boolean = false,
    val xSameCredsRetryCount: Int = 0
) {
    fun toJsonString(): String {
        return JSONObject().apply {
            put("autoEnabled", autoEnabled)
            put("phase", phase.name)
            put("cycleId", cycleId)
            put("igUser", igUser)
            put("igEmail", igEmail)
            put("igOtp", igOtp)
            put("igBlockedOtps", runCatching { JSONArray(igBlockedOtpsJson) }.getOrDefault(JSONArray()))
            put("igLastFilledOtp", igLastFilledOtp)
            put("hasCapturedCookies", capturedCookies.isNotBlank())
            put("capturedCookies", capturedCookies)
            put("statusMessage", statusMessage)
            put("igEmailRefreshNonce", igEmailRefreshNonce)
            put("igGetCodeClickedAtMs", igGetCodeClickedAtMs)
            put("xAutoEnabled", xAutoEnabled)
            put("xPhase", xPhase.name)
            put("xCycleId", xCycleId)
            put("xUsername", xUsername)
            put("xPassword", xPassword)
            put("xEmail", xEmail)
            put("xSignupOtp", xSignupOtp)
            put("x2faOtp", x2faOtp)
            put("xBlockedOtps", runCatching { JSONArray(xBlockedOtpsJson) }.getOrDefault(JSONArray()))
            put("xLastFilledSignupOtp", xLastFilledSignupOtp)
            put("xLastFilled2faOtp", xLastFilled2faOtp)
            put("x2faKey", x2faKey)
            put("x2faTotpCode", x2faTotpCode)
            put("hasXCookies", xCookies.isNotBlank())
            put("xCookies", xCookies)
            put("x2faOtpRetryNonce", x2faOtpRetryNonce)
            put("x2faConfirmed", x2faConfirmed)
            put("xSameCredsRetryCount", xSameCredsRetryCount)
        }.toString()
    }
}

/**
 * Main-process state hub shared with the isolated :telegram process via TelegramBridgeProvider.
 */
object TelegramAutomationBus {

    private const val PREFS_NAME = "blast_auto_bridge"
    private const val KEY_AUTO_ENABLED = "auto_enabled"
    private const val KEY_BLOCKED_OTPS = "blocked_otps"
    private const val KEY_X_AUTO_ENABLED = "x_auto_enabled"
    private const val KEY_X_BLOCKED_OTPS = "x_blocked_otps"

    const val MAX_X_SAME_CREDS_RETRIES = 2

    private val lock = Any()
    private val _state = MutableStateFlow(AutomationBridgeState())
    val state: StateFlow<AutomationBridgeState> = _state.asStateFlow()

    @Volatile
    private var prefsLoaded = false

    @Volatile
    private var telegramWindowVisible = false

    @Volatile
    private var boundXCycleId: Long = -1L

    @Volatile
    private var boundXBrowserId: String = ""

    private val reportedIgPageKeys = ConcurrentHashMap<String, String>()
    private val reportedXPageKeys = ConcurrentHashMap<String, String>()

    fun reportIgPageKey(browserId: String, key: String) {
        if (browserId.isBlank() || key.isBlank()) return
        reportedIgPageKeys[browserId] = key
    }

    fun getReportedIgPageKey(browserId: String): String =
        if (browserId.isBlank()) "" else reportedIgPageKeys[browserId].orEmpty()

    fun clearReportedIgPageKey(browserId: String = "") {
        if (browserId.isBlank()) reportedIgPageKeys.clear() else reportedIgPageKeys.remove(browserId)
    }

    fun reportXPageKey(browserId: String, key: String) {
        if (browserId.isBlank() || key.isBlank()) return
        reportedXPageKeys[browserId] = key
    }

    fun getReportedXPageKey(browserId: String): String =
        if (browserId.isBlank()) "" else reportedXPageKeys[browserId].orEmpty()

    fun clearReportedXPageKey(browserId: String = "") {
        if (browserId.isBlank()) reportedXPageKeys.clear() else reportedXPageKeys.remove(browserId)
    }

    fun setTelegramOpen(open: Boolean) {
        telegramWindowVisible = open
    }

    fun isTelegramOpen(): Boolean = telegramWindowVisible

    fun bindXCycleBrowser(cycleId: Long, browserId: String) {
        synchronized(lock) {
            boundXCycleId = cycleId
            boundXBrowserId = browserId
        }
    }

    fun getBoundXBrowserId(): String = boundXBrowserId

    fun isBoundXBrowser(browserId: String, cycleId: Long? = null): Boolean {
        if (browserId.isBlank()) return false
        val boundId = boundXBrowserId
        val boundCid = boundXCycleId
        if (boundId.isBlank() || boundId != browserId) return false
        if (cycleId != null && cycleId > 0L && boundCid > 0L && boundCid != cycleId) return false
        return true
    }

    private fun clearBoundXBrowserLocked() {
        boundXCycleId = -1L
        boundXBrowserId = ""
    }

    fun ensureInitialized(context: Context) {
        if (prefsLoaded) return
        synchronized(lock) {
            if (prefsLoaded) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val savedAuto = prefs.getBoolean(KEY_AUTO_ENABLED, false)
            val savedBlocked = prefs.getString(KEY_BLOCKED_OTPS, "[]").orEmpty().ifBlank { "[]" }
            val savedXAuto = prefs.getBoolean(KEY_X_AUTO_ENABLED, false)
            val savedXBlocked = prefs.getString(KEY_X_BLOCKED_OTPS, "[]").orEmpty().ifBlank { "[]" }
            _state.value = _state.value.copy(
                autoEnabled = savedAuto && !savedXAuto,
                igBlockedOtpsJson = savedBlocked,
                xAutoEnabled = savedXAuto,
                xPhase = if (savedXAuto) XAutomationPhase.WAIT_MMX_CREDS else XAutomationPhase.IDLE,
                xCycleId = if (savedXAuto) 1L else 0L,
                xBlockedOtpsJson = savedXBlocked
            )
            prefsLoaded = true
        }
    }

    fun snapshot(): AutomationBridgeState = _state.value

    fun setAutoEnabled(context: Context, enabled: Boolean) {
        ensureInitialized(context)
        synchronized(lock) {
            val editor = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            editor.putBoolean(KEY_AUTO_ENABLED, enabled)
            if (enabled) {
                editor.putBoolean(KEY_X_AUTO_ENABLED, false)
            }
            editor.apply()

            _state.value = if (enabled) {
                _state.value.copy(
                    autoEnabled = true,
                    xAutoEnabled = false,
                    xPhase = XAutomationPhase.IDLE,
                    statusMessage = "Auto enabled"
                )
            } else {
                reportedIgPageKeys.clear()
                _state.value.copy(
                    autoEnabled = false,
                    phase = AutomationPhase.IDLE,
                    igUser = "",
                    igEmail = "",
                    igOtp = "",
                    igLastFilledOtp = "",
                    capturedCookies = "",
                    igGetCodeClickedAtMs = 0L,
                    statusMessage = "Auto disabled"
                )
            }
        }
    }

    fun startChain(context: Context): AutomationBridgeState {
        ensureInitialized(context)
        synchronized(lock) {
            if (!_state.value.autoEnabled) return _state.value
            val cur = _state.value
            val next = cur.copy(
                autoEnabled = true,
                phase = AutomationPhase.RUNNING_TASKL1,
                cycleId = cur.cycleId + 1L,
                igUser = "",
                igEmail = "",
                igOtp = "",
                igBlockedOtpsJson = "[]",
                igLastFilledOtp = "",
                capturedCookies = "",
                igGetCodeClickedAtMs = 0L,
                statusMessage = "Starting Taskl1 chain..."
            )
            persistBlockedOtps(context, "[]")
            _state.value = next
            return next
        }
    }

    fun saveUsername(context: Context, username: String): AutomationBridgeState {
        ensureInitialized(context)
        synchronized(lock) {
            if (!_state.value.autoEnabled) return _state.value
            val cleaned = username.trim()
            val next = _state.value.copy(
                phase = AutomationPhase.RUNNING_PAYGO,
                igUser = cleaned,
                statusMessage = "Captured username: $cleaned"
            )
            _state.value = next
            return next
        }
    }

    fun saveEmail(context: Context, email: String, blockedOtpsJson: String): AutomationBridgeState {
        ensureInitialized(context)
        synchronized(lock) {
            if (!_state.value.autoEnabled) return _state.value
            val safeBlocked = blockedOtpsJson.ifBlank { "[]" }
            persistBlockedOtps(context, safeBlocked)
            val next = _state.value.copy(
                phase = AutomationPhase.IG_SIGNUP,
                igEmail = email.trim(),
                igOtp = "",
                igLastFilledOtp = "",
                igBlockedOtpsJson = safeBlocked,
                igGetCodeClickedAtMs = 0L,
                statusMessage = "Captured email: ${email.trim()}"
            )
            _state.value = next
            return next
        }
    }

    fun requestFreshEmailAfterRestriction(context: Context, failedEmail: String): AutomationBridgeState {
        ensureInitialized(context)
        synchronized(lock) {
            val cur = _state.value
            if (!cur.autoEnabled) return cur
            reportedIgPageKeys.clear()
            val cleanedFailed = failedEmail.trim()
            val next = cur.copy(
                phase = AutomationPhase.REFRESH_PAYGO_EMAIL,
                igEmail = "",
                igOtp = "",
                igLastFilledOtp = "",
                igEmailRefreshNonce = cur.igEmailRefreshNonce + 1L,
                igGetCodeClickedAtMs = 0L,
                statusMessage = if (cleanedFailed.isNotBlank()) {
                    "Mail restricted ($cleanedFailed) — fetching new email from PayGoBot..."
                } else {
                    "Mail restricted — fetching new email from PayGoBot..."
                }
            )
            _state.value = next
            return next
        }
    }

    fun requestOtp(context: Context): Boolean {
        ensureInitialized(context)
        synchronized(lock) {
            val cur = _state.value
            if (!cur.autoEnabled) return false
            if (cur.igEmail.isBlank()) return false
            if (cur.igOtp.length == 6 && cur.igOtp != cur.igLastFilledOtp) return false
            if (cur.phase == AutomationPhase.NEED_OTP) return false
            _state.value = cur.copy(
                phase = AutomationPhase.NEED_OTP,
                igOtp = "",
                igGetCodeClickedAtMs = 0L,
                statusMessage = "Fetching fresh OTP from PayGoBot..."
            )
            return true
        }
    }

    fun markGetCodeClicked(context: Context): AutomationBridgeState {
        ensureInitialized(context)
        synchronized(lock) {
            val cur = _state.value
            if (!cur.autoEnabled || cur.phase != AutomationPhase.NEED_OTP) return cur
            val next = cur.copy(igGetCodeClickedAtMs = System.currentTimeMillis())
            _state.value = next
            return next
        }
    }

    fun saveOtp(context: Context, otp: String, blockedOtpsJson: String): AutomationBridgeState {
        ensureInitialized(context)
        synchronized(lock) {
            if (!_state.value.autoEnabled) return _state.value
            val safeBlocked = blockedOtpsJson.ifBlank { _state.value.igBlockedOtpsJson }
            persistBlockedOtps(context, safeBlocked)
            val next = _state.value.copy(
                phase = AutomationPhase.OTP_READY,
                igOtp = otp.trim(),
                igBlockedOtpsJson = safeBlocked,
                igGetCodeClickedAtMs = 0L,
                statusMessage = "Fresh OTP captured: ${otp.trim()}"
            )
            _state.value = next
            return next
        }
    }

    fun updateBlockedOtps(context: Context, blockedOtpsJson: String) {
        ensureInitialized(context)
        synchronized(lock) {
            val safeBlocked = blockedOtpsJson.ifBlank { "[]" }
            persistBlockedOtps(context, safeBlocked)
            _state.value = _state.value.copy(igBlockedOtpsJson = safeBlocked)
        }
    }

    fun markOtpFilled(context: Context, otp: String) {
        ensureInitialized(context)
        synchronized(lock) {
            _state.value = _state.value.copy(
                igLastFilledOtp = otp.trim(),
                phase = AutomationPhase.IG_SIGNUP,
                igGetCodeClickedAtMs = 0L
            )
        }
    }

    fun saveCapturedCookies(context: Context, cookies: String): AutomationBridgeState {
        ensureInitialized(context)
        synchronized(lock) {
            if (!_state.value.autoEnabled) return _state.value
            val next = _state.value.copy(
                phase = AutomationPhase.SEND_COOKIES,
                capturedCookies = cookies,
                statusMessage = "Cookies captured! Sending to Taskl1..."
            )
            _state.value = next
            return next
        }
    }

    fun onCookiesConfirmed(context: Context): AutomationBridgeState {
        ensureInitialized(context)
        synchronized(lock) {
            val cur = _state.value
            val keepAuto = cur.autoEnabled
            val nextCycle = cur.cycleId + 1L
            reportedIgPageKeys.clear()
            persistBlockedOtps(context, "[]")
            val next = cur.copy(
                autoEnabled = keepAuto,
                phase = if (keepAuto) AutomationPhase.RUNNING_TASKL1 else AutomationPhase.IDLE,
                cycleId = nextCycle,
                igUser = "",
                igEmail = "",
                igOtp = "",
                igBlockedOtpsJson = "[]",
                igLastFilledOtp = "",
                capturedCookies = "",
                igGetCodeClickedAtMs = 0L,
                statusMessage = if (keepAuto) "Account confirmed! Restarting loop..." else "Account confirmed"
            )
            _state.value = next
            return next
        }
    }

    fun resetForNextAttempt(context: Context, reason: String): AutomationBridgeState {
        ensureInitialized(context)
        synchronized(lock) {
            val cur = _state.value
            val keepAuto = cur.autoEnabled
            val nextCycle = cur.cycleId + 1L
            reportedIgPageKeys.clear()
            persistBlockedOtps(context, "[]")
            val next = cur.copy(
                autoEnabled = keepAuto,
                phase = if (keepAuto) AutomationPhase.RUNNING_TASKL1 else AutomationPhase.IDLE,
                cycleId = nextCycle,
                igUser = "",
                igEmail = "",
                igOtp = "",
                igBlockedOtpsJson = "[]",
                igLastFilledOtp = "",
                capturedCookies = "",
                igGetCodeClickedAtMs = 0L,
                statusMessage = reason
            )
            _state.value = next
            return next
        }
    }

    // ==================== xAuto (Twitter/X + 2FA + Cookies) ====================

    fun setXAutoEnabled(context: Context, enabled: Boolean): AutomationBridgeState {
        ensureInitialized(context)
        synchronized(lock) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val editor = prefs.edit().putBoolean(KEY_X_AUTO_ENABLED, enabled)
            if (enabled) {
                editor.putBoolean(KEY_AUTO_ENABLED, false)
                editor.putString(KEY_X_BLOCKED_OTPS, "[]")
            }
            editor.apply()

            val cur = _state.value
            clearBoundXBrowserLocked()
            reportedXPageKeys.clear()
            val next = if (enabled) {
                cur.copy(
                    autoEnabled = false,
                    phase = AutomationPhase.IDLE,
                    xAutoEnabled = true,
                    xPhase = XAutomationPhase.WAIT_MMX_CREDS,
                    xCycleId = cur.xCycleId + 1L,
                    xUsername = "",
                    xPassword = "",
                    xEmail = "",
                    xSignupOtp = "",
                    x2faOtp = "",
                    xBlockedOtpsJson = "[]",
                    xLastFilledSignupOtp = "",
                    xLastFilled2faOtp = "",
                    x2faKey = "",
                    x2faTotpCode = "",
                    xCookies = "",
                    x2faOtpRetryNonce = 0L,
                    x2faConfirmed = false,
                    xSameCredsRetryCount = 0,
                    statusMessage = "xAuto ON — opening Telegram bots"
                )
            } else {
                cur.copy(
                    xAutoEnabled = false,
                    xPhase = XAutomationPhase.IDLE,
                    xUsername = "",
                    xPassword = "",
                    xEmail = "",
                    xSignupOtp = "",
                    x2faOtp = "",
                    xLastFilledSignupOtp = "",
                    xLastFilled2faOtp = "",
                    x2faKey = "",
                    x2faTotpCode = "",
                    xCookies = "",
                    x2faOtpRetryNonce = 0L,
                    x2faConfirmed = false,
                    xSameCredsRetryCount = 0,
                    statusMessage = "xAuto OFF"
                )
            }
            _state.value = next
            return next
        }
    }

    fun startXChain(context: Context): AutomationBridgeState {
        ensureInitialized(context)
        synchronized(lock) {
            val cur = _state.value
            if (!cur.xAutoEnabled) return cur
            persistXBlockedOtps(context, "[]")
            clearBoundXBrowserLocked()
            val next = cur.copy(
                xPhase = XAutomationPhase.WAIT_MMX_CREDS,
                xCycleId = cur.xCycleId + 1L,
                xUsername = "",
                xPassword = "",
                xEmail = "",
                xSignupOtp = "",
                x2faOtp = "",
                xBlockedOtpsJson = "[]",
                xLastFilledSignupOtp = "",
                xLastFilled2faOtp = "",
                x2faKey = "",
                x2faTotpCode = "",
                xCookies = "",
                x2faOtpRetryNonce = 0L,
                x2faConfirmed = false,
                xSameCredsRetryCount = 0,
                statusMessage = "Starting xAuto cycle..."
            )
            _state.value = next
            return next
        }
    }

    fun saveXCredentials(context: Context, username: String, password: String): AutomationBridgeState {
        ensureInitialized(context)
        synchronized(lock) {
            val cur = _state.value
            if (!cur.xAutoEnabled) return cur
            val cleanUser = username.trim().removePrefix("@")
            val cleanPass = password.trim()
            clearBoundXBrowserLocked()
            val next = cur.copy(
                xPhase = XAutomationPhase.WAIT_TAKSLY_EMAIL,
                xUsername = cleanUser,
                xPassword = cleanPass,
                xEmail = "",
                xSignupOtp = "",
                x2faOtp = "",
                xLastFilledSignupOtp = "",
                xLastFilled2faOtp = "",
                x2faKey = "",
                x2faTotpCode = "",
                xCookies = "",
                x2faOtpRetryNonce = 0L,
                x2faConfirmed = false,
                xSameCredsRetryCount = 0,
                statusMessage = "MMX captured @$cleanUser"
            )
            _state.value = next
            return next
        }
    }

    fun saveXEmail(context: Context, email: String, blockedOtpsJson: String): AutomationBridgeState {
        ensureInitialized(context)
        synchronized(lock) {
            val cur = _state.value
            if (!cur.xAutoEnabled) return cur
            val safeBlocked = blockedOtpsJson.ifBlank { "[]" }
            persistXBlockedOtps(context, safeBlocked)
            clearBoundXBrowserLocked()
            val next = cur.copy(
                xPhase = XAutomationPhase.X_SIGNUP,
                xEmail = email.trim(),
                xSignupOtp = "",
                x2faOtp = "",
                xBlockedOtpsJson = safeBlocked,
                xLastFilledSignupOtp = "",
                xLastFilled2faOtp = "",
                x2faKey = "",
                x2faTotpCode = "",
                xCookies = "",
                x2faOtpRetryNonce = 0L,
                x2faConfirmed = false,
                xSameCredsRetryCount = 0,
                statusMessage = "Taksly captured ${email.trim()}"
            )
            _state.value = next
            return next
        }
    }

    fun updateXBlockedOtps(context: Context, blockedOtpsJson: String): AutomationBridgeState {
        ensureInitialized(context)
        synchronized(lock) {
            val safeBlocked = blockedOtpsJson.ifBlank { "[]" }
            persistXBlockedOtps(context, safeBlocked)
            val next = _state.value.copy(xBlockedOtpsJson = safeBlocked)
            _state.value = next
            return next
        }
    }

    fun requestXSignupOtp(context: Context): Boolean {
        ensureInitialized(context)
        synchronized(lock) {
            val cur = _state.value
            if (!cur.xAutoEnabled || cur.xEmail.isBlank()) return false
            if (cur.xSignupOtp.length == 6 && cur.xSignupOtp != cur.xLastFilledSignupOtp) return false
            if (cur.xPhase == XAutomationPhase.NEED_X_SIGNUP_OTP) return false
            _state.value = cur.copy(
                xPhase = XAutomationPhase.NEED_X_SIGNUP_OTP,
                xSignupOtp = "",
                statusMessage = "Requesting X signup OTP from Taksly..."
            )
            return true
        }
    }

    fun saveXSignupOtp(context: Context, otp: String, blockedOtpsJson: String): AutomationBridgeState {
        ensureInitialized(context)
        synchronized(lock) {
            val cur = _state.value
            if (!cur.xAutoEnabled) return cur
            val safeBlocked = mergeBlockedJson(cur.xBlockedOtpsJson, blockedOtpsJson, otp)
            persistXBlockedOtps(context, safeBlocked)
            val next = cur.copy(
                xPhase = XAutomationPhase.X_SIGNUP_OTP_READY,
                xSignupOtp = otp.trim(),
                xBlockedOtpsJson = safeBlocked,
                statusMessage = "X signup OTP ready: ${otp.trim()}"
            )
            _state.value = next
            return next
        }
    }

    fun markXSignupOtpFilled(context: Context, otp: String) {
        ensureInitialized(context)
        synchronized(lock) {
            val cur = _state.value
            val safeBlocked = mergeBlockedJson(cur.xBlockedOtpsJson, "[]", otp)
            persistXBlockedOtps(context, safeBlocked)
            _state.value = cur.copy(
                xLastFilledSignupOtp = otp.trim(),
                xBlockedOtpsJson = safeBlocked,
                xPhase = XAutomationPhase.X_SIGNUP
            )
        }
    }

    fun requestX2faOtp(context: Context, forceRetry: Boolean): Boolean {
        ensureInitialized(context)
        synchronized(lock) {
            val cur = _state.value
            if (!cur.xAutoEnabled) return false
            if (!forceRetry && cur.x2faOtp.length == 6 && cur.x2faOtp != cur.xLastFilled2faOtp) return false
            if (!forceRetry && cur.xPhase == XAutomationPhase.NEED_X_2FA_OTP) return false
            var safeBlocked = cur.xBlockedOtpsJson
            if (cur.x2faOtp.length == 6) {
                safeBlocked = mergeBlockedJson(safeBlocked, "[]", cur.x2faOtp)
            }
            if (cur.xLastFilled2faOtp.length == 6) {
                safeBlocked = mergeBlockedJson(safeBlocked, "[]", cur.xLastFilled2faOtp)
            }
            persistXBlockedOtps(context, safeBlocked)
            _state.value = cur.copy(
                xPhase = XAutomationPhase.NEED_X_2FA_OTP,
                x2faOtp = "",
                xBlockedOtpsJson = safeBlocked,
                x2faOtpRetryNonce = cur.x2faOtpRetryNonce + 1L,
                statusMessage = if (forceRetry) "Retrying extra 2FA code from Taksly..." else "Requesting extra 2FA code from Taksly..."
            )
            return true
        }
    }

    fun saveX2faOtp(context: Context, otp: String, blockedOtpsJson: String): AutomationBridgeState {
        ensureInitialized(context)
        synchronized(lock) {
            val cur = _state.value
            if (!cur.xAutoEnabled) return cur
            val safeBlocked = mergeBlockedJson(cur.xBlockedOtpsJson, blockedOtpsJson, otp)
            persistXBlockedOtps(context, safeBlocked)
            val next = cur.copy(
                xPhase = XAutomationPhase.X_2FA_OTP_READY,
                x2faOtp = otp.trim(),
                xBlockedOtpsJson = safeBlocked,
                statusMessage = "2FA email OTP ready: ${otp.trim()}"
            )
            _state.value = next
            return next
        }
    }

    fun markX2faOtpFilled(context: Context, otp: String) {
        ensureInitialized(context)
        synchronized(lock) {
            val cur = _state.value
            val safeBlocked = mergeBlockedJson(cur.xBlockedOtpsJson, "[]", otp)
            persistXBlockedOtps(context, safeBlocked)
            _state.value = cur.copy(
                xLastFilled2faOtp = otp.trim(),
                xBlockedOtpsJson = safeBlocked,
                xPhase = XAutomationPhase.X_TWO_FACTOR_ENROLL
            )
        }
    }

    fun saveX2faKeyAndTotp(
        context: Context,
        formattedKey: String,
        totpCode: String,
        cycleId: Long = -1L
    ): AutomationBridgeState {
        ensureInitialized(context)
        synchronized(lock) {
            val cur = _state.value
            if (!cur.xAutoEnabled) return cur
            if (cycleId > 0L && cur.xCycleId != cycleId) return cur
            val next = cur.copy(
                xPhase = XAutomationPhase.X_TWO_FACTOR_ENROLL,
                x2faKey = formattedKey.trim(),
                x2faTotpCode = totpCode.trim(),
                x2faConfirmed = false,
                statusMessage = "TOTP generated from QR"
            )
            _state.value = next
            return next
        }
    }

    fun saveXCompletedData(
        context: Context,
        formattedKey: String,
        cookies: String,
        cycleId: Long = -1L
    ): AutomationBridgeState {
        ensureInitialized(context)
        synchronized(lock) {
            val cur = _state.value
            if (!cur.xAutoEnabled) return cur
            if (cycleId > 0L && cur.xCycleId != cycleId) return cur
            val nextKey = formattedKey.trim()
            if (nextKey.isBlank()) return cur
            val next = cur.copy(
                xPhase = XAutomationPhase.SEND_MMX_2FA_AND_COOKIES,
                x2faKey = nextKey,
                xCookies = cookies,
                x2faConfirmed = true,
                statusMessage = "Sending 2FA key & X cookies to Master Mine..."
            )
            _state.value = next
            return next
        }
    }

    fun onXCompletedConfirmed(context: Context): AutomationBridgeState {
        ensureInitialized(context)
        synchronized(lock) {
            val cur = _state.value
            val keepX = cur.xAutoEnabled
            val nextCycle = cur.xCycleId + 1L
            persistXBlockedOtps(context, "[]")
            clearBoundXBrowserLocked()
            reportedXPageKeys.clear()
            val next = cur.copy(
                xAutoEnabled = keepX,
                xPhase = if (keepX) XAutomationPhase.WAIT_MMX_CREDS else XAutomationPhase.IDLE,
                xCycleId = nextCycle,
                xUsername = "",
                xPassword = "",
                xEmail = "",
                xSignupOtp = "",
                x2faOtp = "",
                xBlockedOtpsJson = "[]",
                xLastFilledSignupOtp = "",
                xLastFilled2faOtp = "",
                x2faKey = "",
                x2faTotpCode = "",
                xCookies = "",
                x2faOtpRetryNonce = 0L,
                x2faConfirmed = false,
                xSameCredsRetryCount = 0,
                statusMessage = if (keepX) "X account done! Restarting cycle..." else "X account done"
            )
            _state.value = next
            return next
        }
    }

    fun resetXFlow(context: Context, reason: String): AutomationBridgeState {
        ensureInitialized(context)
        synchronized(lock) {
            val cur = _state.value
            val keepX = cur.xAutoEnabled
            val nextCycle = cur.xCycleId + 1L
            persistXBlockedOtps(context, "[]")
            clearBoundXBrowserLocked()
            reportedXPageKeys.clear()
            val next = cur.copy(
                xAutoEnabled = keepX,
                xPhase = if (keepX) XAutomationPhase.WAIT_MMX_CREDS else XAutomationPhase.IDLE,
                xCycleId = nextCycle,
                xUsername = "",
                xPassword = "",
                xEmail = "",
                xSignupOtp = "",
                x2faOtp = "",
                xBlockedOtpsJson = "[]",
                xLastFilledSignupOtp = "",
                xLastFilled2faOtp = "",
                x2faKey = "",
                x2faTotpCode = "",
                xCookies = "",
                x2faOtpRetryNonce = 0L,
                x2faConfirmed = false,
                xSameCredsRetryCount = 0,
                statusMessage = reason
            )
            _state.value = next
            return next
        }
    }

    fun retryXSameCredsAfterHumanVerification(context: Context, reason: String): AutomationBridgeState {
        ensureInitialized(context)
        synchronized(lock) {
            val cur = _state.value
            if (!cur.xAutoEnabled ||
                cur.xEmail.isBlank() ||
                cur.xUsername.isBlank() ||
                cur.xPassword.isBlank() ||
                cur.xSameCredsRetryCount >= MAX_X_SAME_CREDS_RETRIES
            ) {
                return resetXFlow(context, reason)
            }
            val nextCycle = cur.xCycleId + 1L
            val nextRetryCount = cur.xSameCredsRetryCount + 1
            clearBoundXBrowserLocked()
            val next = cur.copy(
                xAutoEnabled = true,
                xPhase = XAutomationPhase.X_SIGNUP,
                xCycleId = nextCycle,
                xSignupOtp = "",
                x2faOtp = "",
                xLastFilledSignupOtp = "",
                xLastFilled2faOtp = "",
                x2faKey = "",
                x2faTotpCode = "",
                xCookies = "",
                x2faOtpRetryNonce = 0L,
                x2faConfirmed = false,
                xSameCredsRetryCount = nextRetryCount,
                statusMessage = "$reason — retrying in new browser ($nextRetryCount/$MAX_X_SAME_CREDS_RETRIES)"
            )
            _state.value = next
            return next
        }
    }

    private fun mergeBlockedJson(aJson: String, bJson: String, extraCode: String = ""): String {
        val set = LinkedHashSet<String>()
        runCatching {
            val a = JSONArray(aJson)
            for (i in 0 until a.length()) {
                val v = a.optString(i).trim()
                if (v.length == 6 && v.all { it.isDigit() }) set.add(v)
            }
        }
        runCatching {
            val b = JSONArray(bJson)
            for (i in 0 until b.length()) {
                val v = b.optString(i).trim()
                if (v.length == 6 && v.all { it.isDigit() }) set.add(v)
            }
        }
        val cleanExtra = extraCode.trim()
        if (cleanExtra.length == 6 && cleanExtra.all { it.isDigit() }) {
            set.add(cleanExtra)
        }
        return JSONArray(set.toList()).toString()
    }

    private fun persistBlockedOtps(context: Context, blockedJson: String) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_BLOCKED_OTPS, blockedJson)
            .apply()
    }

    private fun persistXBlockedOtps(context: Context, blockedJson: String) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_X_BLOCKED_OTPS, blockedJson)
            .apply()
    }
}
