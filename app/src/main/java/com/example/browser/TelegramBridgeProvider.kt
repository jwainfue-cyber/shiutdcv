package com.example.browser

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Bundle

/**
 * Runs in the main application process so the isolated :telegram process can
 * synchronously query Auto / xAuto state and exchange credentials/OTP/cookies safely.
 */
class TelegramBridgeProvider : ContentProvider() {

    override fun onCreate(): Boolean {
        context?.let { TelegramAutomationBus.ensureInitialized(it) }
        return true
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val ctx = context ?: return Bundle()
        if (method == METHOD_CHECK_ACCESS) {
            return Bundle().apply {
                putBoolean(EXTRA_ACCESS_UNLOCKED, com.example.access.MainProcessAccessState.isCurrentlyUnlocked())
            }
        }
        TelegramAutomationBus.ensureInitialized(ctx)

        val state = when (method) {
            METHOD_GET_STATE -> TelegramAutomationBus.snapshot()
            METHOD_START_CHAIN -> TelegramAutomationBus.startChain(ctx)
            METHOD_SAVE_USERNAME -> TelegramAutomationBus.saveUsername(ctx, arg.orEmpty())
            METHOD_SAVE_EMAIL -> TelegramAutomationBus.saveEmail(
                ctx,
                email = arg.orEmpty(),
                blockedOtpsJson = extras?.getString(EXTRA_BLOCKED_OTPS).orEmpty()
            )
            METHOD_SAVE_OTP -> TelegramAutomationBus.saveOtp(
                ctx,
                otp = arg.orEmpty(),
                blockedOtpsJson = extras?.getString(EXTRA_BLOCKED_OTPS).orEmpty()
            )
            METHOD_MARK_GET_CODE_CLICKED -> TelegramAutomationBus.markGetCodeClicked(ctx)
            METHOD_UPDATE_BLOCKED_OTPS -> {
                TelegramAutomationBus.updateBlockedOtps(ctx, arg.orEmpty())
                TelegramAutomationBus.snapshot()
            }
            METHOD_COOKIES_CONFIRMED -> TelegramAutomationBus.onCookiesConfirmed(ctx)
            METHOD_RESET_FLOW -> TelegramAutomationBus.resetForNextAttempt(ctx, arg.orEmpty())
            METHOD_SET_TELEGRAM_OPEN -> {
                TelegramAutomationBus.setTelegramOpen(arg == "true")
                TelegramAutomationBus.snapshot()
            }

            // xAuto methods
            METHOD_START_X_CHAIN -> TelegramAutomationBus.startXChain(ctx)
            METHOD_SAVE_X_CREDS -> TelegramAutomationBus.saveXCredentials(
                ctx,
                username = arg.orEmpty(),
                password = extras?.getString(EXTRA_X_PASSWORD).orEmpty()
            )
            METHOD_SAVE_X_EMAIL -> TelegramAutomationBus.saveXEmail(
                ctx,
                email = arg.orEmpty(),
                blockedOtpsJson = extras?.getString(EXTRA_BLOCKED_OTPS).orEmpty()
            )
            METHOD_SAVE_X_SIGNUP_OTP -> TelegramAutomationBus.saveXSignupOtp(
                ctx,
                otp = arg.orEmpty(),
                blockedOtpsJson = extras?.getString(EXTRA_BLOCKED_OTPS).orEmpty()
            )
            METHOD_SAVE_X_2FA_OTP -> TelegramAutomationBus.saveX2faOtp(
                ctx,
                otp = arg.orEmpty(),
                blockedOtpsJson = extras?.getString(EXTRA_BLOCKED_OTPS).orEmpty()
            )
            METHOD_UPDATE_X_BLOCKED_OTPS -> TelegramAutomationBus.updateXBlockedOtps(ctx, arg.orEmpty())
            METHOD_X_COMPLETED_CONFIRMED -> TelegramAutomationBus.onXCompletedConfirmed(ctx)
            METHOD_RESET_X_FLOW -> TelegramAutomationBus.resetXFlow(ctx, arg.orEmpty())
            else -> TelegramAutomationBus.snapshot()
        }

        return state.toBundle()
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        const val METHOD_GET_STATE = "get_state"
        const val METHOD_START_CHAIN = "start_chain"
        const val METHOD_SAVE_USERNAME = "save_username"
        const val METHOD_SAVE_EMAIL = "save_email"
        const val METHOD_SAVE_OTP = "save_otp"
        const val METHOD_MARK_GET_CODE_CLICKED = "mark_get_code_clicked"
        const val METHOD_UPDATE_BLOCKED_OTPS = "update_blocked_otps"
        const val METHOD_COOKIES_CONFIRMED = "cookies_confirmed"
        const val METHOD_RESET_FLOW = "reset_flow"
        const val METHOD_SET_TELEGRAM_OPEN = "set_telegram_open"

        const val METHOD_START_X_CHAIN = "start_x_chain"
        const val METHOD_SAVE_X_CREDS = "save_x_creds"
        const val METHOD_SAVE_X_EMAIL = "save_x_email"
        const val METHOD_SAVE_X_SIGNUP_OTP = "save_x_signup_otp"
        const val METHOD_SAVE_X_2FA_OTP = "save_x_2fa_otp"
        const val METHOD_UPDATE_X_BLOCKED_OTPS = "update_x_blocked_otps"
        const val METHOD_X_COMPLETED_CONFIRMED = "x_completed_confirmed"
        const val METHOD_RESET_X_FLOW = "reset_x_flow"

        const val EXTRA_BLOCKED_OTPS = "blocked_otps"
        const val EXTRA_X_PASSWORD = "x_password"
        const val METHOD_CHECK_ACCESS = "check_access"
        const val EXTRA_ACCESS_UNLOCKED = "access_unlocked"

        fun authorityUri(context: Context): Uri =
            Uri.parse("content://${context.packageName}.telegrambridge")
    }
}

private fun AutomationBridgeState.toBundle(): Bundle = Bundle().apply {
    putBoolean("auto_enabled", autoEnabled)
    putString("phase", phase.name)
    putLong("cycle_id", cycleId)
    putString("ig_user", igUser)
    putString("ig_email", igEmail)
    putString("ig_otp", igOtp)
    putString("ig_blocked_otps", igBlockedOtpsJson)
    putString("ig_last_filled_otp", igLastFilledOtp)
    putString("captured_cookies", capturedCookies)
    putString("status_message", statusMessage)
    putLong("ig_email_refresh_nonce", igEmailRefreshNonce)
    putLong("ig_get_code_clicked_at_ms", igGetCodeClickedAtMs)
    putBoolean("x_auto_enabled", xAutoEnabled)
    putString("x_phase", xPhase.name)
    putLong("x_cycle_id", xCycleId)
    putString("x_username", xUsername)
    putString("x_password", xPassword)
    putString("x_email", xEmail)
    putString("x_signup_otp", xSignupOtp)
    putString("x_2fa_otp", x2faOtp)
    putString("x_blocked_otps", xBlockedOtpsJson)
    putString("x_last_filled_signup_otp", xLastFilledSignupOtp)
    putString("x_last_filled_2fa_otp", xLastFilled2faOtp)
    putString("x_2fa_key", x2faKey)
    putString("x_2fa_totp_code", x2faTotpCode)
    putString("x_cookies", xCookies)
    putLong("x_2fa_otp_retry_nonce", x2faOtpRetryNonce)
    putBoolean("x_2fa_confirmed", x2faConfirmed)
    putInt("x_same_creds_retry_count", xSameCredsRetryCount)
}

private fun Bundle?.toBridgeState(): AutomationBridgeState {
    if (this == null) return AutomationBridgeState()
    val phaseName = getString("phase", AutomationPhase.IDLE.name)
    val parsedPhase = runCatching { AutomationPhase.valueOf(phaseName) }.getOrDefault(AutomationPhase.IDLE)
    val xPhaseName = getString("x_phase", XAutomationPhase.IDLE.name)
    val parsedXPhase = runCatching { XAutomationPhase.valueOf(xPhaseName) }.getOrDefault(XAutomationPhase.IDLE)
    return AutomationBridgeState(
        autoEnabled = getBoolean("auto_enabled", false),
        phase = parsedPhase,
        cycleId = getLong("cycle_id", 0L),
        igUser = getString("ig_user", "").orEmpty(),
        igEmail = getString("ig_email", "").orEmpty(),
        igOtp = getString("ig_otp", "").orEmpty(),
        igBlockedOtpsJson = getString("ig_blocked_otps", "[]").orEmpty(),
        igLastFilledOtp = getString("ig_last_filled_otp", "").orEmpty(),
        capturedCookies = getString("captured_cookies", "").orEmpty(),
        statusMessage = getString("status_message", "").orEmpty(),
        igEmailRefreshNonce = getLong("ig_email_refresh_nonce", 0L),
        igGetCodeClickedAtMs = getLong("ig_get_code_clicked_at_ms", 0L),
        xAutoEnabled = getBoolean("x_auto_enabled", false),
        xPhase = parsedXPhase,
        xCycleId = getLong("x_cycle_id", 0L),
        xUsername = getString("x_username", "").orEmpty(),
        xPassword = getString("x_password", "").orEmpty(),
        xEmail = getString("x_email", "").orEmpty(),
        xSignupOtp = getString("x_signup_otp", "").orEmpty(),
        x2faOtp = getString("x_2fa_otp", "").orEmpty(),
        xBlockedOtpsJson = getString("x_blocked_otps", "[]").orEmpty(),
        xLastFilledSignupOtp = getString("x_last_filled_signup_otp", "").orEmpty(),
        xLastFilled2faOtp = getString("x_last_filled_2fa_otp", "").orEmpty(),
        x2faKey = getString("x_2fa_key", "").orEmpty(),
        x2faTotpCode = getString("x_2fa_totp_code", "").orEmpty(),
        xCookies = getString("x_cookies", "").orEmpty(),
        x2faOtpRetryNonce = getLong("x_2fa_otp_retry_nonce", 0L),
        x2faConfirmed = getBoolean("x_2fa_confirmed", false),
        xSameCredsRetryCount = getInt("x_same_creds_retry_count", 0)
    )
}

/**
 * Client used inside the :telegram process to call TelegramBridgeProvider in the main process.
 */
object TelegramBridgeClient {

    private fun call(context: Context, method: String, arg: String? = null, extras: Bundle? = null): AutomationBridgeState {
        return runCatching {
            val result = context.contentResolver.call(
                TelegramBridgeProvider.authorityUri(context),
                method,
                arg,
                extras
            )
            result.toBridgeState()
        }.getOrDefault(AutomationBridgeState())
    }

    fun isAccessUnlocked(context: Context): Boolean {
        return runCatching {
            val result = context.contentResolver.call(
                TelegramBridgeProvider.authorityUri(context),
                TelegramBridgeProvider.METHOD_CHECK_ACCESS,
                null,
                null
            )
            result?.getBoolean(TelegramBridgeProvider.EXTRA_ACCESS_UNLOCKED, false) == true
        }.getOrDefault(false)
    }

    fun getState(context: Context): AutomationBridgeState =
        call(context, TelegramBridgeProvider.METHOD_GET_STATE)

    fun startChain(context: Context): AutomationBridgeState =
        call(context, TelegramBridgeProvider.METHOD_START_CHAIN)

    fun saveUsername(context: Context, username: String): AutomationBridgeState =
        call(context, TelegramBridgeProvider.METHOD_SAVE_USERNAME, arg = username)

    fun saveEmail(context: Context, email: String, blockedOtpsJson: String): AutomationBridgeState {
        val extras = Bundle().apply {
            putString(TelegramBridgeProvider.EXTRA_BLOCKED_OTPS, blockedOtpsJson)
        }
        return call(context, TelegramBridgeProvider.METHOD_SAVE_EMAIL, arg = email, extras = extras)
    }

    fun saveOtp(context: Context, otp: String, blockedOtpsJson: String): AutomationBridgeState {
        val extras = Bundle().apply {
            putString(TelegramBridgeProvider.EXTRA_BLOCKED_OTPS, blockedOtpsJson)
        }
        return call(context, TelegramBridgeProvider.METHOD_SAVE_OTP, arg = otp, extras = extras)
    }

    fun markGetCodeClicked(context: Context): AutomationBridgeState =
        call(context, TelegramBridgeProvider.METHOD_MARK_GET_CODE_CLICKED)

    fun updateBlockedOtps(context: Context, blockedOtpsJson: String): AutomationBridgeState =
        call(context, TelegramBridgeProvider.METHOD_UPDATE_BLOCKED_OTPS, arg = blockedOtpsJson)

    fun confirmCookiesSent(context: Context): AutomationBridgeState =
        call(context, TelegramBridgeProvider.METHOD_COOKIES_CONFIRMED)

    fun resetFlow(context: Context, reason: String): AutomationBridgeState =
        call(context, TelegramBridgeProvider.METHOD_RESET_FLOW, arg = reason)

    fun setTelegramOpen(context: Context, open: Boolean) {
        call(context, TelegramBridgeProvider.METHOD_SET_TELEGRAM_OPEN, arg = if (open) "true" else "false")
    }

    fun startXChain(context: Context): AutomationBridgeState =
        call(context, TelegramBridgeProvider.METHOD_START_X_CHAIN)

    fun saveXCredentials(context: Context, username: String, password: String): AutomationBridgeState {
        val extras = Bundle().apply {
            putString(TelegramBridgeProvider.EXTRA_X_PASSWORD, password)
        }
        return call(context, TelegramBridgeProvider.METHOD_SAVE_X_CREDS, arg = username, extras = extras)
    }

    fun saveXEmail(context: Context, email: String, blockedOtpsJson: String): AutomationBridgeState {
        val extras = Bundle().apply {
            putString(TelegramBridgeProvider.EXTRA_BLOCKED_OTPS, blockedOtpsJson)
        }
        return call(context, TelegramBridgeProvider.METHOD_SAVE_X_EMAIL, arg = email, extras = extras)
    }

    fun saveXSignupOtp(context: Context, otp: String, blockedOtpsJson: String): AutomationBridgeState {
        val extras = Bundle().apply {
            putString(TelegramBridgeProvider.EXTRA_BLOCKED_OTPS, blockedOtpsJson)
        }
        return call(context, TelegramBridgeProvider.METHOD_SAVE_X_SIGNUP_OTP, arg = otp, extras = extras)
    }

    fun saveX2faOtp(context: Context, otp: String, blockedOtpsJson: String): AutomationBridgeState {
        val extras = Bundle().apply {
            putString(TelegramBridgeProvider.EXTRA_BLOCKED_OTPS, blockedOtpsJson)
        }
        return call(context, TelegramBridgeProvider.METHOD_SAVE_X_2FA_OTP, arg = otp, extras = extras)
    }

    fun updateXBlockedOtps(context: Context, blockedOtpsJson: String): AutomationBridgeState =
        call(context, TelegramBridgeProvider.METHOD_UPDATE_X_BLOCKED_OTPS, arg = blockedOtpsJson)

    fun confirmXCompleted(context: Context): AutomationBridgeState =
        call(context, TelegramBridgeProvider.METHOD_X_COMPLETED_CONFIRMED)

    fun resetXFlow(context: Context, reason: String): AutomationBridgeState =
        call(context, TelegramBridgeProvider.METHOD_RESET_X_FLOW, arg = reason)
}
