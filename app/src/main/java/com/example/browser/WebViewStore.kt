package com.example.browser

import android.Manifest
import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.core.content.ContextCompat
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.provider.MediaStore
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.HttpAuthHandler
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebViewDatabase
import android.widget.FrameLayout
import androidx.webkit.Profile
import androidx.webkit.ProfileStore
import androidx.webkit.ScriptHandler
import androidx.webkit.ServiceWorkerControllerCompat
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocketFactory
import kotlin.coroutines.resume

data class WebViewCallbacks(
    val onPageStarted: (tabId: String, url: String) -> Unit,
    val onPageFinished: (tabId: String, url: String, canGoBack: Boolean, canGoForward: Boolean) -> Unit,
    val onUrlChanged: (tabId: String, url: String, canGoBack: Boolean, canGoForward: Boolean) -> Unit,
    val onTitleChanged: (tabId: String, title: String) -> Unit,
    val onProgress: (tabId: String, progress: Int) -> Unit,
    val onOpenInNewTab: (browserId: String, url: String) -> Unit,
    val onFileChooser: (callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams) -> Boolean,
    val onProxyHttpAuth: (handler: HttpAuthHandler) -> Boolean,
    val onProxyOrNetworkError: (description: String) -> Unit,
    val onInfoMessage: (message: String) -> Unit,
    val onMultiProfileStatus: (supported: Boolean) -> Unit,
    val onVerifyLocalCaCert: (error: SslError?) -> Boolean = { false },
    val onRequestOtpFromTelegram: () -> Unit = {},
    val onHumanOrErrorDetected: (reason: String) -> Unit = {},
    val onMailRestrictionDetected: (failedEmail: String) -> Unit = {},
    val onSignupCompletedCandidate: (browserId: String) -> Unit = {},
    val onRequestXOtpFromTelegram: (isExtra2fa: Boolean) -> Unit = {},
    val onXAccountCreated: (browserId: String, cycleId: Long) -> Unit = { _, _ -> },
    val onXCompletedAndSendToTelegram: (browserId: String, cycleId: Long) -> Unit = { _, _ -> },
    val onXHumanOrErrorDetected: (browserId: String, reason: String) -> Unit = { _, _ -> }
)

data class BrowserIdentitySnapshot(
    val customUserAgent: String,
    val identitySeed: Long,
    val profileLabel: String = "",
    val phoneProfileId: String = "",
    val desktopModeEnabled: Boolean = false
)

data class DownloadProxyConfig(
    val host: String,
    val port: Int,
    val protocol: TunnelProtocol = TunnelProtocol.HTTP,
    val username: String = "",
    val password: String = "",
    val sslSocketFactory: SSLSocketFactory? = null,
    val isLocalSanitizer: Boolean = false
)

class WebViewHolder(
    val browserId: String,
    val tabId: String,
    val webView: WebView
) {
    var lastLoadedRequestId: Long = -1L
    var lastLoadedUrl: String = ""
    var lastUserAgent: String = ""
    var lastIdentitySeed: Long = -1L
    var lastShieldEnabled: Boolean? = null
    var lastDesktopModeEnabled: Boolean? = null
    var lastTimezone: String = ""
    var lastProfileLabel: String = ""
    var lastPhoneProfileId: String = ""
    var lastGeoKey: String = ""
    var autoSignupEnabled: Boolean = false
    var hasAutoBridgeAttached: Boolean = false
    var isPaused: Boolean = false
    var fingerprintScriptHandler: ScriptHandler? = null
    var desktopViewportScriptHandler: ScriptHandler? = null
    var latestCallbacks: WebViewCallbacks? = null
    var clientsAttached: Boolean = false
    var lastZoomedDesktopUrl: String = ""
    var lastCameraEnabled: Boolean? = null
    @Volatile
    var xPrivacyClickedCycleId: Long = -1L
    @Volatile
    var xBrowserCompleted: Boolean = false
}

class WebViewStore(private val appContext: Context) {

    private val holders = LinkedHashMap<String, WebViewHolder>()
    private var activeFocusedKey: String = ""

    @Volatile
    var xAutoEnabled: Boolean = false
        private set
    private val hostWebViewVersion: String? by lazy {
        runCatching {
            WebViewCompat.getCurrentWebViewPackage(appContext)?.versionName
        }.getOrNull()
    }

    private val ipTimezoneByBrowser = ConcurrentHashMap<String, String>()
    private val ipGeoByBrowser = ConcurrentHashMap<String, PrivacyFingerprintShield.IpGeoOverride>()
    private val localMitmAllowedByBrowser = ConcurrentHashMap<String, Boolean>()
    private val downloadProxyByBrowser = ConcurrentHashMap<String, DownloadProxyConfig>()
    private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val profileEpochPrefs by lazy {
        appContext.getSharedPreferences("blast_profile_epochs", Context.MODE_PRIVATE)
    }
    private val profileEpochByBrowser = ConcurrentHashMap<String, Int>()
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    private fun key(browserId: String, tabId: String) = "$browserId:$tabId"

    fun isMultiProfileSupported(): Boolean =
        WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

    fun setLocalMitmAllowedForBrowser(browserId: String, allowed: Boolean) {
        if (browserId.isNotBlank()) {
            localMitmAllowedByBrowser[browserId] = allowed
        }
    }

    fun setDownloadProxyConfig(browserId: String, config: DownloadProxyConfig?) {
        if (browserId.isBlank()) return
        if (config == null || config.host.isBlank() || config.port !in 1..65535) {
            downloadProxyByBrowser.remove(browserId)
        } else {
            downloadProxyByBrowser[browserId] = config
        }
    }

    fun setNetworkGeoMetadata(
        browserId: String,
        timezoneId: String,
        ipGeo: PrivacyFingerprintShield.IpGeoOverride?
    ) {
        if (browserId.isBlank()) return
        val cleanTz = timezoneId.trim()
        if (cleanTz.isBlank()) {
            ipTimezoneByBrowser.remove(browserId)
        } else {
            ipTimezoneByBrowser[browserId] = cleanTz
        }
        if (ipGeo == null) {
            ipGeoByBrowser.remove(browserId)
        } else {
            ipGeoByBrowser[browserId] = ipGeo
        }
    }

    fun getTimezoneForBrowser(browserId: String): String =
        ipTimezoneByBrowser[browserId].orEmpty()

    fun getIpGeoForBrowser(browserId: String): PrivacyFingerprintShield.IpGeoOverride? =
        ipGeoByBrowser[browserId]

    private fun profileEpochForBrowser(browserId: String): Int {
        return profileEpochByBrowser.getOrPut(browserId) {
            profileEpochPrefs.getInt(browserId, 0)
        }
    }

    private fun profileNameForBrowser(browserId: String): String {
        val epoch = profileEpochForBrowser(browserId)
        return if (epoch <= 0) "profile_$browserId" else "profile_${browserId}_e$epoch"
    }

    private fun bumpProfileEpoch(browserId: String): String {
        val prevName = profileNameForBrowser(browserId)
        val nextEpoch = profileEpochForBrowser(browserId) + 1
        profileEpochByBrowser[browserId] = nextEpoch
        profileEpochPrefs.edit().putInt(browserId, nextEpoch).apply()
        return prevName
    }

    private fun scheduleDeleteProfile(profileName: String) {
        if (!isMultiProfileSupported() || profileName.isBlank()) return
        val deletedImmediately = runCatching {
            ProfileStore.getInstance().deleteProfile(profileName)
        }.getOrDefault(false)
        if (!deletedImmediately) {
            mainHandler.postDelayed({
                runCatching { ProfileStore.getInstance().deleteProfile(profileName) }
            }, 650L)
        }
    }

    private fun detachAndDestroyWebView(webView: WebView, clearAllData: Boolean) {
        runCatching { webView.stopLoading() }
        runCatching { (webView.parent as? ViewGroup)?.removeView(webView) }
        if (clearAllData) {
            runCatching { webView.loadUrl("about:blank") }
            runCatching { webView.clearCache(true) }
            runCatching { webView.clearHistory() }
            runCatching { webView.clearFormData() }
            runCatching { webView.clearSslPreferences() }
        }
        runCatching { webView.destroy() }
    }

    private fun getOrCreateProfile(browserId: String): Profile? {
        if (!isMultiProfileSupported()) return null
        return runCatching {
            ProfileStore.getInstance().getOrCreateProfile(profileNameForBrowser(browserId))
        }.getOrNull()
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun getOrCreateWebView(
        context: Context,
        browserId: String,
        tabId: String,
        customUserAgent: String,
        identitySeed: Long,
        profileLabel: String = "",
        phoneProfileId: String = "",
        privacyShieldEnabled: Boolean,
        autoSignupEnabled: Boolean = false,
        desktopModeEnabled: Boolean = false,
        cameraEnabled: Boolean = false,
        callbacks: WebViewCallbacks
    ): WebViewHolder {
        val k = key(browserId, tabId)
        val existing = holders[k]
        if (existing != null) {
            val autoChanged = existing.autoSignupEnabled != autoSignupEnabled
            val desktopChanged = existing.lastDesktopModeEnabled != desktopModeEnabled
            existing.autoSignupEnabled = autoSignupEnabled
            existing.latestCallbacks = callbacks
            syncAutoBridgeAttachment(existing, autoSignupEnabled || xAutoEnabled)
            applyIdentityAndShield(existing, customUserAgent, identitySeed, privacyShieldEnabled, profileLabel, phoneProfileId, desktopModeEnabled, cameraEnabled)
            if (!existing.clientsAttached) {
                attachClients(existing.webView, browserId, tabId, privacyShieldEnabled, callbacks)
                existing.clientsAttached = true
            }
            if ((autoChanged || (desktopChanged && autoSignupEnabled)) && InstagramAutoSignupHelper.isInstagramUrl(existing.webView.url)) {
                val script = if (autoSignupEnabled) {
                    InstagramAutoSignupHelper.buildInstallScript(true, desktopModeEnabled)
                } else {
                    InstagramAutoSignupHelper.buildToggleFlagScript(false, desktopModeEnabled)
                }
                existing.webView.evaluateJavascript(script, null)
            }
            if (xAutoEnabled && XAutoSignupHelper.isXUrl(existing.webView.url)) {
                existing.webView.evaluateJavascript(XAutoSignupHelper.buildInstallScript(true), null)
            }
            focusWebView(k)
            return existing
        }

        val webView = WebView(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                cacheMode = WebSettings.LOAD_DEFAULT
                useWideViewPort = true
                loadWithOverviewMode = true
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
                setSupportMultipleWindows(true)
                javaScriptCanOpenWindowsAutomatically = true
                mixedContentMode = if (privacyShieldEnabled) {
                    WebSettings.MIXED_CONTENT_NEVER_ALLOW
                } else {
                    WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                }
                mediaPlaybackRequiresUserGesture = false
                allowFileAccess = false
                allowContentAccess = false
                @Suppress("DEPRECATION")
                allowFileAccessFromFileURLs = false
                @Suppress("DEPRECATION")
                allowUniversalAccessFromFileURLs = false
                setGeolocationEnabled(false)
                @Suppress("DEPRECATION")
                saveFormData = false
                @Suppress("DEPRECATION")
                savePassword = false
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                importantForAutofill = if (privacyShieldEnabled) {
                    View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
                } else {
                    View.IMPORTANT_FOR_AUTOFILL_AUTO
                }
            }
        }

        val multiProfileSupported = isMultiProfileSupported()
        callbacks.onMultiProfileStatus(multiProfileSupported)
        if (multiProfileSupported) {
            runCatching {
                WebViewCompat.setProfile(webView, profileNameForBrowser(browserId))
            }
        }

        val cookieManager = getCookieManagerForBrowser(browserId)
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        val holder = WebViewHolder(browserId, tabId, webView).apply {
            this.autoSignupEnabled = autoSignupEnabled
            this.latestCallbacks = callbacks
        }
        syncAutoBridgeAttachment(holder, autoSignupEnabled || xAutoEnabled)
        applyIdentityAndShield(holder, customUserAgent, identitySeed, privacyShieldEnabled, profileLabel, phoneProfileId, desktopModeEnabled, cameraEnabled)
        attachClients(webView, browserId, tabId, privacyShieldEnabled, callbacks)
        holder.clientsAttached = true
        holders[k] = holder
        focusWebView(k)
        return holder
    }

    private fun focusWebView(activeKey: String) {
        val activeHolder = holders[activeKey]
        if (activeFocusedKey == activeKey && activeHolder != null && !activeHolder.isPaused) {
            return
        }
        activeFocusedKey = activeKey
        holders.forEach { (k, holder) ->
            if (k == activeKey) {
                if (holder.isPaused) {
                    runCatching { holder.webView.onResume() }
                    holder.isPaused = false
                }
            } else if (!holder.isPaused) {
                runCatching { holder.webView.onPause() }
                holder.isPaused = true
            }
        }
    }

    fun pauseInactiveBrowsers(activeBrowserId: String) {
        if (activeFocusedKey.isNotBlank() && !activeFocusedKey.startsWith("$activeBrowserId:")) {
            activeFocusedKey = ""
        }
        holders.values.forEach { holder ->
            if (holder.browserId != activeBrowserId && !holder.isPaused) {
                runCatching { holder.webView.onPause() }
                holder.isPaused = true
            }
        }
    }

    private fun syncAutoBridgeAttachment(holder: WebViewHolder, enabled: Boolean) {
        if (enabled && !holder.hasAutoBridgeAttached) {
            holder.webView.addJavascriptInterface(BlastAutoJsBridge(appContext, holder), "BlastAutoBridge")
            holder.hasAutoBridgeAttached = true
        } else if (!enabled && holder.hasAutoBridgeAttached) {
            runCatching { holder.webView.removeJavascriptInterface("BlastAutoBridge") }
            holder.hasAutoBridgeAttached = false
        }
    }

    private class BlastAutoJsBridge(
        private val appContext: Context,
        private val holder: WebViewHolder
    ) {
        @JavascriptInterface
        fun getStateJson(): String {
            if (!holder.autoSignupEnabled) {
                return "{\"autoEnabled\":false,\"phase\":\"IDLE\",\"igEmail\":\"\",\"igUser\":\"\",\"igOtp\":\"\",\"igLastFilledOtp\":\"\"}"
            }
            return TelegramAutomationBus.snapshot().toJsonString()
        }

        @JavascriptInterface
        fun requestOtp(): Boolean {
            if (!holder.autoSignupEnabled) return false
            val started = TelegramAutomationBus.requestOtp(appContext)
            if (started) {
                holder.webView.post {
                    holder.latestCallbacks?.onRequestOtpFromTelegram?.invoke()
                }
            }
            return started
        }

        @JavascriptInterface
        fun markOtpFilled(otp: String) {
            if (!holder.autoSignupEnabled) return
            TelegramAutomationBus.markOtpFilled(appContext, otp)
        }

        @JavascriptInterface
        fun onHumanVerificationOrError(reason: String) {
            if (!holder.autoSignupEnabled) return
            holder.webView.post {
                holder.latestCallbacks?.onHumanOrErrorDetected?.invoke(reason)
            }
        }

        @JavascriptInterface
        fun onMailRestriction(failedEmail: String) {
            if (!holder.autoSignupEnabled) return
            holder.webView.post {
                holder.latestCallbacks?.onMailRestrictionDetected?.invoke(failedEmail)
            }
        }

        @JavascriptInterface
        fun onSignupCompletedCandidate() {
            if (!holder.autoSignupEnabled) return
            holder.webView.post {
                holder.latestCallbacks?.onSignupCompletedCandidate?.invoke(holder.browserId)
            }
        }

        @JavascriptInterface
        fun reportIgPageKey(key: String) {
            if (!holder.autoSignupEnabled) return
            TelegramAutomationBus.reportIgPageKey(holder.browserId, key)
        }

        // ==================== xAuto JS Bridge ====================

        private fun isActiveBoundXCycle(cycleId: Long = -1L): Boolean {
            val st = TelegramAutomationBus.snapshot()
            if (!st.xAutoEnabled || holder.xBrowserCompleted) return false
            val targetCid = if (cycleId > 0L) cycleId else st.xCycleId
            if (cycleId > 0L && st.xCycleId != cycleId) return false
            return TelegramAutomationBus.isBoundXBrowser(holder.browserId, targetCid)
        }

        @JavascriptInterface
        fun getXStateJson(): String {
            val st = TelegramAutomationBus.snapshot()
            if (!st.xAutoEnabled ||
                holder.xBrowserCompleted ||
                !TelegramAutomationBus.isBoundXBrowser(holder.browserId, st.xCycleId)
            ) {
                return "{\"xAutoEnabled\":false,\"xPhase\":\"IDLE\",\"xCycleId\":0,\"x2faConfirmed\":false}"
            }
            return st.toJsonString()
        }

        @JavascriptInterface
        fun requestXSignupOtp(): Boolean {
            if (!isActiveBoundXCycle()) return false
            val started = TelegramAutomationBus.requestXSignupOtp(appContext)
            if (started) {
                holder.webView.post {
                    holder.latestCallbacks?.onRequestXOtpFromTelegram?.invoke(false)
                }
            }
            return started
        }

        @JavascriptInterface
        fun markXSignupOtpFilled(otp: String) {
            if (!isActiveBoundXCycle()) return
            TelegramAutomationBus.markXSignupOtpFilled(appContext, otp)
        }

        @JavascriptInterface
        fun requestX2faOtp(forceRetry: Boolean): Boolean {
            if (!isActiveBoundXCycle()) return false
            val started = TelegramAutomationBus.requestX2faOtp(appContext, forceRetry)
            if (started) {
                holder.webView.post {
                    holder.latestCallbacks?.onRequestXOtpFromTelegram?.invoke(true)
                }
            }
            return started
        }

        @JavascriptInterface
        fun markX2faOtpFilled(otp: String) {
            if (!isActiveBoundXCycle()) return
            TelegramAutomationBus.markX2faOtpFilled(appContext, otp)
        }

        @JavascriptInterface
        fun decodeXQrAndGenerateTotp(qrPayload: String): Boolean =
            decodeXQrAndGenerateTotp(qrPayload, -1L)

        @JavascriptInterface
        fun decodeXQrAndGenerateTotp(qrPayload: String, cycleId: Long): Boolean {
            if (!isActiveBoundXCycle(cycleId)) return false
            val decodedUri = when {
                qrPayload.startsWith("data:image", ignoreCase = true) -> {
                    QrCodeDecoder.decodeFromDataUrl(qrPayload)
                }
                qrPayload.startsWith("VIEW_RECT:") -> {
                    val bmp = captureWebViewRectBitmap(holder.webView, qrPayload.removePrefix("VIEW_RECT:"))
                    if (bmp != null) {
                        try {
                            QrCodeDecoder.decodeBitmap(bmp)
                        } finally {
                            bmp.recycle()
                        }
                    } else {
                        null
                    }
                }
                else -> null
            } ?: return false

            val rawSecret = TotpGenerator.extractSecretFromOtpAuthUri(decodedUri)
                .ifBlank { TotpGenerator.normalizeSecret(decodedUri) }
            if (rawSecret.length < 16) return false

            val formatted = TotpGenerator.formatForMasterMine(rawSecret)
            val totp = TotpGenerator.generateTotp(rawSecret)
            if (totp.length != 6) return false

            TelegramAutomationBus.saveX2faKeyAndTotp(appContext, formatted, totp, cycleId)
            return true
        }

        @JavascriptInterface
        fun saveManualX2faKeyAndGenerateTotp(rawKey: String): Boolean =
            saveManualX2faKeyAndGenerateTotp(rawKey, -1L)

        @JavascriptInterface
        fun saveManualX2faKeyAndGenerateTotp(rawKey: String, cycleId: Long): Boolean {
            if (!isActiveBoundXCycle(cycleId)) return false
            val cleanSecret = TotpGenerator.extractSecretFromOtpAuthUri(rawKey)
                .ifBlank { TotpGenerator.normalizeSecret(rawKey) }
            if (cleanSecret.length < 16) return false
            val formatted = TotpGenerator.formatForMasterMine(cleanSecret)
            val totp = TotpGenerator.generateTotp(cleanSecret)
            if (totp.length != 6) return false
            TelegramAutomationBus.saveX2faKeyAndTotp(appContext, formatted, totp, cycleId)
            return true
        }

        @JavascriptInterface
        fun getFreshXTotpCode(): String {
            if (!isActiveBoundXCycle()) return ""
            val key = TelegramAutomationBus.snapshot().x2faKey
            if (key.isBlank()) return ""
            return TotpGenerator.generateTotp(key)
        }

        @JavascriptInterface
        fun markXPrivacyClicked(cycleId: Long) {
            holder.xPrivacyClickedCycleId = cycleId
        }

        @JavascriptInterface
        fun isXPrivacyClicked(cycleId: Long): Boolean {
            return cycleId > 0L && holder.xPrivacyClickedCycleId == cycleId
        }

        @JavascriptInterface
        fun onXAccountCreated(cycleId: Long) {
            if (!isActiveBoundXCycle(cycleId)) return
            val targetCid = if (cycleId > 0L) cycleId else TelegramAutomationBus.snapshot().xCycleId
            holder.webView.post {
                holder.latestCallbacks?.onXAccountCreated?.invoke(holder.browserId, targetCid)
            }
        }

        @JavascriptInterface
        fun onXHumanVerificationOrError(reason: String) =
            onXHumanVerificationOrError(reason, -1L)

        @JavascriptInterface
        fun onXHumanVerificationOrError(reason: String, cycleId: Long) {
            if (!isActiveBoundXCycle(cycleId)) return
            holder.webView.post {
                holder.latestCallbacks?.onXHumanOrErrorDetected?.invoke(holder.browserId, reason)
            }
        }

        @JavascriptInterface
        fun onX2faDoneAndCaptureCookies(): Boolean =
            onX2faDoneAndCaptureCookies(-1L)

        @JavascriptInterface
        fun onX2faDoneAndCaptureCookies(cycleId: Long): Boolean {
            if (!isActiveBoundXCycle(cycleId)) return false
            val targetCid = if (cycleId > 0L) cycleId else TelegramAutomationBus.snapshot().xCycleId
            holder.webView.post {
                holder.latestCallbacks?.onXCompletedAndSendToTelegram?.invoke(holder.browserId, targetCid)
            }
            return true
        }

        @JavascriptInterface
        fun reportXPageKey(key: String) {
            if (!isActiveBoundXCycle()) return
            TelegramAutomationBus.reportXPageKey(holder.browserId, key)
        }
        private fun captureWebViewRectBitmap(webView: WebView, rectSpec: String): Bitmap? {
            val parts = rectSpec.split(',')
            if (parts.size < 4) return null
            val cssLeft = parts[0].toFloatOrNull() ?: return null
            val cssTop = parts[1].toFloatOrNull() ?: return null
            val cssWidth = parts[2].toFloatOrNull() ?: return null
            val cssHeight = parts[3].toFloatOrNull() ?: return null
            val cssInnerWidth = parts.getOrNull(4)?.toFloatOrNull()?.takeIf { it > 0f }

            val latch = java.util.concurrent.CountDownLatch(1)
            var captured: Bitmap? = null
            webView.post {
                try {
                    val w = webView.width
                    val h = webView.height
                    if (w <= 0 || h <= 0) return@post
                    val scale = if (cssInnerWidth != null) {
                        w.toFloat() / cssInnerWidth
                    } else {
                        @Suppress("DEPRECATION")
                        webView.scale
                    }.coerceAtLeast(0.5f)
                    val x = (cssLeft * scale).toInt().coerceIn(0, (w - 1).coerceAtLeast(0))
                    val y = (cssTop * scale).toInt().coerceIn(0, (h - 1).coerceAtLeast(0))
                    val cropW = (cssWidth * scale).toInt().coerceIn(1, w - x)
                    val cropH = (cssHeight * scale).toInt().coerceIn(1, h - y)
                    if (cropW < 32 || cropH < 32) return@post

                    val full = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    try {
                        val c = android.graphics.Canvas(full)
                        c.drawColor(android.graphics.Color.WHITE)
                        webView.draw(c)
                        val pad = 16
                        val out = Bitmap.createBitmap(cropW + pad * 2, cropH + pad * 2, Bitmap.Config.ARGB_8888)
                        val oc = android.graphics.Canvas(out)
                        oc.drawColor(android.graphics.Color.WHITE)
                        oc.drawBitmap(
                            full,
                            android.graphics.Rect(x, y, x + cropW, y + cropH),
                            android.graphics.Rect(pad, pad, pad + cropW, pad + cropH),
                            null
                        )
                        captured = out
                    } finally {
                        full.recycle()
                    }
                } catch (_: Throwable) {
                    captured = null
                } finally {
                    latch.countDown()
                }
            }
            runCatching { latch.await(1800L, java.util.concurrent.TimeUnit.MILLISECONDS) }
            return captured
        }
    }

    private fun toDesktopUserAgent(ua: String): String {
        val safeUa = ua.ifBlank { PrivacyFingerprintShield.MASKED_DEFAULT_UA }
        val lower = safeUa.lowercase()
        val isAlreadyDesktop = (lower.contains("windows nt") ||
            (lower.contains("macintosh") && !lower.contains("iphone") && !lower.contains("ipad")) ||
            (lower.contains("x11;") && lower.contains("linux") && !lower.contains("android"))) &&
            !lower.contains("mobile")
        if (isAlreadyDesktop) return safeUa

        val isGeckoFirefox = (lower.contains("firefox/") || lower.contains("fxios/")) &&
            lower.contains("gecko/") && !lower.contains("like gecko")
        if (isGeckoFirefox) {
            val fxVer = Regex("(?:Firefox|FxiOS)/([0-9.]+)").find(safeUa)?.groupValues?.getOrNull(1) ?: "136.0"
            return "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:$fxVer) Gecko/20100101 Firefox/$fxVer"
        }

        if (lower.contains("iphone") || lower.contains("ipad") || lower.contains("cpu os")) {
            val crios = Regex("CriOS/([0-9.]+)").find(safeUa)?.groupValues?.getOrNull(1)
            if (!crios.isNullOrBlank()) {
                return "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$crios Safari/537.36"
            }
            val ver = Regex("Version/([0-9.]+)").find(safeUa)?.groupValues?.getOrNull(1) ?: "18.3"
            return "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/$ver Safari/605.1.15"
        }

        val fallbackChrome = hostWebViewVersion?.takeIf { it.isNotBlank() } ?: "134.0.6998.135"
        val chromeVer = Regex("Chrome/([0-9.]+)").find(safeUa)?.groupValues?.getOrNull(1) ?: fallbackChrome
        val edgeVer = Regex("(?:EdgA|Edg)/([0-9.]+)").find(safeUa)?.groupValues?.getOrNull(1)
        val oprVer = Regex("OPR/([0-9.]+)").find(safeUa)?.groupValues?.getOrNull(1)
        val vivVer = Regex("Vivaldi/([0-9.]+)").find(safeUa)?.groupValues?.getOrNull(1)
        val extraToken = when {
            !edgeVer.isNullOrBlank() -> " Edg/$edgeVer"
            !oprVer.isNullOrBlank() -> " OPR/$oprVer"
            !vivVer.isNullOrBlank() -> " Vivaldi/$vivVer"
            else -> ""
        }
        return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chromeVer Safari/537.36$extraToken"
    }

    private fun buildDesktopViewportScript(): String = """
        (function() {
          if (window.__blastDesktopViewportInstalled) return;
          window.__blastDesktopViewportInstalled = true;
          var TARGET_CONTENT = 'width=980, user-scalable=yes';
          var observedMeta = null;
          var metaAttrObs = null;
          var headObs = null;
          function enforceMeta(meta) {
            if (!meta || meta.tagName !== 'META') return;
            var name = (meta.getAttribute('name') || '').toLowerCase().trim();
            if (name !== 'viewport') return;
            if (meta.getAttribute('content') !== TARGET_CONTENT) {
              meta.setAttribute('content', TARGET_CONTENT);
            }
            if (observedMeta !== meta && typeof MutationObserver === 'function') {
              observedMeta = meta;
              try {
                if (metaAttrObs) metaAttrObs.disconnect();
                metaAttrObs = new MutationObserver(function() {
                  if (meta.getAttribute('content') !== TARGET_CONTENT) {
                    meta.setAttribute('content', TARGET_CONTENT);
                  }
                });
                metaAttrObs.observe(meta, { attributes: true, attributeFilter: ['content'] });
              } catch (e) {}
            }
          }
          function ensureViewport() {
            try {
              var head = document.head || document.getElementsByTagName('head')[0] || document.documentElement;
              if (!head) return;
              var metas = document.querySelectorAll('meta[name="viewport"], meta[name="Viewport"], meta[name="VIEWPORT"]');
              if (!metas || metas.length === 0) {
                var m = document.createElement('meta');
                m.setAttribute('name', 'viewport');
                m.setAttribute('content', TARGET_CONTENT);
                head.appendChild(m);
                enforceMeta(m);
              } else {
                for (var i = 0; i < metas.length; i++) {
                  enforceMeta(metas[i]);
                }
              }
              if (!headObs && typeof MutationObserver === 'function' && document.head) {
                headObs = new MutationObserver(function(mutations) {
                  for (var i = 0; i < mutations.length; i++) {
                    var added = mutations[i].addedNodes;
                    if (!added) continue;
                    for (var j = 0; j < added.length; j++) {
                      var n = added[j];
                      if (n && n.tagName === 'META') enforceMeta(n);
                    }
                  }
                });
                headObs.observe(document.head, { childList: true, subtree: false });
              }
            } catch (e) {}
          }
          ensureViewport();
          if (document.readyState === 'loading') {
            document.addEventListener('DOMContentLoaded', ensureViewport, { once: true });
          }
        })();
    """.trimIndent()

    fun effectiveUserAgentForBrowser(
        customUserAgent: String,
        privacyShieldEnabled: Boolean,
        desktopModeEnabled: Boolean = false
    ): String {
        val baseUa = if (customUserAgent.isNotBlank()) {
            customUserAgent
        } else if (privacyShieldEnabled) {
            BrowserCatalog.syncModernChromiumVersion(PrivacyFingerprintShield.MASKED_DEFAULT_UA, hostWebViewVersion)
        } else {
            PrivacyFingerprintShield.MASKED_DEFAULT_UA
        }
        return if (desktopModeEnabled) toDesktopUserAgent(baseUa) else baseUa
    }

    fun applyIdentityAndShield(
        holder: WebViewHolder,
        customUserAgent: String,
        identitySeed: Long,
        privacyShieldEnabled: Boolean,
        profileLabel: String = "",
        phoneProfileId: String = "",
        desktopModeEnabled: Boolean = false,
        cameraEnabled: Boolean = false
    ) {
        val targetUa = effectiveUserAgentForBrowser(customUserAgent, privacyShieldEnabled, desktopModeEnabled)

        val settings = holder.webView.settings
        val targetTimezone = ipTimezoneByBrowser[holder.browserId].orEmpty()
        val targetGeo = ipGeoByBrowser[holder.browserId]
        val targetGeoKey = if (targetGeo != null && targetGeo.isForeign) {
            "${targetGeo.countryCode.uppercase()}:${targetGeo.latitude ?: ""}:${targetGeo.longitude ?: ""}"
        } else {
            "BD"
        }
        val uaChanged = holder.lastUserAgent != targetUa
        val seedChanged = holder.lastIdentitySeed != identitySeed
        val shieldChanged = holder.lastShieldEnabled != privacyShieldEnabled
        val desktopChanged = holder.lastDesktopModeEnabled != desktopModeEnabled
        val tzChanged = holder.lastTimezone != targetTimezone
        val geoChanged = holder.lastGeoKey != targetGeoKey
        val profileLabelChanged = holder.lastProfileLabel != profileLabel
        val phoneProfileIdChanged = holder.lastPhoneProfileId != phoneProfileId
        val cameraChanged = holder.lastCameraEnabled != cameraEnabled

        if (uaChanged || seedChanged || shieldChanged || desktopChanged || tzChanged || geoChanged || profileLabelChanged || phoneProfileIdChanged || cameraChanged) {
            settings.userAgentString = targetUa
            holder.lastUserAgent = targetUa
            holder.lastIdentitySeed = identitySeed
            holder.lastShieldEnabled = privacyShieldEnabled
            holder.lastDesktopModeEnabled = desktopModeEnabled
            holder.lastTimezone = targetTimezone
            holder.lastGeoKey = targetGeoKey
            holder.lastProfileLabel = profileLabel
            holder.lastPhoneProfileId = phoneProfileId
            holder.lastCameraEnabled = cameraEnabled

            settings.textZoom = 100
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.layoutAlgorithm = if (desktopModeEnabled) {
                WebSettings.LayoutAlgorithm.NORMAL
            } else {
                WebSettings.LayoutAlgorithm.TEXT_AUTOSIZING
            }
            if (desktopChanged) {
                holder.webView.setInitialScale(0)
            }
            settings.setGeolocationEnabled(false)
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = if (privacyShieldEnabled) {
                WebSettings.MIXED_CONTENT_NEVER_ALLOW
            } else {
                WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            }
            @Suppress("DEPRECATION")
            settings.saveFormData = false
            @Suppress("DEPRECATION")
            settings.savePassword = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                holder.webView.importantForAutofill = if (privacyShieldEnabled) {
                    View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
                } else {
                    View.IMPORTANT_FOR_AUTOFILL_AUTO
                }
            }

            if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
                runCatching {
                    WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, emptySet())
                }
            }

            if (WebViewFeature.isFeatureSupported(WebViewFeature.SAFE_BROWSING_ENABLE)) {
                runCatching {
                    WebSettingsCompat.setSafeBrowsingEnabled(settings, !privacyShieldEnabled)
                }
            }

            if (WebViewFeature.isFeatureSupported(WebViewFeature.ATTRIBUTION_REGISTRATION_BEHAVIOR)) {
                runCatching {
                    WebSettingsCompat.setAttributionRegistrationBehavior(
                        settings,
                        if (privacyShieldEnabled) {
                            WebSettingsCompat.ATTRIBUTION_BEHAVIOR_DISABLED
                        } else {
                            WebSettingsCompat.ATTRIBUTION_BEHAVIOR_APP_SOURCE_AND_WEB_TRIGGER
                        }
                    )
                }
            }

            if (WebViewFeature.isFeatureSupported(WebViewFeature.PAYMENT_REQUEST)) {
                runCatching {
                    WebSettingsCompat.setPaymentRequestEnabled(settings, !privacyShieldEnabled)
                }
            }

            if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE)) {
                runCatching {
                    val swSettings = ServiceWorkerControllerCompat.getInstance().serviceWorkerWebSettings
                    if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BLOCK_NETWORK_LOADS)) {
                        swSettings.blockNetworkLoads = privacyShieldEnabled
                    }
                    if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_CONTENT_ACCESS)) {
                        swSettings.allowContentAccess = false
                    }
                    if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_FILE_ACCESS)) {
                        swSettings.allowFileAccess = false
                    }
                }
            }

            if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
                val spec = PrivacyFingerprintShield.parseUaProfile(targetUa, identitySeed, profileLabel, phoneProfileId)
                val isAppleSafari = spec.platform == "iOS" ||
                    (spec.platform == "macOS" && spec.jsVendor.contains("Apple"))
                val chromeMajorInt = spec.chromeMajorVersion.toIntOrNull() ?: 134
                val suppressClientHints = !privacyShieldEnabled ||
                    spec.isFirefox ||
                    isAppleSafari ||
                    chromeMajorInt < 90
                runCatching {
                    if (suppressClientHints) {
                        WebSettingsCompat.setUserAgentMetadata(settings, UserAgentMetadata.Builder().build())
                    } else {
                        WebSettingsCompat.setUserAgentMetadata(
                            settings,
                            PrivacyFingerprintShield.buildUserAgentMetadata(targetUa, identitySeed, profileLabel, phoneProfileId)
                        )
                    }
                }
            }

            // Re-register document-start JS anti-fingerprinting & fake hardware hook
            runCatching { holder.fingerprintScriptHandler?.remove() }
            holder.fingerprintScriptHandler = null
            if (privacyShieldEnabled && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                runCatching {
                    holder.fingerprintScriptHandler = WebViewCompat.addDocumentStartJavaScript(
                        holder.webView,
                        PrivacyFingerprintShield.buildDocumentStartScript(
                            userAgentString = targetUa,
                            identitySeed = identitySeed,
                            timezoneId = targetTimezone,
                            profileLabel = profileLabel,
                            phoneProfileId = phoneProfileId,
                            ipGeo = targetGeo,
                            cameraEnabled = cameraEnabled
                        ),
                        setOf("*")
                    )
                }
            }

            runCatching { holder.desktopViewportScriptHandler?.remove() }
            holder.desktopViewportScriptHandler = null
            if (desktopModeEnabled && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                runCatching {
                    holder.desktopViewportScriptHandler = WebViewCompat.addDocumentStartJavaScript(
                        holder.webView,
                        buildDesktopViewportScript(),
                        setOf("*")
                    )
                }
            }
        }
    }

    fun acceptLanguageHeaderForBrowser(browserId: String): String =
        AdvancedAntiDetectShield.buildAcceptLanguageHeader(ipGeoByBrowser[browserId])

    fun loadUrlWithIdentity(holder: WebViewHolder, url: String) {
        if (url.isBlank()) return
        val scheme = Uri.parse(url).scheme?.lowercase().orEmpty()
        if (holder.lastShieldEnabled == true && (scheme == "http" || scheme == "https")) {
            holder.webView.loadUrl(url, mapOf("Accept-Language" to acceptLanguageHeaderForBrowser(holder.browserId)))
        } else {
            holder.webView.loadUrl(url)
        }
    }

    fun updateUserAgentForBrowser(
        browserId: String,
        customUserAgent: String,
        identitySeed: Long,
        privacyShieldEnabled: Boolean,
        profileLabel: String = "",
        phoneProfileId: String = "",
        desktopModeEnabled: Boolean = false,
        cameraEnabled: Boolean = false
    ) {
        holders.values
            .filter { it.browserId == browserId }
            .forEach {
                applyIdentityAndShield(
                    it,
                    customUserAgent,
                    identitySeed,
                    privacyShieldEnabled,
                    profileLabel,
                    phoneProfileId,
                    desktopModeEnabled,
                    cameraEnabled
                )
            }
    }

    fun updateCameraPermissionForAll(cameraEnabled: Boolean) {
        holders.values.forEach { holder ->
            applyIdentityAndShield(
                holder = holder,
                customUserAgent = holder.lastUserAgent,
                identitySeed = holder.lastIdentitySeed,
                privacyShieldEnabled = holder.lastShieldEnabled ?: true,
                profileLabel = holder.lastProfileLabel,
                phoneProfileId = holder.lastPhoneProfileId,
                desktopModeEnabled = holder.lastDesktopModeEnabled ?: false,
                cameraEnabled = cameraEnabled
            )
        }
    }

    fun updatePrivacyShieldForBrowser(
        browserId: String,
        privacyShieldEnabled: Boolean,
        identity: BrowserIdentitySnapshot,
        cameraEnabled: Boolean = false
    ) {
        holders.values
            .filter { it.browserId == browserId }
            .forEach { holder ->
                applyIdentityAndShield(
                    holder,
                    identity.customUserAgent,
                    identity.identitySeed,
                    privacyShieldEnabled,
                    identity.profileLabel,
                    identity.phoneProfileId,
                    identity.desktopModeEnabled,
                    cameraEnabled
                )
            }
    }

    fun updateDesktopModeForBrowser(
        browserId: String,
        desktopModeEnabled: Boolean,
        privacyShieldEnabled: Boolean,
        identity: BrowserIdentitySnapshot,
        cameraEnabled: Boolean = false
    ) {
        holders.values
            .filter { it.browserId == browserId }
            .forEach { holder ->
                applyIdentityAndShield(
                    holder,
                    identity.customUserAgent,
                    identity.identitySeed,
                    privacyShieldEnabled,
                    identity.profileLabel,
                    identity.phoneProfileId,
                    desktopModeEnabled,
                    cameraEnabled
                )
                if (holder.autoSignupEnabled && InstagramAutoSignupHelper.isInstagramUrl(holder.webView.url)) {
                    holder.webView.evaluateJavascript(
                        InstagramAutoSignupHelper.buildToggleFlagScript(true, desktopModeEnabled),
                        null
                    )
                }
            }
    }

    fun updateNetworkGeoForBrowser(
        browserId: String,
        timezoneId: String,
        ipGeo: PrivacyFingerprintShield.IpGeoOverride?,
        privacyShieldEnabled: Boolean,
        identity: BrowserIdentitySnapshot,
        cameraEnabled: Boolean = false
    ) {
        setNetworkGeoMetadata(browserId, timezoneId, ipGeo)
        holders.values
            .filter { it.browserId == browserId }
            .forEach { holder ->
                applyIdentityAndShield(
                    holder,
                    identity.customUserAgent,
                    identity.identitySeed,
                    privacyShieldEnabled,
                    identity.profileLabel,
                    identity.phoneProfileId,
                    identity.desktopModeEnabled,
                    cameraEnabled
                )
            }
    }

    fun updateAutoSignupForBrowser(browserId: String, enabled: Boolean) {
        holders.values
            .filter { it.browserId == browserId }
            .forEach { holder ->
                holder.autoSignupEnabled = enabled
                syncAutoBridgeAttachment(holder, enabled || xAutoEnabled)
                val currentUrl = holder.webView.url
                if (InstagramAutoSignupHelper.isInstagramUrl(currentUrl)) {
                    val isDesktop = holder.lastDesktopModeEnabled == true
                    val script = if (enabled) {
                        InstagramAutoSignupHelper.buildInstallScript(true, isDesktop)
                    } else {
                        InstagramAutoSignupHelper.buildToggleFlagScript(false, isDesktop)
                    }
                    holder.webView.evaluateJavascript(script, null)
                }
            }
    }

    fun updateXAutoForAll(enabled: Boolean) {
        xAutoEnabled = enabled
        holders.values.forEach { holder ->
            syncAutoBridgeAttachment(holder, holder.autoSignupEnabled || enabled)
            if (XAutoSignupHelper.isXUrl(holder.webView.url)) {
                val script = if (enabled && !holder.xBrowserCompleted) {
                    XAutoSignupHelper.buildInstallScript(true)
                } else {
                    XAutoSignupHelper.buildToggleFlagScript(false)
                }
                holder.webView.post {
                    holder.webView.evaluateJavascript(script, null)
                }
            }
        }
    }

    fun triggerAutoStep(browserId: String, tabId: String) {
        val holder = holders[key(browserId, tabId)] ?: return
        if (!holder.autoSignupEnabled) return
        holder.webView.post {
            holder.webView.evaluateJavascript(
                "if (typeof window.__blastRunAutoStep === 'function') { window.__blastRunAutoStep(); }",
                null
            )
        }
    }

    fun triggerXAutoStep(browserId: String, tabId: String) {
        val holder = holders[key(browserId, tabId)] ?: return
        if (!xAutoEnabled || holder.xBrowserCompleted) return
        holder.webView.post {
            holder.webView.evaluateJavascript(
                "if (typeof window.__blastXRunAutoStep === 'function') { window.__blastXRunAutoStep(); }",
                null
            )
        }
    }

    fun setXBrowserCompleted(browserId: String, completed: Boolean) {
        holders.values
            .filter { it.browserId == browserId }
            .forEach { it.xBrowserCompleted = completed }
    }

    private fun attachClients(
        webView: WebView,
        browserId: String,
        tabId: String,
        privacyShieldEnabled: Boolean,
        callbacks: WebViewCallbacks
    ) {
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString().orEmpty()
                return when (val result = UrlUtils.handleNavigationUrl(webView.context, url)) {
                    is UrlUtils.UrlInterceptResult.AllowWebView -> false
                    is UrlUtils.UrlInterceptResult.LoadFallbackUrl -> {
                        val targetHolder = holders[key(browserId, tabId)]
                        if (targetHolder != null) {
                            loadUrlWithIdentity(targetHolder, result.url)
                        } else {
                            view?.loadUrl(result.url)
                        }
                        true
                    }
                    is UrlUtils.UrlInterceptResult.HandledExternally -> true
                    is UrlUtils.UrlInterceptResult.Blocked -> {
                        callbacks.onInfoMessage(result.reason)
                        true
                    }
                }
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                val safeUrl = url.orEmpty()
                callbacks.onPageStarted(tabId, safeUrl)
                callbacks.onUrlChanged(
                    tabId,
                    safeUrl,
                    view?.canGoBack() ?: false,
                    view?.canGoForward() ?: false
                )
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                val safeUrl = url.orEmpty()
                val holder = holders[key(browserId, tabId)]
                if (holder?.autoSignupEnabled == true || xAutoEnabled) {
                    getCookieManagerForBrowser(browserId).flush()
                }
                if (view != null && holder?.lastDesktopModeEnabled == true) {
                    view.evaluateJavascript(buildDesktopViewportScript(), null)
                    if (holder.lastZoomedDesktopUrl != safeUrl) {
                        holder.lastZoomedDesktopUrl = safeUrl
                        view.postDelayed({
                            if (holder.lastDesktopModeEnabled == true) {
                                var steps = 0
                                while (steps < 6 && view.zoomOut()) {
                                    steps++
                                }
                            }
                        }, 120L)
                    }
                }
                if (view != null && holder?.autoSignupEnabled == true && InstagramAutoSignupHelper.isInstagramUrl(safeUrl)) {
                    view.evaluateJavascript(
                        InstagramAutoSignupHelper.buildInstallScript(true, holder.lastDesktopModeEnabled == true),
                        null
                    )
                }
                if (view != null && xAutoEnabled && holder?.xBrowserCompleted != true && XAutoSignupHelper.isXUrl(safeUrl)) {
                    view.evaluateJavascript(XAutoSignupHelper.buildInstallScript(true), null)
                }
                callbacks.onPageFinished(
                    tabId,
                    safeUrl,
                    view?.canGoBack() ?: false,
                    view?.canGoForward() ?: false
                )
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                val safeUrl = url.orEmpty()
                val holder = holders[key(browserId, tabId)]
                if (view != null && holder?.lastDesktopModeEnabled == true) {
                    view.evaluateJavascript(
                        "if (!window.__blastDesktopViewportInstalled) { ${buildDesktopViewportScript()} }",
                        null
                    )
                }
                if (view != null && holder?.autoSignupEnabled == true && InstagramAutoSignupHelper.isInstagramUrl(safeUrl)) {
                    view.evaluateJavascript(
                        InstagramAutoSignupHelper.buildInstallScript(true, holder.lastDesktopModeEnabled == true),
                        null
                    )
                }
                if (view != null && xAutoEnabled && holder?.xBrowserCompleted != true && XAutoSignupHelper.isXUrl(safeUrl)) {
                    view.evaluateJavascript(XAutoSignupHelper.buildInstallScript(true), null)
                }
                callbacks.onUrlChanged(
                    tabId,
                    safeUrl,
                    view?.canGoBack() ?: false,
                    view?.canGoForward() ?: false
                )
            }

            override fun onReceivedHttpAuthRequest(
                view: WebView?,
                handler: HttpAuthHandler?,
                host: String?,
                realm: String?
            ) {
                if (handler != null && callbacks.onProxyHttpAuth(handler)) {
                    return
                }
                super.onReceivedHttpAuthRequest(view, handler, host, realm)
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    val desc = error?.description?.toString().orEmpty()
                    if (desc.contains("PROXY", ignoreCase = true) ||
                        desc.contains("TUNNEL", ignoreCase = true) ||
                        desc.contains("ERR_CONNECTION", ignoreCase = true) ||
                        desc.contains("ERR_EMPTY_RESPONSE", ignoreCase = true) ||
                        desc.contains("CHUNKED", ignoreCase = true) ||
                        desc.contains("ERR_HTTP2", ignoreCase = true) ||
                        desc.contains("ERR_SSL", ignoreCase = true) ||
                        desc.contains("ERR_TIMED_OUT", ignoreCase = true)
                    ) {
                        callbacks.onProxyOrNetworkError("Connection or uTLS failure ($desc)")
                    }
                }
            }

            override fun onReceivedSslError(
                view: WebView?,
                handler: SslErrorHandler?,
                error: SslError?
            ) {
                val holder = holders[key(browserId, tabId)]
                val mitmExpected = localMitmAllowedByBrowser[browserId] == true || holder?.lastShieldEnabled == true
                if (mitmExpected &&
                    error != null &&
                    error.primaryError == SslError.SSL_UNTRUSTED &&
                    callbacks.onVerifyLocalCaCert(error)
                ) {
                    localMitmAllowedByBrowser[browserId] = true
                    handler?.proceed()
                    return
                }
                handler?.cancel()
                val primary = error?.primaryError ?: -1
                callbacks.onProgress(tabId, 100)
                callbacks.onProxyOrNetworkError("TLS certificate error ($primary)")
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                callbacks.onProgress(tabId, newProgress)
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank()) {
                    callbacks.onTitleChanged(tabId, title)
                }
            }

            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?
            ) {
                callback?.invoke(origin, false, false)
            }

            override fun onPermissionRequest(request: PermissionRequest?) {
                if (request == null) return
                val holderCameraEnabled = holders[key(browserId, tabId)]?.lastCameraEnabled == true
                val osGranted = ContextCompat.checkSelfPermission(
                    appContext,
                    Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED
                val wantsVideo = request.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
                if (holderCameraEnabled && osGranted && wantsVideo) {
                    request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
                } else {
                    request.deny()
                }
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                if (filePathCallback == null || fileChooserParams == null) return false
                return callbacks.onFileChooser(filePathCallback, fileChooserParams)
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                val holder = holders[key(browserId, tabId)]
                val probe = WebView(appContext).apply {
                    if (isMultiProfileSupported()) {
                        runCatching { WebViewCompat.setProfile(this, profileNameForBrowser(browserId)) }
                    }
                    settings.apply {
                        val targetUa = holder?.lastUserAgent ?: PrivacyFingerprintShield.MASKED_DEFAULT_UA
                        userAgentString = targetUa
                        textZoom = 100
                        setGeolocationEnabled(false)
                        allowFileAccess = false
                        allowContentAccess = false
                        @Suppress("DEPRECATION")
                        allowFileAccessFromFileURLs = false
                        @Suppress("DEPRECATION")
                        allowUniversalAccessFromFileURLs = false
                        val shieldOn = holder?.lastShieldEnabled ?: privacyShieldEnabled
                        mixedContentMode = if (shieldOn) {
                            WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        } else {
                            WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        }
                        @Suppress("DEPRECATION")
                        saveFormData = false
                        @Suppress("DEPRECATION")
                        savePassword = false
                        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
                            runCatching {
                                WebSettingsCompat.setRequestedWithHeaderOriginAllowList(this, emptySet())
                            }
                        }
                        if (WebViewFeature.isFeatureSupported(WebViewFeature.SAFE_BROWSING_ENABLE)) {
                            runCatching {
                                WebSettingsCompat.setSafeBrowsingEnabled(this, !shieldOn)
                            }
                        }
                        if (WebViewFeature.isFeatureSupported(WebViewFeature.ATTRIBUTION_REGISTRATION_BEHAVIOR)) {
                            runCatching {
                                WebSettingsCompat.setAttributionRegistrationBehavior(
                                    this,
                                    if (shieldOn) {
                                        WebSettingsCompat.ATTRIBUTION_BEHAVIOR_DISABLED
                                    } else {
                                        WebSettingsCompat.ATTRIBUTION_BEHAVIOR_APP_SOURCE_AND_WEB_TRIGGER
                                    }
                                )
                            }
                        }
                        if (WebViewFeature.isFeatureSupported(WebViewFeature.PAYMENT_REQUEST)) {
                            runCatching {
                                WebSettingsCompat.setPaymentRequestEnabled(this, !shieldOn)
                            }
                        }
                        if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA) && holder != null) {
                            val spec = PrivacyFingerprintShield.parseUaProfile(
                                targetUa,
                                holder.lastIdentitySeed,
                                holder.lastProfileLabel,
                                holder.lastPhoneProfileId
                            )
                            val isAppleSafari = spec.platform == "iOS" ||
                                (spec.platform == "macOS" && spec.jsVendor.contains("Apple"))
                            val chromeMajorInt = spec.chromeMajorVersion.toIntOrNull() ?: 134
                            val suppressClientHints = !shieldOn ||
                                spec.isFirefox ||
                                isAppleSafari ||
                                chromeMajorInt < 90
                            runCatching {
                                if (suppressClientHints) {
                                    WebSettingsCompat.setUserAgentMetadata(this, UserAgentMetadata.Builder().build())
                                } else {
                                    WebSettingsCompat.setUserAgentMetadata(
                                        this,
                                        PrivacyFingerprintShield.buildUserAgentMetadata(
                                            targetUa,
                                            holder.lastIdentitySeed,
                                            holder.lastProfileLabel,
                                            holder.lastPhoneProfileId
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
                probe.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView?, req: WebResourceRequest?): Boolean {
                        val targetUrl = req?.url?.toString().orEmpty()
                        if (targetUrl.isNotBlank()) {
                            callbacks.onOpenInNewTab(browserId, targetUrl)
                        }
                        probe.destroy()
                        return true
                    }
                }
                transport.webView = probe
                resultMsg.sendToTarget()
                return true
            }
        }

        webView.setDownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
            val safeUrl = url.orEmpty().trim()
            if (safeUrl.startsWith("data:", ignoreCase = true)) {
                val fileName = URLUtil.guessFileName(safeUrl, contentDisposition, mimetype)
                callbacks.onInfoMessage("Saving $fileName...")
                downloadScope.launch {
                    val saved = saveDataUrlToDownloads(safeUrl, fileName, mimetype)
                    mainHandler.post {
                        callbacks.onInfoMessage(if (saved) "Saved $fileName to Downloads" else "Download failed")
                    }
                }
                return@setDownloadListener
            }

            val proxyCfg = downloadProxyByBrowser[browserId]
            if (proxyCfg != null) {
                val holder = holders[key(browserId, tabId)]
                val effectiveUa = holder?.lastUserAgent?.takeIf { it.isNotBlank() } ?: userAgent
                val acceptLang = acceptLanguageHeaderForBrowser(browserId)
                val cookieHeader = runCatching { getCookieManagerForBrowser(browserId).getCookie(safeUrl) }.getOrNull().orEmpty()
                val fileName = URLUtil.guessFileName(safeUrl, contentDisposition, mimetype)
                callbacks.onInfoMessage("Downloading $fileName...")
                downloadScope.launch {
                    val ok = downloadViaProxyToDownloads(
                        targetUrl = safeUrl,
                        fileName = fileName,
                        mimeType = mimetype,
                        userAgent = effectiveUa,
                        acceptLanguage = acceptLang,
                        initialCookies = cookieHeader,
                        browserId = browserId,
                        proxyConfig = proxyCfg
                    )
                    mainHandler.post {
                        callbacks.onInfoMessage(
                            if (ok) "Saved $fileName to Downloads" else "Download failed via proxy"
                        )
                    }
                }
                return@setDownloadListener
            }

            runCatching {
                val holder = holders[key(browserId, tabId)]
                val effectiveUa = holder?.lastUserAgent?.takeIf { it.isNotBlank() } ?: userAgent
                val effectiveAcceptLang = AdvancedAntiDetectShield.buildAcceptLanguageHeader(ipGeoByBrowser[browserId])
                val request = DownloadManager.Request(Uri.parse(safeUrl)).apply {
                    val fileName = URLUtil.guessFileName(safeUrl, contentDisposition, mimetype)
                    setTitle(fileName)
                    setDescription("Downloading file...")
                    setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    addRequestHeader("User-Agent", effectiveUa)
                    if (effectiveAcceptLang.isNotBlank()) {
                        addRequestHeader("Accept-Language", effectiveAcceptLang)
                    }
                    val cookies = getCookieManagerForBrowser(browserId).getCookie(safeUrl)
                    if (!cookies.isNullOrBlank()) {
                        addRequestHeader("Cookie", cookies)
                    }
                    setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                }
                val dm = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                dm.enqueue(request)
                callbacks.onInfoMessage("Download started")
            }.onFailure {
                callbacks.onInfoMessage("Download failed")
            }
        }
    }

    private fun saveDataUrlToDownloads(dataUrl: String, fileName: String, fallbackMime: String?): Boolean {
        return runCatching {
            val commaIdx = dataUrl.indexOf(',')
            if (commaIdx <= 4) return false
            val meta = dataUrl.substring(5, commaIdx)
            val payload = dataUrl.substring(commaIdx + 1)
            val isBase64 = meta.contains(";base64", ignoreCase = true)
            val mime = meta.substringBefore(';').trim().ifBlank { fallbackMime ?: "application/octet-stream" }
            val bytes = if (isBase64) {
                Base64.decode(payload, Base64.DEFAULT)
            } else {
                URLDecoder.decode(payload, StandardCharsets.UTF_8.name()).toByteArray(StandardCharsets.UTF_8)
            }
            ByteArrayInputStream(bytes).use { input ->
                writeStreamToDownloads(fileName, mime, input)
            }
        }.getOrDefault(false)
    }

    private fun downloadViaProxyToDownloads(
        targetUrl: String,
        fileName: String,
        mimeType: String?,
        userAgent: String,
        acceptLanguage: String,
        initialCookies: String,
        browserId: String,
        proxyConfig: DownloadProxyConfig
    ): Boolean {
        return runCatching {
            val netProxyType = when (proxyConfig.protocol) {
                TunnelProtocol.SOCKS5 -> Proxy.Type.SOCKS
                TunnelProtocol.HTTP, TunnelProtocol.HTTPS -> Proxy.Type.HTTP
            }
            val javaProxy = Proxy(netProxyType, InetSocketAddress(proxyConfig.host, proxyConfig.port))
            var currentUrl = targetUrl
            var redirectCount = 0
            var activeConn: HttpURLConnection? = null
            try {
                while (redirectCount < 5) {
                    val conn = URL(currentUrl).openConnection(javaProxy) as HttpURLConnection
                    conn.instanceFollowRedirects = false
                    conn.connectTimeout = 20000
                    conn.readTimeout = 45000
                    conn.requestMethod = "GET"
                    val safeUa = userAgent.ifBlank { PrivacyFingerprintShield.MASKED_DEFAULT_UA }
                    conn.setRequestProperty("User-Agent", safeUa)
                    if (acceptLanguage.isNotBlank()) conn.setRequestProperty("Accept-Language", acceptLanguage)
                    val hopCookies = if (redirectCount == 0 && initialCookies.isNotBlank()) {
                        initialCookies
                    } else {
                        runCatching { getCookieManagerForBrowser(browserId).getCookie(currentUrl) }.getOrNull().orEmpty()
                    }
                    if (hopCookies.isNotBlank()) {
                        conn.setRequestProperty("Cookie", hopCookies)
                    }
                    if (!proxyConfig.isLocalSanitizer && proxyConfig.username.isNotBlank() && netProxyType == Proxy.Type.HTTP) {
                        val basic = Base64.encodeToString(
                            "${proxyConfig.username}:${proxyConfig.password}".toByteArray(StandardCharsets.UTF_8),
                            Base64.NO_WRAP
                        )
                        conn.setRequestProperty("Proxy-Authorization", "Basic $basic")
                    }
                    if (conn is HttpsURLConnection && proxyConfig.sslSocketFactory != null) {
                        conn.sslSocketFactory = proxyConfig.sslSocketFactory
                    }
                    val status = conn.responseCode
                    if (status in listOf(301, 302, 303, 307, 308)) {
                        val loc = conn.getHeaderField("Location").orEmpty()
                        conn.disconnect()
                        if (loc.isBlank()) return false
                        currentUrl = URL(URL(currentUrl), loc).toString()
                        redirectCount++
                        continue
                    }
                    activeConn = conn
                    break
                }
                val finalConn = activeConn ?: return false
                if (finalConn.responseCode !in 200..299) {
                    return false
                }
                val resolvedMime = finalConn.contentType?.substringBefore(';')?.trim()?.ifBlank { null }
                    ?: mimeType?.ifBlank { null }
                    ?: "application/octet-stream"
                finalConn.inputStream.use { input ->
                    writeStreamToDownloads(fileName, resolvedMime, input)
                }
                true
            } finally {
                activeConn?.disconnect()
            }
        }.getOrDefault(false)
    }

    private fun writeStreamToDownloads(fileName: String, mimeType: String, input: InputStream): Boolean {
        val safeName = fileName.ifBlank { "download_${System.currentTimeMillis()}" }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = appContext.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
            try {
                resolver.openOutputStream(itemUri)?.use { out ->
                    input.copyTo(out)
                } ?: return false
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(itemUri, values, null, null)
                true
            } catch (t: Throwable) {
                runCatching { resolver.delete(itemUri, null, null) }
                false
            }
        } else {
            val dir = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: appContext.filesDir
            if (!dir.exists()) dir.mkdirs()
            val outFile = File(dir, safeName)
            FileOutputStream(outFile).use { out ->
                input.copyTo(out)
            }
            true
        }
    }

    fun getCookieManagerForBrowser(browserId: String): CookieManager {
        val profile = getOrCreateProfile(browserId)
        return profile?.cookieManager ?: CookieManager.getInstance()
    }

    suspend fun readCookies(browserId: String, url: String): String = withContext(Dispatchers.Main) {
        if (url.isBlank()) return@withContext ""
        runCatching {
            val cm = getCookieManagerForBrowser(browserId)
            cm.flush()
            cm.getCookie(url).orEmpty()
        }.getOrDefault("")
    }

    suspend fun readXCookies(browserId: String): String = withContext(Dispatchers.Main) {
        runCatching {
            val cm = getCookieManagerForBrowser(browserId)
            cm.flush()
            val merged = LinkedHashMap<String, String>()
            listOf(
                "https://x.com/",
                "https://x.com",
                "https://mobile.x.com/",
                "https://twitter.com/",
                "https://api.x.com/"
            ).forEach { domain ->
                val raw = cm.getCookie(domain).orEmpty()
                raw.split(';').forEach { part ->
                    val trimmed = part.trim()
                    val eqIdx = trimmed.indexOf('=')
                    if (eqIdx > 0) {
                        val name = trimmed.substring(0, eqIdx).trim()
                        val value = trimmed.substring(eqIdx + 1).trim()
                        if (name.isNotBlank()) {
                            merged[name] = value
                        }
                    }
                }
            }
            merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
        }.getOrDefault("")
    }

    fun goBack(browserId: String, tabId: String): Boolean {
        val wv = holders[key(browserId, tabId)]?.webView ?: return false
        if (wv.canGoBack()) {
            wv.goBack()
            return true
        }
        return false
    }

    fun goForward(browserId: String, tabId: String): Boolean {
        val wv = holders[key(browserId, tabId)]?.webView ?: return false
        if (wv.canGoForward()) {
            wv.goForward()
            return true
        }
        return false
    }

    fun reload(browserId: String, tabId: String, fallbackUrl: String = "") {
        val holder = holders[key(browserId, tabId)] ?: return
        val webView = holder.webView
        val current = webView.url.orEmpty()
        if (current.isBlank() ||
            current.equals("about:blank", ignoreCase = true) ||
            current.startsWith("chrome-error:", ignoreCase = true) ||
            current.startsWith("data:text/html", ignoreCase = true)
        ) {
            val target = fallbackUrl.ifBlank { holder.lastLoadedUrl }
            if (target.isNotBlank()) {
                holder.lastLoadedUrl = target
                loadUrlWithIdentity(holder, target)
                return
            }
        }
        webView.reload()
    }

    fun stopLoading(browserId: String, tabId: String) {
        holders[key(browserId, tabId)]?.webView?.stopLoading()
    }

    fun destroyTab(browserId: String, tabId: String) {
        val k = key(browserId, tabId)
        if (activeFocusedKey == k) activeFocusedKey = ""
        val holder = holders.remove(k) ?: return
        runCatching { holder.fingerprintScriptHandler?.remove() }
        runCatching { holder.desktopViewportScriptHandler?.remove() }
        detachAndDestroyWebView(holder.webView, clearAllData = false)
    }

    suspend fun clearBrowserData(browserId: String): Boolean = withContext(Dispatchers.Main) {
        if (activeFocusedKey.startsWith("$browserId:")) activeFocusedKey = ""
        val oldProfile = getOrCreateProfile(browserId)
        val oldCookieManager = oldProfile?.cookieManager ?: CookieManager.getInstance()
        val oldWebStorage = oldProfile?.webStorage ?: WebStorage.getInstance()

        val browserHolders = holders.entries.filter { it.value.browserId == browserId }.toList()
        browserHolders.forEach { (k, holder) ->
            runCatching { holder.fingerprintScriptHandler?.remove() }
            runCatching { holder.desktopViewportScriptHandler?.remove() }
            holders.remove(k)
            detachAndDestroyWebView(holder.webView, clearAllData = true)
        }

        runCatching {
            @Suppress("DEPRECATION")
            WebViewDatabase.getInstance(appContext).clearFormData()
        }
        runCatching {
            WebViewDatabase.getInstance(appContext).clearHttpAuthUsernamePassword()
        }

        runCatching {
            android.webkit.GeolocationPermissions.getInstance().clearAll()
        }

        val prevProfileName = bumpProfileEpoch(browserId)

        suspendCancellableCoroutine { cont ->
            oldCookieManager.removeAllCookies {
                runCatching { oldCookieManager.flush() }
                runCatching { oldWebStorage.deleteAllData() }
                if (isMultiProfileSupported()) {
                    scheduleDeleteProfile(prevProfileName)
                }
                if (cont.isActive) cont.resume(true)
            }
        }
    }

    fun deleteBrowserProfile(browserId: String) {
        ipTimezoneByBrowser.remove(browserId)
        ipGeoByBrowser.remove(browserId)
        localMitmAllowedByBrowser.remove(browserId)
        downloadProxyByBrowser.remove(browserId)
        val cm = getCookieManagerForBrowser(browserId)
        val profile = getOrCreateProfile(browserId)
        val currentEpoch = profileEpochForBrowser(browserId)
        val browserHolders = holders.entries.filter { it.value.browserId == browserId }.toList()
        val shouldClearWebViewCache = !isMultiProfileSupported() &&
            holders.values.none { it.browserId != browserId }
        browserHolders.forEach { (k, holder) ->
            runCatching { holder.fingerprintScriptHandler?.remove() }
            runCatching { holder.desktopViewportScriptHandler?.remove() }
            holders.remove(k)
            detachAndDestroyWebView(holder.webView, clearAllData = shouldClearWebViewCache)
        }
        runCatching {
            cm.removeAllCookies { cm.flush() }
            (profile?.webStorage ?: WebStorage.getInstance()).deleteAllData()
            android.webkit.GeolocationPermissions.getInstance().clearAll()
        }
        if (isMultiProfileSupported()) {
            for (ep in 0..currentEpoch) {
                val pName = if (ep <= 0) "profile_$browserId" else "profile_${browserId}_e$ep"
                scheduleDeleteProfile(pName)
            }
        }
        profileEpochByBrowser.remove(browserId)
        profileEpochPrefs.edit().remove(browserId).apply()
    }

    fun releaseAll() {
        holders.values.forEach { holder ->
            runCatching { holder.fingerprintScriptHandler?.remove() }
            runCatching { holder.desktopViewportScriptHandler?.remove() }
            holder.webView.stopLoading()
            holder.webView.destroy()
        }
        holders.clear()
        ipTimezoneByBrowser.clear()
        ipGeoByBrowser.clear()
        localMitmAllowedByBrowser.clear()
        downloadProxyByBrowser.clear()
    }
}
