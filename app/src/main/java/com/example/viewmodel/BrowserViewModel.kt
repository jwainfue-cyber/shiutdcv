package com.example.viewmodel

import android.Manifest
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.http.SslError
import android.os.Build
import android.os.SystemClock
import android.webkit.HttpAuthHandler
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.TelegramActivity
import com.example.browser.ApkCloneManager
import com.example.browser.AutomationPhase
import com.example.browser.BrowserCatalog
import com.example.browser.BrowserIdentitySnapshot
import com.example.browser.BrowserPlatform
import com.example.browser.BrowserPreset
import com.example.browser.DownloadProxyConfig
import com.example.browser.ExportManager
import com.example.browser.FreeTunnelManager
import com.example.browser.LocalHeaderSanitizerProxy
import com.example.browser.PhoneCatalog
import com.example.browser.PrivacyFingerprintShield
import com.example.browser.ProxyManager
import com.example.browser.ProxyParser
import com.example.browser.RequestSanitizerProfile
import com.example.browser.SecureProxyStore
import com.example.browser.TelegramAutomationBus
import com.example.browser.TotpGenerator
import com.example.browser.TunnelProtocol
import com.example.browser.TunnelState
import com.example.browser.UpstreamRoutingMode
import com.example.browser.UrlUtils
import com.example.browser.UserAgentProvider
import com.example.browser.UtlsEngineManager
import com.example.browser.UtlsEngineState
import com.example.browser.WebViewStore
import com.example.browser.XAutomationPhase
import com.example.data.db.AppDatabase
import com.example.data.db.BrowserRepository
import com.example.data.model.AppSettings
import com.example.data.model.BrowserActionEvent
import com.example.data.model.BrowserEntity
import com.example.data.model.BrowserSession
import com.example.data.model.PhoneVersionProfile
import com.example.data.model.ProxyState
import com.example.data.model.SaveColumnConfig
import com.example.data.model.TabEntity
import com.example.data.model.TabSession
import com.example.data.model.UserAgentType
import com.example.data.model.XAccountEntity
import com.example.data.model.defaultSaveColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class BrowserViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getInstance(application)
    val repository = BrowserRepository(db.browserDao(), db.pinnedLinkDao(), db.appSettingsDao(), db.xAccountDao())
    val webViewStore = WebViewStore(application)
    private val secureProxyStore = SecureProxyStore(application)
    private val utlsEngineManager = UtlsEngineManager(application)
    private val localHeaderSanitizerProxy = LocalHeaderSanitizerProxy {
        utlsEngineManager.getOrCreateCertAuthority()
    }
    private val mainExecutor = ContextCompat.getMainExecutor(application)

    private val tunnelManagers = ConcurrentHashMap<String, FreeTunnelManager>()
    private val _tunnelStatesByBrowser = MutableStateFlow<Map<String, TunnelState>>(emptyMap())
    private val _proxyStatesByBrowser = MutableStateFlow<Map<String, ProxyState>>(emptyMap())
    private val _utlsStatesByBrowser = MutableStateFlow<Map<String, UtlsEngineState>>(emptyMap())

    private val _browserSessions = MutableStateFlow<List<BrowserSession>>(emptyList())
    val browserSessions: StateFlow<List<BrowserSession>> = _browserSessions.asStateFlow()

    private val _activeBrowserId = MutableStateFlow("")
    val activeBrowserId: StateFlow<String> = _activeBrowserId.asStateFlow()

    val tunnelState: StateFlow<TunnelState> = combine(_tunnelStatesByBrowser, _activeBrowserId) { map, activeId ->
        map[activeId] ?: TunnelState.Off
    }.stateIn(viewModelScope, SharingStarted.Eagerly, TunnelState.Off)

    val proxyState: StateFlow<ProxyState> = combine(_proxyStatesByBrowser, _activeBrowserId) { map, activeId ->
        if (!ProxyManager.isSupported()) ProxyState.Unsupported
        else map[activeId] ?: ProxyState.Disabled
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        if (ProxyManager.isSupported()) ProxyState.Disabled else ProxyState.Unsupported
    )

    val utlsState: StateFlow<UtlsEngineState> = combine(_utlsStatesByBrowser, _activeBrowserId) { map, activeId ->
        if (!utlsEngineManager.isNativeSupported()) UtlsEngineState.Unavailable
        else map[activeId] ?: UtlsEngineState.Off(caTrusted = false)
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        if (utlsEngineManager.isNativeSupported()) UtlsEngineState.Off(caTrusted = false) else UtlsEngineState.Unavailable
    )

    val appSettings: StateFlow<AppSettings> = repository.appSettings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = AppSettings()
    )

    private val _osCameraGranted = MutableStateFlow(checkOsCameraPermission())
    val osCameraGranted: StateFlow<Boolean> = _osCameraGranted.asStateFlow()

    val cameraPermissionEnabled: StateFlow<Boolean> = combine(appSettings, _osCameraGranted) { settings, granted ->
        settings.cameraPermissionEnabled && granted
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = false
    )

    sealed interface CloneInstallState {
        data object Idle : CloneInstallState
        data class NeedsUnknownSourcesPermission(val packageId: String, val appLabel: String) : CloneInstallState
        data class Building(val packageId: String, val appLabel: String, val step: String) : CloneInstallState
        data class AwaitingInstaller(val packageId: String, val appLabel: String) : CloneInstallState
        data class Installed(val packageId: String, val appLabel: String) : CloneInstallState
        data class Error(val packageId: String, val appLabel: String, val message: String) : CloneInstallState
    }

    private val _cloneInstallState = MutableStateFlow<CloneInstallState>(CloneInstallState.Idle)
    val cloneInstallState: StateFlow<CloneInstallState> = _cloneInstallState.asStateFlow()
    private var pendingCloneIdentity: ApkCloneManager.CloneIdentity? = null

    private val _clearInProgress = MutableStateFlow(false)
    val clearInProgress: StateFlow<Boolean> = _clearInProgress.asStateFlow()

    private val _multiProfileSupported = MutableStateFlow(webViewStore.isMultiProfileSupported())
    val multiProfileSupported: StateFlow<Boolean> = _multiProfileSupported.asStateFlow()

    private val _events = MutableSharedFlow<BrowserActionEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<BrowserActionEvent> = _events.asSharedFlow()

    val xAutoEnabled: StateFlow<Boolean> = TelegramAutomationBus.state
        .map { it.xAutoEnabled }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = TelegramAutomationBus.snapshot().xAutoEnabled
        )

    val xAccounts: StateFlow<List<XAccountEntity>> = repository.xAccounts.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList()
    )

    private var hasAppliedDefaultOpen = false
    private var pendingAutomationUrl: String? = null
    private var isFinishingChainStep = false
    private var isFinishingXChainStep = false
    private var pendingAutoEnableUtlsAfterCa = false
    private var lastPreparedCycleId = -1L
    private var lastHandledSignupCycleId = -1L
    private var lastHandledOtpCycleKey = ""
    private var lastPreparedXCycleId = -1L
    private var lastHandledXSignupOtpKey = ""
    private var lastHandledX2faOtpKey = ""
    private var lastResetXCycleId = -1L
    private var lastRandomX2faKey = ""
    private val routingMutex = Mutex()
    private val geoSyncJobs = ConcurrentHashMap<String, Job>()
    private val routingJobsByBrowser = ConcurrentHashMap<String, Job>()
    private val recentPickedPresetIds = ArrayDeque<String>()
    private val secureRandom = java.security.SecureRandom()

    init {
        TelegramAutomationBus.ensureInitialized(application)
        webViewStore.updateXAutoForAll(TelegramAutomationBus.snapshot().xAutoEnabled)
        loadSavedSessions()
        observeTelegramAutomationBus()
        startStuckPageWatchdog()
    }

    private fun observeTelegramAutomationBus() {
        viewModelScope.launch {
            TelegramAutomationBus.state.collect { st ->
                if (st.xAutoEnabled) {
                    if (st.xPhase == XAutomationPhase.WAIT_MMX_CREDS && st.xCycleId != lastResetXCycleId) {
                        lastResetXCycleId = st.xCycleId
                        lastPreparedXCycleId = -1L
                        lastHandledXSignupOtpKey = ""
                        lastHandledX2faOtpKey = ""
                        isFinishingXChainStep = false
                    }
                    when (st.xPhase) {
                        XAutomationPhase.X_SIGNUP -> {
                            if (st.xEmail.isNotBlank() && st.xCycleId > 0L && st.xCycleId != lastPreparedXCycleId) {
                                lastPreparedXCycleId = st.xCycleId
                                openNewMobileBrowserForX("https://x.com/login")
                            }
                        }
                        XAutomationPhase.X_SIGNUP_OTP_READY -> {
                            val key = "${st.xCycleId}:${st.xSignupOtp}"
                            if (st.xSignupOtp.length == 6 && key != lastHandledXSignupOtpKey) {
                                lastHandledXSignupOtpKey = key
                                notifyXAutoStep()
                            }
                        }
                        XAutomationPhase.X_2FA_OTP_READY -> {
                            val key = "${st.xCycleId}:${st.x2faOtpRetryNonce}:${st.x2faOtp}"
                            if (st.x2faOtp.length == 6 && key != lastHandledX2faOtpKey) {
                                lastHandledX2faOtpKey = key
                                notifyXAutoStep()
                            }
                        }
                        else -> Unit
                    }
                }

                if (!st.autoEnabled) return@collect
                when (st.phase) {
                    AutomationPhase.RUNNING_TASKL1,
                    AutomationPhase.RUNNING_PAYGO -> {
                        if (st.cycleId > 0L && st.cycleId != lastPreparedCycleId) {
                            lastPreparedCycleId = st.cycleId
                            openAutomationSignupUrl(TelegramActivity.INSTAGRAM_SIGNUP_URL)
                        }
                    }
                    AutomationPhase.IG_SIGNUP -> {
                        if (st.igEmail.isNotBlank() && st.cycleId > 0L) {
                            if (st.cycleId != lastPreparedCycleId) {
                                lastPreparedCycleId = st.cycleId
                                lastHandledSignupCycleId = st.cycleId
                                openAutomationSignupUrl(TelegramActivity.INSTAGRAM_SIGNUP_URL)
                            } else if (st.cycleId != lastHandledSignupCycleId) {
                                lastHandledSignupCycleId = st.cycleId
                                notifyAutomationOtpReady()
                            }
                        }
                    }
                    AutomationPhase.OTP_READY -> {
                        val otpKey = "${st.cycleId}:${st.igOtp}"
                        if (st.igOtp.length == 6 && otpKey != lastHandledOtpCycleKey) {
                            lastHandledOtpCycleKey = otpKey
                            notifyAutomationOtpReady()
                        }
                    }
                    else -> Unit
                }
            }
        }
    }

    private fun tunnelManagerFor(browserId: String): FreeTunnelManager {
        return tunnelManagers.getOrPut(browserId) {
            val manager = FreeTunnelManager(getApplication(), browserId)
            viewModelScope.launch {
                manager.tunnelState.collect { st ->
                    _tunnelStatesByBrowser.update { it + (browserId to st) }
                }
            }
            manager
        }
    }

    private fun setBrowserProxyState(browserId: String, state: ProxyState) {
        if (browserId.isBlank()) return
        _proxyStatesByBrowser.update { it + (browserId to state) }
    }

    private fun setBrowserUtlsState(browserId: String, state: UtlsEngineState) {
        if (browserId.isBlank()) return
        _utlsStatesByBrowser.update { it + (browserId to state) }
    }

    private fun refreshBackgroundBrowserStatusIndicators(session: BrowserSession, caTrusted: Boolean) {
        val profileKey = UtlsEngineManager.mapProfileKey(
            session.customUserAgent,
            session.selectedProfileLabel,
            session.phoneProfileId
        )
        val upstreamLabel = when {
            _tunnelStatesByBrowser.value[session.id] is TunnelState.Connected -> {
                val t = _tunnelStatesByBrowser.value[session.id] as TunnelState.Connected
                "Free IP (${t.activeNode.displayHostPort})"
            }
            session.proxyEnabled && session.isProxyConfigured -> {
                val proto = parseTunnelProtocol(session.proxyProtocol)
                if (proto != TunnelProtocol.HTTP) "${proto.name.lowercase()}://${session.proxyHost}:${session.proxyPort}"
                else "${session.proxyHost}:${session.proxyPort}"
            }
            else -> "Direct"
        }
        val uState = when {
            !utlsEngineManager.isNativeSupported() -> UtlsEngineState.Unavailable
            session.utlsEnabled -> UtlsEngineState.Active(
                localPort = 0,
                profileKey = profileKey,
                upstreamLabel = upstreamLabel,
                caTrusted = caTrusted
            )
            else -> UtlsEngineState.Off(caTrusted = caTrusted)
        }
        setBrowserUtlsState(session.id, uState)

        val pState = when {
            !ProxyManager.isSupported() -> ProxyState.Unsupported
            session.proxyEnabled && session.isProxyConfigured -> ProxyState.Active(session.id)
            else -> ProxyState.Disabled
        }
        setBrowserProxyState(session.id, pState)
    }

    private fun syncSanitizerHeaderProfileImmediately(browser: BrowserSession) {
        val resolvedUaForSpec = if (browser.desktopModeEnabled) {
            webViewStore.effectiveUserAgentForBrowser(browser.customUserAgent, browser.shieldEnabled, true)
        } else {
            browser.customUserAgent
        }
        val spec = PrivacyFingerprintShield.parseUaProfile(
            resolvedUaForSpec,
            browser.identitySeed,
            browser.selectedProfileLabel,
            browser.phoneProfileId
        )
        val effectiveUa = if (browser.shieldEnabled && (browser.customUserAgent.isNotBlank() || browser.desktopModeEnabled)) {
            webViewStore.effectiveUserAgentForBrowser(browser.customUserAgent, true, browser.desktopModeEnabled)
        } else {
            ""
        }
        val profileKey = UtlsEngineManager.mapProfileKey(
            resolvedUaForSpec,
            browser.selectedProfileLabel,
            browser.phoneProfileId
        )
        val prevProfile = localHeaderSanitizerProxy.activeProfile
        val sameBrowser = prevProfile.browserId == browser.id
        val nextUtlsPort = if (sameBrowser && browser.utlsEnabled && utlsEngineManager.isNativeSupported()) {
            utlsEngineManager.updateProfileIfRunning(profileKey, browser.id)
            prevProfile.utlsLocalPort
        } else {
            0
        }
        val isAppleSafari = spec.platform == "iOS" || (spec.platform == "macOS" && spec.jsVendor.contains("Apple"))
        val chOverrides = if (browser.shieldEnabled) {
            PrivacyFingerprintShield.buildSanitizedClientHintHeaders(spec)
        } else {
            emptyMap()
        }
        val stripZstd = if (spec.isFirefox) {
            (spec.browserMajorVersion.toIntOrNull() ?: 136) < 126
        } else {
            (spec.chromeMajorVersion.toIntOrNull() ?: 134) < 123
        }
        val upstream = resolveUpstreamForBrowser(browser)
        localHeaderSanitizerProxy.activeProfile = RequestSanitizerProfile(
            browserId = browser.id,
            shieldEnabled = browser.shieldEnabled,
            userAgent = effectiveUa,
            acceptLanguage = webViewStore.acceptLanguageHeaderForBrowser(browser.id),
            isAppleSafari = isAppleSafari,
            isFirefox = spec.isFirefox,
            upstreamMode = upstream.mode,
            upstreamHost = upstream.host,
            upstreamPort = upstream.port,
            upstreamUsername = upstream.user,
            upstreamPassword = upstream.pass,
            utlsLocalPort = nextUtlsPort,
            clientHintOverrides = chOverrides,
            stripZstd = stripZstd
        )
        localHeaderSanitizerProxy.closeSocketsNotMatchingBrowser(browser.id)
    }

    private fun generateUniqueIdentitySeed(): Long {
        val usedSeeds = _browserSessions.value.map { it.identitySeed }.toSet()
        var candidate: Long
        do {
            val raw = secureRandom.nextLong() and Long.MAX_VALUE
            candidate = if (raw < 100_000L) raw + 100_000L else raw
        } while (candidate in usedSeeds)
        return candidate
    }

    private fun loadSavedSessions() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.ensureSettingsInitialized()
            var allWithTabs = repository.getAllBrowsersWithTabs()

            if (allWithTabs.isEmpty()) {
                val firstBrowserId = UUID.randomUUID().toString()
                val firstTabId = UUID.randomUUID().toString()
                val initialPreset = BrowserCatalog.defaultPreset()
                val initialBuilt = BrowserCatalog.buildIdentityForPreset(initialPreset)
                val initialProfile = initialBuilt.phoneProfile
                val initialSeed = generateUniqueIdentitySeed()
                repository.insertBrowser(
                    BrowserEntity(
                        id = firstBrowserId,
                        name = "Browser 1",
                        orderIndex = 0,
                        isActive = true,
                        activeTabIndex = 0,
                        userAgent = initialBuilt.userAgentType.name,
                        customUserAgent = initialBuilt.userAgentString,
                        selectedProfileLabel = initialBuilt.profileLabel,
                        identitySeed = initialSeed,
                        browserAppId = initialPreset.id,
                        phoneProfileId = initialProfile.id,
                        shieldEnabled = true,
                        utlsEnabled = utlsEngineManager.isNativeSupported()
                    )
                )
                repository.insertTab(
                    TabEntity(
                        id = firstTabId,
                        browserId = firstBrowserId,
                        orderIndex = 0,
                        url = "",
                        title = "Home"
                    )
                )
                repository.seedDefaultPinnedLinksIfEmpty(firstBrowserId)
                allWithTabs = repository.getAllBrowsersWithTabs()
            }

            val sessions = allWithTabs.map { bwt ->
                val uaType = UserAgentType.entries.firstOrNull { it.name == bwt.browser.userAgent }
                    ?: UserAgentType.DEFAULT
                val resolvedAppId = bwt.browser.browserAppId.ifBlank {
                    BrowserCatalog.inferPresetFromSession(
                        bwt.browser.browserAppId,
                        bwt.browser.customUserAgent,
                        bwt.browser.selectedProfileLabel
                    )?.id.orEmpty()
                }
                val resolvedPhoneProfileId = bwt.browser.phoneProfileId.ifBlank {
                    PhoneCatalog.findMatchingProfile(
                        bwt.browser.customUserAgent,
                        bwt.browser.selectedProfileLabel
                    )?.id.orEmpty()
                }
                val tabs = bwt.tabs.sortedBy { it.orderIndex }.ifEmpty {
                    val freshTab = TabEntity(
                        id = UUID.randomUUID().toString(),
                        browserId = bwt.browser.id,
                        orderIndex = 0,
                        url = "",
                        title = "Home"
                    )
                    repository.insertTab(freshTab)
                    listOf(freshTab)
                }.map { tabEntity ->
                    TabSession(
                        id = tabEntity.id,
                        url = tabEntity.url,
                        title = tabEntity.title.ifBlank { if (tabEntity.url.isBlank()) "Home" else tabEntity.url },
                        loadRequestId = if (tabEntity.url.isNotBlank()) 1L else 0L
                    )
                }

                // Clear stale freeIpEnabled flag on cold process boot
                if (bwt.browser.freeIpEnabled) {
                    repository.setBrowserFreeIp(bwt.browser.id, false)
                }

                BrowserSession(
                    id = bwt.browser.id,
                    name = bwt.browser.name,
                    tabs = tabs,
                    activeTabIndex = bwt.browser.activeTabIndex.coerceIn(0, (tabs.size - 1).coerceAtLeast(0)),
                    userAgent = uaType,
                    customUserAgent = bwt.browser.customUserAgent,
                    selectedProfileLabel = bwt.browser.selectedProfileLabel.ifBlank { uaType.shortName },
                    identitySeed = bwt.browser.identitySeed,
                    browserAppId = resolvedAppId,
                    phoneProfileId = resolvedPhoneProfileId,
                    shieldEnabled = bwt.browser.shieldEnabled,
                    autoEnabled = bwt.browser.autoEnabled,
                    desktopModeEnabled = bwt.browser.desktopModeEnabled,
                    utlsEnabled = bwt.browser.utlsEnabled,
                    freeIpEnabled = false,
                    proxyEnabled = bwt.browser.proxyEnabled,
                    proxyHasCredentials = bwt.browser.proxyHasCredentials,
                    proxyProtocol = bwt.browser.proxyProtocol,
                    proxyHost = bwt.browser.proxyHost,
                    proxyPort = bwt.browser.proxyPort
                )
            }

            val activeId = allWithTabs.firstOrNull { it.browser.isActive }?.browser?.id
                ?: sessions.firstOrNull()?.id.orEmpty()

            val queuedAutoUrl = pendingAutomationUrl
            val preSessions = sessions.map { s ->
                if (queuedAutoUrl.isNullOrBlank() && s.id == activeId && s.tabs.any { it.url.isNotBlank() }) {
                    s.copy(
                        tabs = s.tabs.map { t ->
                            if (t.url.isNotBlank()) t.copy(loadRequestId = 0L, isLoading = true, progress = 10) else t
                        }
                    )
                } else {
                    s
                }
            }

            _browserSessions.value = preSessions
            _activeBrowserId.value = activeId

            val caTrusted = utlsEngineManager.isCaTrustedBySystem()
            preSessions.forEach { session ->
                tunnelManagerFor(session.id)
                refreshBackgroundBrowserStatusIndicators(session, caTrusted)
            }

            val activeSession = preSessions.firstOrNull { it.id == activeId }
            TelegramAutomationBus.setAutoEnabled(getApplication(), activeSession?.autoEnabled == true)

            if (activeId.isNotBlank()) {
                repository.seedDefaultPinnedLinksIfEmpty(activeId)
            }

            val startupLink = if (queuedAutoUrl.isNullOrBlank() && !hasAppliedDefaultOpen && activeId.isNotBlank()) {
                repository.getDefaultOpenLink(activeId)
            } else {
                null
            }
            val startupTab = activeSession?.activeTab
            val willAutoOpenStartup = startupLink != null && startupTab != null && startupTab.url.isBlank()
            val hasRestoredActiveTab = activeSession != null && !willAutoOpenStartup && queuedAutoUrl.isNullOrBlank() &&
                activeSession.tabs.any { it.url.isNotBlank() }

            if (activeSession != null) {
                syncSanitizerHeaderProfileImmediately(activeSession)
                reconcileNetworkProxyRouting(silent = true)
                if (willAutoOpenStartup || hasRestoredActiveTab) {
                    withTimeoutOrNull(2200L) {
                        if (activeSession.proxyEnabled && activeSession.isProxyConfigured) {
                            val creds = if (activeSession.proxyHasCredentials) secureProxyStore.loadCredentials(activeSession.id) else null
                            syncProxyTimezoneNow(
                                activeSession.id,
                                activeSession.proxyHost,
                                activeSession.proxyPort,
                                creds?.username.orEmpty(),
                                creds?.password.orEmpty(),
                                parseTunnelProtocol(activeSession.proxyProtocol),
                                reloadIfGeoChanged = false
                            )
                        } else {
                            syncDirectTimezoneNow(activeSession.id, reloadIfGeoChanged = false)
                        }
                    }
                    val bootLoadId = System.nanoTime()
                    updateBrowserInState(activeSession.id) { cur ->
                        cur.copy(
                            tabs = cur.tabs.map { t ->
                                if (t.url.isNotBlank() && t.loadRequestId == 0L) {
                                    t.copy(loadRequestId = bootLoadId)
                                } else {
                                    t
                                }
                            }
                        )
                    }
                } else if (activeSession.proxyEnabled && activeSession.isProxyConfigured) {
                    val creds = if (activeSession.proxyHasCredentials) secureProxyStore.loadCredentials(activeSession.id) else null
                    syncProxyTimezoneAsync(
                        activeSession.id,
                        activeSession.proxyHost,
                        activeSession.proxyPort,
                        creds?.username.orEmpty(),
                        creds?.password.orEmpty(),
                        parseTunnelProtocol(activeSession.proxyProtocol)
                    )
                } else {
                    syncDirectTimezoneAsync(activeSession.id)
                }
            }

            if (!queuedAutoUrl.isNullOrBlank()) {
                pendingAutomationUrl = null
                hasAppliedDefaultOpen = true
                openAutomationSignupUrl(queuedAutoUrl)
            } else if (!hasAppliedDefaultOpen && activeId.isNotBlank()) {
                hasAppliedDefaultOpen = true
                if (willAutoOpenStartup && startupLink != null) {
                    navigateToUrl(startupLink.url)
                }
            }
        }
    }

    fun handleIncomingExternalUrl(url: String) {
        if (url.isBlank()) return
        val activeSession = currentBrowser() ?: return
        val activeTab = activeSession.activeTab
        if (activeTab != null && activeTab.url.isBlank()) {
            navigateToUrl(url)
        } else {
            addTab(url)
        }
    }

    fun currentBrowser(): BrowserSession? {
        val activeId = _activeBrowserId.value
        return _browserSessions.value.firstOrNull { it.id == activeId } ?: _browserSessions.value.firstOrNull()
    }

    fun verifyLocalCaCert(error: SslError?): Boolean {
        return utlsEngineManager.isLeafCertificateSignedByLocalCa(error)
    }

    fun pickNextDifferentBrowserPreset(excludeId: String? = null): BrowserPreset {
        val openAppIds = _browserSessions.value.mapNotNull { session ->
            session.browserAppId.ifBlank {
                BrowserCatalog.inferPresetFromSession(
                    session.browserAppId,
                    session.customUserAgent,
                    session.selectedProfileLabel
                )?.id
            }
        }
        val picked = BrowserCatalog.pickNextDifferentPreset(
            activeBrowserAppIds = openAppIds,
            recentPresetIds = recentPickedPresetIds,
            excludeId = excludeId,
            preferAndroidChromium = true
        )
        recentPickedPresetIds.addLast(picked.id)
        val maxRecent = BrowserCatalog.standaloneAndroidChromiumPresets.size.coerceAtLeast(1)
        while (recentPickedPresetIds.size >= maxRecent) {
            recentPickedPresetIds.removeFirst()
        }
        return picked
    }

    fun suggestedBrowserName(preset: BrowserPreset? = null): String {
        val existingNames = _browserSessions.value.map { it.name }.toSet()
        if (preset != null) {
            val base = preset.name
            if (base !in existingNames) return base
            var idx = 2
            while ("$base $idx" in existingNames) {
                idx++
            }
            return "$base $idx"
        }
        var idx = _browserSessions.value.size + 1
        while ("Browser $idx" in existingNames) {
            idx++
        }
        return "Browser $idx"
    }

    fun addBrowser(
        rawName: String,
        preset: BrowserPreset? = null,
        phoneProfile: PhoneVersionProfile? = null
    ): String {
        val chosenPreset = preset ?: pickNextDifferentBrowserPreset()
        if (preset != null) {
            recentPickedPresetIds.addLast(preset.id)
            while (recentPickedPresetIds.size >= BrowserCatalog.presets.size) {
                recentPickedPresetIds.removeFirst()
            }
        }
        val name = rawName.trim().ifBlank { suggestedBrowserName(chosenPreset) }
        val newBrowserId = UUID.randomUUID().toString()
        val firstTabId = UUID.randomUUID().toString()
        val orderIndex = _browserSessions.value.size

        val built = if (phoneProfile != null) {
            BrowserCatalog.buildIdentityForPhoneAndPreset(phoneProfile, chosenPreset)
        } else {
            BrowserCatalog.buildIdentityForPreset(chosenPreset)
        }
        val initUa = built.userAgentString
        val initLabel = built.profileLabel
        val initType = built.userAgentType
        val initPhoneId = built.phoneProfile.id
        val initSeed = generateUniqueIdentitySeed()
        val autoUtls = utlsEngineManager.isNativeSupported()

        val newSession = BrowserSession(
            id = newBrowserId,
            name = name,
            tabs = listOf(TabSession(id = firstTabId, url = "", title = "Home")),
            activeTabIndex = 0,
            userAgent = initType,
            customUserAgent = initUa,
            selectedProfileLabel = initLabel,
            identitySeed = initSeed,
            browserAppId = chosenPreset.id,
            phoneProfileId = initPhoneId,
            shieldEnabled = true,
            autoEnabled = false,
            desktopModeEnabled = false,
            utlsEnabled = autoUtls,
            freeIpEnabled = false,
            proxyEnabled = false
        )

        tunnelManagerFor(newBrowserId)
        _browserSessions.update { it + newSession }
        _activeBrowserId.value = newBrowserId
        webViewStore.pauseInactiveBrowsers(newBrowserId)
        webViewStore.setLocalMitmAllowedForBrowser(newBrowserId, true)
        syncSanitizerHeaderProfileImmediately(newSession)
        if (!TelegramAutomationBus.snapshot().xAutoEnabled) {
            TelegramAutomationBus.setAutoEnabled(getApplication(), false)
        }

        routingJobsByBrowser[newBrowserId]?.cancel()
        routingJobsByBrowser[newBrowserId] = viewModelScope.launch(Dispatchers.IO) {
            val caTrusted = utlsEngineManager.isCaTrustedBySystem()
            refreshBackgroundBrowserStatusIndicators(newSession, caTrusted)
            repository.insertBrowser(
                BrowserEntity(
                    id = newBrowserId,
                    name = name,
                    orderIndex = orderIndex,
                    isActive = true,
                    activeTabIndex = 0,
                    userAgent = initType.name,
                    customUserAgent = initUa,
                    selectedProfileLabel = initLabel,
                    identitySeed = initSeed,
                    browserAppId = chosenPreset.id,
                    phoneProfileId = initPhoneId,
                    shieldEnabled = true,
                    autoEnabled = false,
                    desktopModeEnabled = false,
                    utlsEnabled = autoUtls,
                    freeIpEnabled = false,
                    proxyEnabled = false
                )
            )
            repository.setActiveBrowser(newBrowserId)
            repository.insertTab(
                TabEntity(
                    id = firstTabId,
                    browserId = newBrowserId,
                    orderIndex = 0,
                    url = "",
                    title = "Home"
                )
            )
            reconcileNetworkProxyRouting(silent = true)
            repository.seedDefaultPinnedLinksIfEmpty(newBrowserId)
            syncDirectTimezoneAsync(newBrowserId)
        }

        val hwSummary = PrivacyFingerprintShield.summaryForSeed(initUa, initSeed, initLabel, initPhoneId)
        _events.tryEmit(
            BrowserActionEvent.Message("${chosenPreset.name} (${chosenPreset.platform.label}) • ${built.phoneProfile.deviceName} • $hwSummary")
        )
        return newBrowserId
    }

    fun switchBrowser(browserId: String) {
        if (_activeBrowserId.value == browserId) return
        val target = _browserSessions.value.firstOrNull { it.id == browserId } ?: return
        val needsSwitchGeoWait = webViewStore.getTimezoneForBrowser(browserId).isBlank() &&
            target.tabs.any { it.url.isNotBlank() && it.loadRequestId == 1L }
        if (needsSwitchGeoWait) {
            updateBrowserInState(browserId) { cur ->
                cur.copy(
                    tabs = cur.tabs.map { t ->
                        if (t.url.isNotBlank() && t.loadRequestId == 1L) t.copy(loadRequestId = 0L, isLoading = true, progress = 10) else t
                    }
                )
            }
        }
        _activeBrowserId.value = browserId
        webViewStore.pauseInactiveBrowsers(browserId)
        webViewStore.setLocalMitmAllowedForBrowser(
            browserId,
            target.shieldEnabled || target.utlsEnabled || target.proxyEnabled
        )
        syncSanitizerHeaderProfileImmediately(target)
        if (!TelegramAutomationBus.snapshot().xAutoEnabled) {
            TelegramAutomationBus.setAutoEnabled(getApplication(), target.autoEnabled)
        }

        routingJobsByBrowser[browserId]?.cancel()
        routingJobsByBrowser[browserId] = viewModelScope.launch(Dispatchers.IO) {
            repository.setActiveBrowser(browserId)
            reconcileNetworkProxyRouting(silent = true)
            repository.seedDefaultPinnedLinksIfEmpty(browserId)
            val tState = _tunnelStatesByBrowser.value[browserId]
            if (needsSwitchGeoWait && tState !is TunnelState.Connected) {
                awaitOrRunGeoSyncForBrowser(target)
                val loadId = System.nanoTime()
                updateBrowserInState(browserId) { cur ->
                    cur.copy(
                        tabs = cur.tabs.map { t ->
                            if (t.url.isNotBlank() && t.loadRequestId == 0L) t.copy(loadRequestId = loadId) else t
                        }
                    )
                }
            } else if (tState !is TunnelState.Connected && webViewStore.getTimezoneForBrowser(browserId).isBlank()) {
                if (target.proxyEnabled && target.isProxyConfigured) {
                    val creds = if (target.proxyHasCredentials) secureProxyStore.loadCredentials(browserId) else null
                    syncProxyTimezoneAsync(
                        browserId,
                        target.proxyHost,
                        target.proxyPort,
                        creds?.username.orEmpty(),
                        creds?.password.orEmpty(),
                        parseTunnelProtocol(target.proxyProtocol)
                    )
                } else {
                    syncDirectTimezoneAsync(browserId)
                }
            }
        }
    }

    fun closeBrowser(browserId: String) {
        val currentList = _browserSessions.value
        if (currentList.size <= 1) {
            clearBrowserData()
            return
        }
        val idx = currentList.indexOfFirst { it.id == browserId }
        if (idx < 0) return

        val remaining = currentList.filterNot { it.id == browserId }
        val wasActive = _activeBrowserId.value == browserId
        val newActiveId = if (wasActive) {
            remaining.getOrNull((idx - 1).coerceAtLeast(0))?.id ?: remaining.first().id
        } else {
            _activeBrowserId.value
        }

        _browserSessions.value = remaining
        _activeBrowserId.value = newActiveId
        if (wasActive) {
            remaining.firstOrNull { it.id == newActiveId }?.let { syncSanitizerHeaderProfileImmediately(it) }
        }

        geoSyncJobs.remove(browserId)?.cancel()
        routingJobsByBrowser.remove(browserId)?.cancel()
        tunnelManagers.remove(browserId)?.stopTunnel()
        _tunnelStatesByBrowser.update { it - browserId }
        _proxyStatesByBrowser.update { it - browserId }
        _utlsStatesByBrowser.update { it - browserId }
        secureProxyStore.clearCredentials(browserId)

        viewModelScope.launch(Dispatchers.Main) {
            webViewStore.deleteBrowserProfile(browserId)
        }
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteBrowser(browserId)
            repository.setActiveBrowser(newActiveId)
            if (wasActive) {
                val nextTarget = remaining.firstOrNull { it.id == newActiveId }
                if (!TelegramAutomationBus.snapshot().xAutoEnabled) {
                    TelegramAutomationBus.setAutoEnabled(getApplication(), nextTarget?.autoEnabled == true)
                }
                reconcileNetworkProxyRouting(silent = true)
            }
        }
    }

    fun addTab(initialUrl: String = "") {
        val browser = currentBrowser() ?: return
        val normalized = if (initialUrl.isBlank()) "" else UrlUtils.normalizeInputToUrl(initialUrl)
        val tabId = UUID.randomUUID().toString()
        val tabTitle = if (normalized.isBlank()) "Home" else UrlUtils.extractHost(normalized).ifBlank { normalized }
        val activeRouting = routingJobsByBrowser[browser.id]
        val needsRoutingWait = normalized.isNotBlank() && activeRouting?.isActive == true
        val needsGeoWait = normalized.isNotBlank() &&
            (webViewStore.getTimezoneForBrowser(browser.id).isBlank() || geoSyncJobs[browser.id]?.isActive == true)
        val needsWait = needsRoutingWait || needsGeoWait
        val newTab = TabSession(
            id = tabId,
            url = normalized,
            title = tabTitle,
            isLoading = needsWait,
            progress = if (needsWait) 10 else 0,
            loadRequestId = if (normalized.isNotBlank() && !needsWait) System.nanoTime() else 0L
        )
        val newTabs = browser.tabs + newTab
        val newIndex = newTabs.lastIndex

        updateBrowserInState(browser.id) {
            it.copy(tabs = newTabs, activeTabIndex = newIndex)
        }

        viewModelScope.launch(Dispatchers.IO) {
            repository.insertTab(
                TabEntity(
                    id = tabId,
                    browserId = browser.id,
                    orderIndex = newIndex,
                    url = normalized,
                    title = newTab.title
                )
            )
            repository.updateActiveTabIndex(browser.id, newIndex)
            if (needsWait) {
                if (needsRoutingWait) {
                    withTimeoutOrNull(4500L) { activeRouting?.join() }
                }
                if (needsGeoWait) {
                    awaitOrRunGeoSyncForBrowser(browser)
                }
                updateTabInState(browser.id, tabId) {
                    if (it.url == normalized && it.loadRequestId == 0L) {
                        it.copy(loadRequestId = System.nanoTime())
                    } else {
                        it
                    }
                }
            }
        }
    }

    fun openInNewTab(browserId: String, url: String) {
        val normalized = UrlUtils.normalizeInputToUrl(url)
        if (normalized.isBlank()) return
        val browser = _browserSessions.value.firstOrNull { it.id == browserId } ?: return
        val tabId = UUID.randomUUID().toString()
        val activeRouting = routingJobsByBrowser[browser.id]
        val needsRoutingWait = activeRouting?.isActive == true
        val needsGeoWait = webViewStore.getTimezoneForBrowser(browser.id).isBlank() ||
            geoSyncJobs[browser.id]?.isActive == true
        val needsWait = needsRoutingWait || needsGeoWait
        val newTab = TabSession(
            id = tabId,
            url = normalized,
            title = UrlUtils.extractHost(normalized).ifBlank { normalized },
            isLoading = needsWait,
            progress = if (needsWait) 10 else 0,
            loadRequestId = if (needsWait) 0L else System.nanoTime()
        )
        val newTabs = browser.tabs + newTab
        val newIndex = newTabs.lastIndex
        updateBrowserInState(browserId) {
            it.copy(tabs = newTabs, activeTabIndex = newIndex)
        }
        viewModelScope.launch(Dispatchers.IO) {
            repository.insertTab(
                TabEntity(
                    id = tabId,
                    browserId = browserId,
                    orderIndex = newIndex,
                    url = normalized,
                    title = newTab.title
                )
            )
            repository.updateActiveTabIndex(browserId, newIndex)
            if (needsWait) {
                if (needsRoutingWait) {
                    withTimeoutOrNull(4500L) { activeRouting?.join() }
                }
                if (needsGeoWait) {
                    awaitOrRunGeoSyncForBrowser(browser)
                }
                updateTabInState(browserId, tabId) {
                    if (it.url == normalized && it.loadRequestId == 0L) {
                        it.copy(loadRequestId = System.nanoTime())
                    } else {
                        it
                    }
                }
            }
        }
    }

    fun switchTab(tabIndex: Int) {
        val browser = currentBrowser() ?: return
        if (tabIndex !in browser.tabs.indices || browser.activeTabIndex == tabIndex) return
        updateBrowserInState(browser.id) { it.copy(activeTabIndex = tabIndex) }
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateActiveTabIndex(browser.id, tabIndex)
        }
    }

    fun closeTab(tabIndex: Int) {
        val browser = currentBrowser() ?: return
        val targetTab = browser.tabs.getOrNull(tabIndex) ?: return

        if (browser.tabs.size <= 1) {
            val freshTabId = UUID.randomUUID().toString()
            val freshTab = TabSession(id = freshTabId, url = "", title = "Home")
            updateBrowserInState(browser.id) {
                it.copy(tabs = listOf(freshTab), activeTabIndex = 0)
            }
            viewModelScope.launch(Dispatchers.Main) {
                webViewStore.destroyTab(browser.id, targetTab.id)
            }
            viewModelScope.launch(Dispatchers.IO) {
                repository.deleteTab(targetTab.id)
                repository.insertTab(
                    TabEntity(
                        id = freshTabId,
                        browserId = browser.id,
                        orderIndex = 0,
                        url = "",
                        title = "Home"
                    )
                )
                repository.updateActiveTabIndex(browser.id, 0)
            }
            return
        }

        val remaining = browser.tabs.filterIndexed { index, _ -> index != tabIndex }
        val newActiveIndex = when {
            browser.activeTabIndex > tabIndex -> browser.activeTabIndex - 1
            browser.activeTabIndex >= remaining.size -> remaining.lastIndex
            else -> browser.activeTabIndex
        }.coerceAtLeast(0)

        updateBrowserInState(browser.id) {
            it.copy(tabs = remaining, activeTabIndex = newActiveIndex)
        }
        viewModelScope.launch(Dispatchers.Main) {
            webViewStore.destroyTab(browser.id, targetTab.id)
        }
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteTab(targetTab.id)
            repository.updateActiveTabIndex(browser.id, newActiveIndex)
        }
    }

    fun navigateToUrl(rawInput: String) {
        val browser = currentBrowser() ?: return
        val tab = browser.activeTab ?: return
        val normalized = UrlUtils.normalizeInputToUrl(rawInput)
        if (normalized.isBlank()) return

        val title = UrlUtils.extractHost(normalized).ifBlank { normalized }
        val activeRouting = routingJobsByBrowser[browser.id]
        val needsRoutingWait = activeRouting?.isActive == true
        val needsGeoWait = webViewStore.getTimezoneForBrowser(browser.id).isBlank() ||
            geoSyncJobs[browser.id]?.isActive == true
        val needsWait = needsRoutingWait || needsGeoWait
        updateTabInState(browser.id, tab.id) {
            it.copy(
                url = normalized,
                title = title,
                isLoading = true,
                progress = 10,
                loadRequestId = if (needsWait) 0L else System.nanoTime()
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateTabUrlAndTitle(tab.id, normalized, title)
            if (needsWait) {
                if (needsRoutingWait) {
                    withTimeoutOrNull(4500L) { activeRouting?.join() }
                }
                if (needsGeoWait) {
                    awaitOrRunGeoSyncForBrowser(browser)
                }
                updateTabInState(browser.id, tab.id) {
                    if (it.url == normalized) it.copy(loadRequestId = System.nanoTime()) else it
                }
            }
        }
    }

    fun goHome() {
        val browser = currentBrowser() ?: return
        val tab = browser.activeTab ?: return
        updateTabInState(browser.id, tab.id) {
            it.copy(
                url = "",
                title = "Home",
                isLoading = false,
                progress = 0,
                canGoBack = false,
                canGoForward = false,
                loadRequestId = 0L
            )
        }
        viewModelScope.launch(Dispatchers.Main) {
            webViewStore.destroyTab(browser.id, tab.id)
        }
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateTabUrlAndTitle(tab.id, "", "Home")
        }
    }

    fun goBack(): Boolean {
        val browser = currentBrowser() ?: return false
        val tab = browser.activeTab ?: return false
        if (tab.url.isBlank()) return false
        if (webViewStore.goBack(browser.id, tab.id)) {
            return true
        }
        goHome()
        return true
    }

    fun goForward() {
        val browser = currentBrowser() ?: return
        val tab = browser.activeTab ?: return
        webViewStore.goForward(browser.id, tab.id)
    }

    fun reload() {
        val browser = currentBrowser() ?: return
        val tab = browser.activeTab ?: return
        if (tab.url.isBlank()) return
        updateTabInState(browser.id, tab.id) {
            it.copy(
                isLoading = true,
                progress = 10,
                loadRequestId = if (it.loadRequestId <= 0L) 0L else it.loadRequestId
            )
        }
        val activeRouting = routingJobsByBrowser[browser.id]
        if (activeRouting != null && activeRouting.isActive) {
            viewModelScope.launch {
                withTimeoutOrNull(4500L) { activeRouting.join() }
                if (tab.loadRequestId <= 0L) {
                    updateTabInState(browser.id, tab.id) {
                        if (it.url == tab.url && it.loadRequestId <= 0L) it.copy(loadRequestId = System.nanoTime()) else it
                    }
                } else {
                    webViewStore.reload(browser.id, tab.id, tab.url)
                }
            }
        } else {
            if (tab.loadRequestId <= 0L) {
                updateTabInState(browser.id, tab.id) {
                    if (it.url == tab.url && it.loadRequestId <= 0L) it.copy(loadRequestId = System.nanoTime()) else it
                }
            } else {
                webViewStore.reload(browser.id, tab.id, tab.url)
            }
        }
    }

    fun stopLoading() {
        val browser = currentBrowser() ?: return
        val tab = browser.activeTab ?: return
        webViewStore.stopLoading(browser.id, tab.id)
        updateTabInState(browser.id, tab.id) { it.copy(isLoading = false, progress = 100) }
    }

    fun onPageStarted(browserId: String, tabId: String, url: String) {
        updateTabInState(browserId, tabId) {
            it.copy(
                url = if (url.isNotBlank()) url else it.url,
                isLoading = true,
                progress = 15
            )
        }
    }

    fun onPageFinished(browserId: String, tabId: String, url: String, canGoBack: Boolean, canGoForward: Boolean) {
        val safeUrl = url.ifBlank { return }
        val fallbackTitle = UrlUtils.extractHost(safeUrl).ifBlank { safeUrl }
        updateTabInState(browserId, tabId) {
            it.copy(
                url = safeUrl,
                title = if (it.title == "Home" || it.title.isBlank()) fallbackTitle else it.title,
                isLoading = false,
                progress = 100,
                canGoBack = canGoBack,
                canGoForward = canGoForward
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            val currentTab = _browserSessions.value
                .firstOrNull { it.id == browserId }
                ?.tabs?.firstOrNull { it.id == tabId }
            repository.updateTabUrlAndTitle(tabId, safeUrl, currentTab?.title ?: fallbackTitle)

            val xSnap = TelegramAutomationBus.snapshot()
            val isActiveXBrowserPhase = xSnap.xPhase in setOf(
                XAutomationPhase.X_SIGNUP,
                XAutomationPhase.NEED_X_SIGNUP_OTP,
                XAutomationPhase.X_SIGNUP_OTP_READY,
                XAutomationPhase.X_TWO_FACTOR_ENROLL,
                XAutomationPhase.NEED_X_2FA_OTP,
                XAutomationPhase.X_2FA_OTP_READY
            )
            if (xSnap.xAutoEnabled &&
                isActiveXBrowserPhase &&
                TelegramAutomationBus.isBoundXBrowser(browserId, xSnap.xCycleId) &&
                com.example.browser.XAutoSignupHelper.isXUrl(safeUrl) &&
                (safeUrl.contains("login_verification", ignoreCase = true) ||
                    safeUrl.contains("/home", ignoreCase = true) ||
                    safeUrl.contains("two-fa", ignoreCase = true) ||
                    safeUrl.contains("two_fa", ignoreCase = true)) &&
                (xSnap.xUsername.isNotBlank() || xSnap.xEmail.isNotBlank())
            ) {
                val capturedCookies = webViewStore.readXCookies(browserId)
                if (capturedCookies.contains("auth_token=")) {
                    val confirmed2fa = if (xSnap.x2faConfirmed) {
                        xSnap.x2faKey.trim()
                            .takeIf { it.isNotBlank() }
                            ?.let { TotpGenerator.formatForMasterMine(it).ifBlank { it } }
                            .orEmpty()
                    } else {
                        ""
                    }
                    repository.upsertXAccount(
                        username = xSnap.xUsername,
                        email = xSnap.xEmail,
                        password = xSnap.xPassword,
                        twoFaKey = confirmed2fa,
                        cookies = capturedCookies
                    )
                }
            }
        }
    }

    fun onUrlChanged(browserId: String, tabId: String, url: String, canGoBack: Boolean, canGoForward: Boolean) {
        updateTabInState(browserId, tabId) {
            it.copy(
                url = if (url.isNotBlank()) url else it.url,
                canGoBack = canGoBack,
                canGoForward = canGoForward
            )
        }
    }

    fun onTitleChanged(browserId: String, tabId: String, title: String) {
        if (title.isBlank()) return
        updateTabInState(browserId, tabId) { it.copy(title = title) }
        val currentUrl = _browserSessions.value
            .firstOrNull { it.id == browserId }
            ?.tabs?.firstOrNull { it.id == tabId }?.url.orEmpty()
        if (currentUrl.isNotBlank()) {
            viewModelScope.launch(Dispatchers.IO) {
                repository.updateTabUrlAndTitle(tabId, currentUrl, title)
            }
        }
    }

    fun onProgressChanged(browserId: String, tabId: String, progress: Int) {
        updateTabInState(browserId, tabId) {
            it.copy(progress = progress, isLoading = progress in 1..99)
        }
    }

    fun onMultiProfileStatus(supported: Boolean) {
        if (!supported && _multiProfileSupported.value) {
            _multiProfileSupported.value = false
            _events.tryEmit(BrowserActionEvent.MultiProfileUnavailable)
        }
    }

    fun setUserAgent(type: UserAgentType) {
        val browser = currentBrowser() ?: return
        val (uaString, label) = UserAgentProvider.generateUserAgent(type)
        val matchedPhoneId = PhoneCatalog.findMatchingProfile(uaString, label)?.id.orEmpty()
        val nextSeed = generateUniqueIdentitySeed()
        applyUserAgentInternal(browser.id, type, uaString, label, nextSeed, phoneProfileId = matchedPhoneId)
    }

    fun setPhoneProfile(profile: PhoneVersionProfile) {
        val browser = currentBrowser() ?: return
        val mappedType = UserAgentProvider.userAgentTypeForProfile(profile)
        val label = "${profile.osVersionLabel} • ${profile.deviceName}"
        val nextSeed = generateUniqueIdentitySeed()
        applyUserAgentInternal(browser.id, mappedType, profile.userAgent, label, nextSeed, phoneProfileId = profile.id)
    }

    fun setCustomUserAgentString(rawUa: String, label: String = "Custom UA") {
        val browser = currentBrowser() ?: return
        val cleaned = rawUa.trim()
        if (cleaned.isBlank()) {
            setUserAgent(UserAgentType.DEFAULT)
            return
        }
        val matchedPhoneId = PhoneCatalog.findMatchingProfile(cleaned, label)?.id.orEmpty()
        val nextSeed = generateUniqueIdentitySeed()
        applyUserAgentInternal(browser.id, UserAgentType.CUSTOM_PHONE, cleaned, label, nextSeed, phoneProfileId = matchedPhoneId)
    }

    fun randomizeDeviceIdentity() {
        val browser = currentBrowser() ?: return
        val currentSpec = PrivacyFingerprintShield.parseUaProfile(
            browser.customUserAgent,
            browser.identitySeed,
            browser.selectedProfileLabel,
            browser.phoneProfileId
        )
        val currentPreset = BrowserCatalog.inferPresetFromSession(
            browser.browserAppId,
            browser.customUserAgent,
            browser.selectedProfileLabel
        )
        val targetIsIos = currentPreset?.platform == BrowserPlatform.IOS || currentSpec.platform == "iOS"
        val pool = PhoneCatalog.profiles.filter { p ->
            !p.osFamily.isDesktop &&
                (if (targetIsIos) p.osFamily.isIos else !p.osFamily.isIos) &&
                !p.modelCode.equals(currentSpec.model, ignoreCase = true)
        }.ifEmpty {
            listOf(UserAgentProvider.pickRandomMobileProfile(excludeModelCode = currentSpec.model))
        }
        val profile = pool.random()
        val chosenPreset = currentPreset?.takeIf {
            if (profile.osFamily.isIos) it.platform == BrowserPlatform.IOS else it.platform == BrowserPlatform.ANDROID
        } ?: if (profile.osFamily.isIos) {
            BrowserCatalog.findById("safari_ios")
        } else {
            BrowserCatalog.defaultPreset()
        }
        val built = if (chosenPreset != null) {
            BrowserCatalog.buildIdentityForPhoneAndPreset(profile, chosenPreset)
        } else {
            null
        }
        val uaString = built?.userAgentString ?: profile.userAgent
        val mappedType = built?.userAgentType ?: UserAgentProvider.userAgentTypeForProfile(profile)
        val label = built?.profileLabel ?: "${profile.osVersionLabel} • ${profile.deviceName}"
        val newSeed = generateUniqueIdentitySeed()
        if (!browser.shieldEnabled) {
            updateBrowserInState(browser.id) { it.copy(shieldEnabled = true) }
            viewModelScope.launch(Dispatchers.IO) {
                repository.setBrowserShield(browser.id, true)
            }
        }
        applyUserAgentInternal(
            browserId = browser.id,
            type = mappedType,
            uaString = uaString,
            label = label,
            seed = newSeed,
            phoneProfileId = profile.id,
            forceShieldOn = true,
            customMessage = "Fake Device: $label (${PrivacyFingerprintShield.summaryForSeed(uaString, newSeed, label, profile.id)})"
        )
    }

    private fun applyUserAgentInternal(
        browserId: String,
        type: UserAgentType,
        uaString: String,
        label: String,
        seed: Long,
        phoneProfileId: String = "",
        forceShieldOn: Boolean = false,
        customMessage: String? = null
    ) {
        localHeaderSanitizerProxy.closeSocketsForBrowser(browserId)
        updateBrowserInState(browserId) {
            it.copy(
                userAgent = type,
                customUserAgent = uaString,
                selectedProfileLabel = label,
                identitySeed = seed,
                phoneProfileId = phoneProfileId,
                shieldEnabled = if (forceShieldOn) true else it.shieldEnabled
            )
        }
        val updatedBrowser = _browserSessions.value.firstOrNull { it.id == browserId }
        val effectiveShield = forceShieldOn || (updatedBrowser?.shieldEnabled ?: true)
        val effectiveDesktop = updatedBrowser?.desktopModeEnabled ?: false
        webViewStore.updateUserAgentForBrowser(
            browserId,
            uaString,
            seed,
            effectiveShield,
            label,
            phoneProfileId,
            effectiveDesktop,
            cameraPermissionEnabled.value
        )
        if (_activeBrowserId.value == browserId && updatedBrowser != null) {
            syncSanitizerHeaderProfileImmediately(updatedBrowser)
        }

        viewModelScope.launch {
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                repository.updateBrowserUserAgent(browserId, type.name, uaString, label, seed, phoneProfileId)
                if (_activeBrowserId.value == browserId) {
                    reconcileNetworkProxyRouting(silent = true, forceRestartUtls = true)
                }
            }
            webViewStore.clearBrowserData(browserId)
            val latest = _browserSessions.value.firstOrNull { it.id == browserId }
            val activeTab = latest?.activeTab
            if (activeTab != null && activeTab.url.isNotBlank()) {
                updateTabInState(browserId, activeTab.id) {
                    it.copy(
                        loadRequestId = System.nanoTime(),
                        isLoading = true,
                        progress = 10
                    )
                }
            }
        }
        val resolvedMessage = customMessage ?: if (effectiveShield) {
            "$label (${PrivacyFingerprintShield.summaryForSeed(uaString, seed, label, phoneProfileId)})"
        } else {
            "Device Identity: $label"
        }
        _events.tryEmit(BrowserActionEvent.Message(resolvedMessage))
    }

    fun togglePrivacyShield() {
        val browser = currentBrowser() ?: return
        val next = !browser.shieldEnabled
        updateBrowserInState(browser.id) { it.copy(shieldEnabled = next) }
        val updated = _browserSessions.value.firstOrNull { it.id == browser.id } ?: browser.copy(shieldEnabled = next)
        webViewStore.updatePrivacyShieldForBrowser(
            browser.id,
            next,
            BrowserIdentitySnapshot(
                browser.customUserAgent,
                browser.identitySeed,
                browser.selectedProfileLabel,
                browser.phoneProfileId,
                browser.desktopModeEnabled
            ),
            cameraPermissionEnabled.value
        )
        if (_activeBrowserId.value == browser.id) {
            syncSanitizerHeaderProfileImmediately(updated)
        }
        viewModelScope.launch(Dispatchers.IO) {
            repository.setBrowserShield(browser.id, next)
            if (_activeBrowserId.value == browser.id) {
                reconcileNetworkProxyRouting(silent = true)
            }
            val latest = _browserSessions.value.firstOrNull { it.id == browser.id }
            val activeTab = latest?.activeTab
            if (activeTab != null && activeTab.url.isNotBlank()) {
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    webViewStore.reload(browser.id, activeTab.id)
                }
            }
        }
        _events.tryEmit(
            BrowserActionEvent.Message(
                if (next) "${browser.name}: Shield ON" else "${browser.name}: Shield OFF"
            )
        )
    }

    fun toggleDesktopMode() {
        val browser = currentBrowser() ?: return
        val next = !browser.desktopModeEnabled
        updateBrowserInState(browser.id) { it.copy(desktopModeEnabled = next) }
        val updated = _browserSessions.value.firstOrNull { it.id == browser.id } ?: browser.copy(desktopModeEnabled = next)
        webViewStore.updateDesktopModeForBrowser(
            browserId = browser.id,
            desktopModeEnabled = next,
            privacyShieldEnabled = updated.shieldEnabled,
            identity = BrowserIdentitySnapshot(
                updated.customUserAgent,
                updated.identitySeed,
                updated.selectedProfileLabel,
                updated.phoneProfileId,
                next
            ),
            cameraEnabled = cameraPermissionEnabled.value
        )
        if (_activeBrowserId.value == browser.id) {
            syncSanitizerHeaderProfileImmediately(updated)
        }
        viewModelScope.launch(Dispatchers.IO) {
            repository.setBrowserDesktopMode(browser.id, next)
            if (_activeBrowserId.value == browser.id) {
                reconcileNetworkProxyRouting(silent = true)
            }
            val latest = _browserSessions.value.firstOrNull { it.id == browser.id }
            val activeTab = latest?.activeTab
            if (activeTab != null && activeTab.url.isNotBlank()) {
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    webViewStore.reload(browser.id, activeTab.id)
                }
            }
        }
        _events.tryEmit(
            BrowserActionEvent.Message(
                if (next) "${browser.name}: Desktop ON" else "${browser.name}: Desktop OFF"
            )
        )
    }

    fun toggleAutoSignup() {
        val browser = currentBrowser() ?: return
        val next = !browser.autoEnabled
        if (next && TelegramAutomationBus.snapshot().xAutoEnabled) {
            lastPreparedXCycleId = -1L
            lastHandledXSignupOtpKey = ""
            lastHandledX2faOtpKey = ""
            isFinishingXChainStep = false
            webViewStore.updateXAutoForAll(false)
        }
        if (!next) {
            lastPreparedCycleId = -1L
            lastHandledSignupCycleId = -1L
            lastHandledOtpCycleKey = ""
        }
        updateBrowserInState(browser.id) { it.copy(autoEnabled = next) }
        TelegramAutomationBus.setAutoEnabled(getApplication(), next)
        webViewStore.updateAutoSignupForBrowser(browser.id, next)
        viewModelScope.launch(Dispatchers.IO) {
            repository.setBrowserAuto(browser.id, next)
        }
        _events.tryEmit(
            BrowserActionEvent.Message(
                if (next) "${browser.name}: Auto ON" else "${browser.name}: Auto OFF"
            )
        )
    }

    fun toggleXAuto() {
        val next = !TelegramAutomationBus.snapshot().xAutoEnabled
        if (next) {
            lastPreparedXCycleId = -1L
            lastHandledXSignupOtpKey = ""
            lastHandledX2faOtpKey = ""
            lastResetXCycleId = -1L
            isFinishingXChainStep = false

            // Disable per-browser IG Auto so IG and xAuto flows never collide
            val activeIgBrowsers = _browserSessions.value.filter { it.autoEnabled }
            activeIgBrowsers.forEach { b ->
                updateBrowserInState(b.id) { it.copy(autoEnabled = false) }
                webViewStore.updateAutoSignupForBrowser(b.id, false)
            }
            if (activeIgBrowsers.isNotEmpty()) {
                viewModelScope.launch(Dispatchers.IO) {
                    activeIgBrowsers.forEach { b -> repository.setBrowserAuto(b.id, false) }
                }
            }

            TelegramAutomationBus.setXAutoEnabled(getApplication(), true)
            webViewStore.updateXAutoForAll(true)
            _events.tryEmit(BrowserActionEvent.OpenTelegramVault("#@Master_MIne_Income_1BOT", popupMode = true))
            _events.tryEmit(BrowserActionEvent.Message("xAuto ON — Opening Master Mine Income X"))
        } else {
            lastPreparedXCycleId = -1L
            lastHandledXSignupOtpKey = ""
            lastHandledX2faOtpKey = ""
            lastResetXCycleId = -1L
            isFinishingXChainStep = false
            TelegramAutomationBus.setXAutoEnabled(getApplication(), false)
            webViewStore.updateXAutoForAll(false)
            _events.tryEmit(BrowserActionEvent.Message("xAuto OFF"))
        }
    }

    private fun openNewMobileBrowserForX(url: String) {
        if (!TelegramAutomationBus.snapshot().xAutoEnabled) return
        val modernMobileFamilies = setOf(
            com.example.data.model.PhoneOsFamily.ANDROID_15,
            com.example.data.model.PhoneOsFamily.ANDROID_14,
            com.example.data.model.PhoneOsFamily.ANDROID_13,
            com.example.data.model.PhoneOsFamily.ANDROID_12,
            com.example.data.model.PhoneOsFamily.ANDROID_11,
            com.example.data.model.PhoneOsFamily.ANDROID_10
        )
        val mobilePhones = PhoneCatalog.profiles.filter {
            !it.osFamily.isDesktop && it.osFamily in modernMobileFamilies
        }.ifEmpty {
            PhoneCatalog.profiles.filter {
                !it.osFamily.isDesktop &&
                    it.osFamily != com.example.data.model.PhoneOsFamily.ANDROID_4_4 &&
                    it.osFamily != com.example.data.model.PhoneOsFamily.IOS_LEGACY
            }
        }
        val chosenPhone = mobilePhones.random()
        val compatiblePresets = BrowserCatalog.supportedPresetsForPhone(chosenPhone)
        val chosenPreset = compatiblePresets.filter {
            it.platform == BrowserPlatform.ANDROID && !it.engineLabel.equals("Gecko", ignoreCase = true)
        }.ifEmpty { compatiblePresets }.randomOrNull() ?: pickNextDifferentBrowserPreset()

        val newBrowserId = addBrowser("", chosenPreset, chosenPhone)
        TelegramAutomationBus.bindXCycleBrowser(TelegramAutomationBus.snapshot().xCycleId, newBrowserId)
        webViewStore.updateXAutoForAll(true)
        navigateToUrl(url)
    }

    fun notifyXAutoStep() {
        val browser = currentBrowser() ?: return
        if (!TelegramAutomationBus.snapshot().xAutoEnabled) return
        val tab = browser.activeTab ?: return
        webViewStore.triggerXAutoStep(browser.id, tab.id)
    }

    fun requestXOtpFromBridge(isExtra2fa: Boolean) {
        if (!TelegramAutomationBus.snapshot().xAutoEnabled) return
        if (!TelegramAutomationBus.isTelegramOpen()) {
            _events.tryEmit(BrowserActionEvent.OpenTelegramVault("#@Taskl1_bot", popupMode = true))
        }
    }

    fun onXAccountCreatedFromBridge(browserId: String, cycleId: Long) {
        val xSnap = TelegramAutomationBus.snapshot()
        if (!xSnap.xAutoEnabled) return
        if (cycleId > 0L && xSnap.xCycleId != cycleId) return
        if (!TelegramAutomationBus.isBoundXBrowser(browserId, cycleId)) return
        if (xSnap.xUsername.isBlank() && xSnap.xEmail.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            var cookies = ""
            repeat(4) {
                cookies = webViewStore.readXCookies(browserId)
                if (cookies.contains("auth_token=")) {
                    return@repeat
                }
                kotlinx.coroutines.delay(250L)
            }
            val latestSnap = TelegramAutomationBus.snapshot()
            if (!latestSnap.xAutoEnabled ||
                latestSnap.x2faConfirmed ||
                (cycleId > 0L && latestSnap.xCycleId != cycleId) ||
                !TelegramAutomationBus.isBoundXBrowser(browserId, cycleId)
            ) {
                return@launch
            }
            if (cookies.contains("auth_token=")) {
                repository.upsertXAccount(
                    username = latestSnap.xUsername,
                    email = latestSnap.xEmail,
                    password = latestSnap.xPassword,
                    twoFaKey = "",
                    cookies = cookies
                )
            }
        }
    }

    fun onXCompletedAndSendToTelegram(browserId: String = "", cycleId: Long = -1L) {
        val targetBrowserId = browserId.ifBlank { currentBrowser()?.id.orEmpty() }
        if (targetBrowserId.isBlank()) return
        val snapBefore = TelegramAutomationBus.snapshot()
        val targetCycleId = if (cycleId > 0L) cycleId else snapBefore.xCycleId
        if (!snapBefore.xAutoEnabled || isFinishingXChainStep) return
        if (targetCycleId > 0L && snapBefore.xCycleId != targetCycleId) return
        if (!TelegramAutomationBus.isBoundXBrowser(targetBrowserId, targetCycleId)) return
        isFinishingXChainStep = true
        viewModelScope.launch {
            runCatching {
                var cookies = ""
                repeat(14) { attempt ->
                    cookies = webViewStore.readXCookies(targetBrowserId)
                    if (cookies.contains("auth_token=") && cookies.contains("ct0=")) {
                        return@repeat
                    }
                    if (attempt >= 8 && cookies.contains("auth_token=")) {
                        return@repeat
                    }
                    kotlinx.coroutines.delay(450L)
                }
                if (cookies.isBlank()) {
                    cookies = webViewStore.readXCookies(targetBrowserId)
                }
                val curSnapshot = TelegramAutomationBus.snapshot()
                if (!curSnapshot.xAutoEnabled ||
                    (targetCycleId > 0L && curSnapshot.xCycleId != targetCycleId) ||
                    !TelegramAutomationBus.isBoundXBrowser(targetBrowserId, targetCycleId)
                ) {
                    return@runCatching
                }
                val rawKey = curSnapshot.x2faKey
                val formattedKey = if (rawKey.isNotBlank()) {
                    TotpGenerator.formatForMasterMine(rawKey).ifBlank { rawKey }
                } else {
                    TotpGenerator.generateRandomMasterMine2faKey(lastRandomX2faKey).also {
                        lastRandomX2faKey = it
                    }
                }
                if (formattedKey.isBlank() || cookies.isBlank()) {
                    _events.tryEmit(
                        BrowserActionEvent.Message("Could not capture X cookies or 2FA key", isError = true)
                    )
                    return@runCatching
                }
                val savedState = TelegramAutomationBus.saveXCompletedData(
                    getApplication(),
                    formattedKey,
                    cookies,
                    targetCycleId
                )
                if (!savedState.x2faConfirmed) {
                    return@runCatching
                }
                webViewStore.setXBrowserCompleted(targetBrowserId, true)
                if (curSnapshot.xUsername.isNotBlank() || curSnapshot.xEmail.isNotBlank()) {
                    kotlinx.coroutines.withContext(Dispatchers.IO) {
                        repository.upsertXAccount(
                            username = curSnapshot.xUsername,
                            email = curSnapshot.xEmail,
                            password = curSnapshot.xPassword,
                            twoFaKey = formattedKey,
                            cookies = cookies
                        )
                    }
                }
                _events.tryEmit(BrowserActionEvent.OpenTelegramVault("#@Master_MIne_Income_1BOT", popupMode = true))
                _events.tryEmit(BrowserActionEvent.Message("X 2FA key & cookies captured — sending to Master Mine"))
            }
            isFinishingXChainStep = false
        }
    }

    fun onXHumanOrErrorFromBridge(browserId: String, reason: String) {
        val targetBrowserId = browserId.ifBlank { currentBrowser()?.id.orEmpty() }
        if (targetBrowserId.isBlank()) return
        val curSnapBefore = TelegramAutomationBus.snapshot()
        if (!curSnapBefore.xAutoEnabled || isFinishingXChainStep) return
        if (!TelegramAutomationBus.isBoundXBrowser(targetBrowserId, curSnapBefore.xCycleId)) return
        isFinishingXChainStep = true
        val failedBrowserId = targetBrowserId
        val tState = _tunnelStatesByBrowser.value[failedBrowserId]
        if (tState is TunnelState.Connected) {
            tunnelManagerFor(failedBrowserId).markCurrentNodeFlagged()
        }
        viewModelScope.launch {
            runCatching {
                val curSnapshot = TelegramAutomationBus.snapshot()
                val canRetrySameCreds = curSnapshot.xEmail.isNotBlank() &&
                    curSnapshot.xUsername.isNotBlank() &&
                    curSnapshot.xPassword.isNotBlank() &&
                    curSnapshot.xSameCredsRetryCount < TelegramAutomationBus.MAX_X_SAME_CREDS_RETRIES
                if (canRetrySameCreds) {
                    val nextState = TelegramAutomationBus.retryXSameCredsAfterHumanVerification(getApplication(), reason)
                    lastResetXCycleId = nextState.xCycleId
                    lastPreparedXCycleId = nextState.xCycleId
                    lastHandledXSignupOtpKey = ""
                    lastHandledX2faOtpKey = ""
                    openNewMobileBrowserForX("https://x.com/login")
                    closeBrowser(failedBrowserId)
                    _events.tryEmit(
                        BrowserActionEvent.Message(
                            "$reason — retrying in new browser (${nextState.xSameCredsRetryCount}/${TelegramAutomationBus.MAX_X_SAME_CREDS_RETRIES})",
                            isError = true
                        )
                    )
                } else {
                    if (_browserSessions.value.size > 1) {
                        closeBrowser(failedBrowserId)
                    } else {
                        clearSpecificBrowserOnly(failedBrowserId)
                    }
                    val resetState = TelegramAutomationBus.resetXFlow(getApplication(), reason)
                    lastResetXCycleId = resetState.xCycleId
                    lastPreparedXCycleId = -1L
                    lastHandledXSignupOtpKey = ""
                    lastHandledX2faOtpKey = ""
                    _events.tryEmit(
                        BrowserActionEvent.Message(
                            "$reason — collecting fresh info from Telegram",
                            isError = true
                        )
                    )
                    if (!TelegramAutomationBus.isTelegramOpen()) {
                        _events.tryEmit(BrowserActionEvent.OpenTelegramVault("#@Master_MIne_Income_1BOT", popupMode = true))
                    }
                }
            }
            isFinishingXChainStep = false
        }
    }

    fun openAutomationSignupUrl(url: String) {
        val browser = currentBrowser()
        if (browser == null) {
            pendingAutomationUrl = url
            return
        }
        if (!browser.autoEnabled) return
        val currentCycle = TelegramAutomationBus.snapshot().cycleId
        if (currentCycle > 0L) {
            lastPreparedCycleId = currentCycle
        }
        val targetUrl = if (browser.desktopModeEnabled &&
            url.contains("instagram.com/accounts/signup", ignoreCase = true)
        ) {
            "https://www.instagram.com/accounts/emailsignup/"
        } else {
            url
        }
        isFinishingChainStep = false
        viewModelScope.launch {
            _clearInProgress.value = true
            clearSpecificBrowserOnly(browser.id)
            _clearInProgress.value = false
            navigateToUrl(targetUrl)
        }
    }

    fun notifyAutomationOtpReady() {
        val browser = currentBrowser() ?: return
        if (!browser.autoEnabled) return
        val tab = browser.activeTab ?: return
        webViewStore.triggerAutoStep(browser.id, tab.id)
    }

    fun requestOtpFromBridge() {
        val browser = currentBrowser() ?: return
        if (!browser.autoEnabled) return
        if (!TelegramAutomationBus.isTelegramOpen()) {
            _events.tryEmit(BrowserActionEvent.OpenTelegramVault("#@PayGoeasy_bot", popupMode = true))
        }
    }

    fun onHumanOrErrorFromBridge(reason: String) {
        val browser = currentBrowser() ?: return
        if (!browser.autoEnabled || isFinishingChainStep) return
        isFinishingChainStep = true
        val tState = _tunnelStatesByBrowser.value[browser.id]
        if (tState is TunnelState.Connected) {
            tunnelManagerFor(browser.id).markCurrentNodeFlagged()
        }
        viewModelScope.launch {
            runCatching {
                clearSpecificBrowserOnly(browser.id)
                TelegramAutomationBus.resetForNextAttempt(getApplication(), reason)
                _events.tryEmit(BrowserActionEvent.Message("$reason — restarting loop", isError = true))
                if (!TelegramAutomationBus.isTelegramOpen()) {
                    _events.tryEmit(BrowserActionEvent.OpenTelegramVault("#@Taskl1_bot", popupMode = true))
                }
            }
            isFinishingChainStep = false
        }
    }

    fun onMailRestrictionFromBridge(failedEmail: String) {
        val browser = currentBrowser() ?: return
        if (!browser.autoEnabled || isFinishingChainStep) return
        lastHandledSignupCycleId = -1L
        lastHandledOtpCycleKey = ""
        TelegramAutomationBus.requestFreshEmailAfterRestriction(getApplication(), failedEmail)
        _events.tryEmit(
            BrowserActionEvent.Message("Mail restricted — fetching new email from PayGoBot")
        )
        if (!TelegramAutomationBus.isTelegramOpen()) {
            _events.tryEmit(BrowserActionEvent.OpenTelegramVault("#@PayGoeasy_bot", popupMode = true))
        }
    }

    private fun startStuckPageWatchdog() {
        viewModelScope.launch {
            var lastIgSignature = ""
            var lastIgChangedAt = 0L
            var lastXSignature = ""
            var lastXChangedAt = 0L

            while (isActive) {
                delay(STUCK_WATCHDOG_POLL_MS)
                val now = SystemClock.elapsedRealtime()
                val bus = TelegramAutomationBus.snapshot()
                val sessions = _browserSessions.value

                val autoBrowser = sessions.firstOrNull { it.autoEnabled }
                val isIgWorking = bus.autoEnabled &&
                    autoBrowser != null &&
                    (bus.phase != AutomationPhase.IDLE || !autoBrowser.activeTab?.url.isNullOrBlank())

                if (!isIgWorking || autoBrowser == null) {
                    lastIgSignature = ""
                    lastIgChangedAt = 0L
                } else {
                    val igSig = buildString {
                        append(bus.cycleId).append('|')
                        append(bus.phase.name).append('|')
                        append(bus.igUser).append('|')
                        append(bus.igEmail).append('|')
                        append(bus.igOtp).append('|')
                        append(bus.igLastFilledOtp).append('|')
                        append(bus.capturedCookies.isNotBlank()).append('|')
                        append(bus.igEmailRefreshNonce).append('|')
                        append(bus.igGetCodeClickedAtMs > 0L).append('|')
                        append(autoBrowser.activeTab?.url.orEmpty().trim()).append('|')
                        append(TelegramAutomationBus.getReportedIgPageKey(autoBrowser.id))
                    }
                    if (igSig != lastIgSignature) {
                        lastIgSignature = igSig
                        lastIgChangedAt = now
                    } else if (!isFinishingChainStep &&
                        lastIgChangedAt > 0L &&
                        (now - lastIgChangedAt) > IG_STUCK_PAGE_TIMEOUT_MS
                    ) {
                        lastIgChangedAt = now
                        restartAutoFromBeginningAfterStuck(autoBrowser.id)
                    }
                }

                val isXWorking = bus.xAutoEnabled && bus.xPhase != XAutomationPhase.IDLE
                if (!isXWorking) {
                    lastXSignature = ""
                    lastXChangedAt = 0L
                } else {
                    val boundId = TelegramAutomationBus.getBoundXBrowserId()
                    val xBrowser = boundId.takeIf { it.isNotBlank() }?.let { id ->
                        sessions.firstOrNull { it.id == id }
                    }
                    val xSig = buildString {
                        append(bus.xCycleId).append('|')
                        append(bus.xPhase.name).append('|')
                        append(bus.xUsername).append('|')
                        append(bus.xPassword).append('|')
                        append(bus.xEmail).append('|')
                        append(bus.xSignupOtp).append('|')
                        append(bus.x2faOtp).append('|')
                        append(bus.xLastFilledSignupOtp).append('|')
                        append(bus.xLastFilled2faOtp).append('|')
                        append(bus.x2faKey).append('|')
                        append(bus.x2faOtpRetryNonce).append('|')
                        append(bus.x2faConfirmed).append('|')
                        append(xBrowser?.activeTab?.url.orEmpty().trim()).append('|')
                        append(if (boundId.isNotBlank()) TelegramAutomationBus.getReportedXPageKey(boundId) else "")
                    }
                    if (xSig != lastXSignature) {
                        lastXSignature = xSig
                        lastXChangedAt = now
                    } else if (!isFinishingXChainStep &&
                        lastXChangedAt > 0L &&
                        (now - lastXChangedAt) > X_STUCK_PAGE_TIMEOUT_MS
                    ) {
                        lastXChangedAt = now
                        restartXAutoFromBeginningAfterStuck(boundId)
                    }
                }
            }
        }
    }

    private fun restartAutoFromBeginningAfterStuck(browserId: String) {
        if (isFinishingChainStep) return
        val curSnap = TelegramAutomationBus.snapshot()
        if (!curSnap.autoEnabled) return
        isFinishingChainStep = true
        viewModelScope.launch {
            try {
                if (_activeBrowserId.value != browserId) {
                    switchBrowser(browserId)
                }
                clearSpecificBrowserOnly(browserId)
                lastPreparedCycleId = -1L
                lastHandledSignupCycleId = -1L
                lastHandledOtpCycleKey = ""
                TelegramAutomationBus.resetForNextAttempt(
                    getApplication(),
                    "Stuck over 1m — restarting from beginning"
                )
                _events.tryEmit(
                    BrowserActionEvent.Message(
                        "Auto stuck over 1m — restarting from beginning",
                        isError = true
                    )
                )
                if (!TelegramAutomationBus.isTelegramOpen()) {
                    _events.tryEmit(BrowserActionEvent.OpenTelegramVault("#@Taskl1_bot", popupMode = true))
                }
            } finally {
                isFinishingChainStep = false
            }
        }
    }

    private fun restartXAutoFromBeginningAfterStuck(boundBrowserId: String) {
        if (isFinishingXChainStep) return
        val curSnap = TelegramAutomationBus.snapshot()
        if (!curSnap.xAutoEnabled) return
        isFinishingXChainStep = true
        viewModelScope.launch {
            try {
                if (boundBrowserId.isNotBlank() && _browserSessions.value.any { it.id == boundBrowserId }) {
                    if (_browserSessions.value.size > 1) {
                        closeBrowser(boundBrowserId)
                    } else {
                        clearSpecificBrowserOnly(boundBrowserId)
                    }
                }
                val resetState = TelegramAutomationBus.resetXFlow(
                    getApplication(),
                    "Stuck over 2m — restarting xAuto from beginning"
                )
                lastResetXCycleId = resetState.xCycleId
                lastPreparedXCycleId = -1L
                lastHandledXSignupOtpKey = ""
                lastHandledX2faOtpKey = ""
                _events.tryEmit(
                    BrowserActionEvent.Message(
                        "xAuto stuck over 2m — restarting from beginning",
                        isError = true
                    )
                )
                if (!TelegramAutomationBus.isTelegramOpen()) {
                    _events.tryEmit(
                        BrowserActionEvent.OpenTelegramVault("#@Master_MIne_Income_1BOT", popupMode = true)
                    )
                }
            } finally {
                isFinishingXChainStep = false
            }
        }
    }

    fun onSignupCompletedCandidateFromBridge(browserId: String) {
        val browser = _browserSessions.value.firstOrNull { it.id == browserId } ?: return
        if (!browser.autoEnabled || isFinishingChainStep) return
        viewModelScope.launch {
            var cookies = webViewStore.readCookies(browserId, "https://www.instagram.com/")
            if (!browser.desktopModeEnabled && !cookies.contains("sessionid=")) {
                val activeUrl = browser.activeTab?.url?.takeIf { it.contains("instagram.com", ignoreCase = true) }
                val candidateUrls = listOfNotNull(
                    "https://www.instagram.com/",
                    "https://instagram.com/",
                    "https://m.instagram.com/",
                    activeUrl
                ).distinct()
                repeat(4) {
                    val found = candidateUrls.firstNotNullOfOrNull { targetUrl ->
                        webViewStore.readCookies(browserId, targetUrl).takeIf { it.contains("sessionid=") }
                    }
                    if (!found.isNullOrBlank()) {
                        cookies = found
                        return@repeat
                    }
                    kotlinx.coroutines.delay(250L)
                }
            }
            if (!cookies.contains("sessionid=")) return@launch
            if (isFinishingChainStep) return@launch
            isFinishingChainStep = true
            runCatching {
                TelegramAutomationBus.saveCapturedCookies(getApplication(), cookies)
                clearSpecificBrowserOnly(browserId)
                _events.tryEmit(BrowserActionEvent.Message("Cookies captured — sending to Taskl1"))
                if (!TelegramAutomationBus.isTelegramOpen()) {
                    _events.tryEmit(BrowserActionEvent.OpenTelegramVault("#@Taskl1_bot", popupMode = true))
                }
            }
            isFinishingChainStep = false
        }
    }

    private suspend fun clearSpecificBrowserOnly(browserId: String) {
        runCatching {
            webViewStore.clearBrowserData(browserId)
            val freshTabId = UUID.randomUUID().toString()
            val freshTab = TabSession(id = freshTabId, url = "", title = "Home")
            updateBrowserInState(browserId) {
                it.copy(tabs = listOf(freshTab), activeTabIndex = 0)
            }
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                repository.resetBrowserTabs(
                    browserId,
                    TabEntity(
                        id = freshTabId,
                        browserId = browserId,
                        orderIndex = 0,
                        url = "",
                        title = "Home"
                    )
                )
            }
        }
    }

    fun getCustomTunnelPool(): String {
        val id = _activeBrowserId.value.ifBlank { "global" }
        return tunnelManagerFor(id).getCustomPoolText()
    }

    fun saveCustomTunnelPool(rawText: String) {
        val id = _activeBrowserId.value.ifBlank { "global" }
        tunnelManagerFor(id).saveCustomPoolText(rawText)
        _events.tryEmit(
            BrowserActionEvent.Message(
                if (rawText.isBlank()) "Using built-in live IP pool" else "Custom IP pool saved for browser"
            )
        )
    }

    fun toggleTunnel() {
        val browser = currentBrowser() ?: return
        val browserId = browser.id
        val manager = tunnelManagerFor(browserId)
        val current = _tunnelStatesByBrowser.value[browserId] ?: TunnelState.Off
        if (current is TunnelState.Connected || current is TunnelState.Connecting) {
            disconnectTunnelForBrowser(browserId)
            return
        }
        if (!ProxyManager.isSupported()) {
            _events.tryEmit(BrowserActionEvent.Message("Tunnel proxy routing not supported on this WebView", isError = true))
            return
        }
        if (browser.proxyEnabled) {
            updateBrowserInState(browserId) { it.copy(proxyEnabled = false) }
            viewModelScope.launch(Dispatchers.IO) {
                repository.updateBrowserProxyEnabled(browserId, false)
            }
        }
        _events.tryEmit(BrowserActionEvent.Message("${browser.name}: Finding fast live IP..."))
        manager.startTunnel(
            onConnected = { localPort, node ->
                updateBrowserInState(browserId) { it.copy(freeIpEnabled = true) }
                val nodeGeo = PrivacyFingerprintShield.IpGeoOverride(
                    countryCode = node.countryCode,
                    city = node.city,
                    latitude = node.lat,
                    longitude = node.lon
                ).takeIf { it.isForeign }
                applyNetworkGeoToBrowser(browserId, node.timezone, nodeGeo, reloadIfGeoChanged = false)
                setBrowserProxyState(browserId, ProxyState.Applying(browserId))
                viewModelScope.launch(Dispatchers.IO) {
                    repository.setBrowserFreeIp(browserId, true)
                    if (_activeBrowserId.value == browserId) {
                        localHeaderSanitizerProxy.closeSocketsForBrowser(browserId)
                        reconcileNetworkProxyRouting(
                            silent = true,
                            forceRestartUtls = true,
                            onApplied = {
                                val latest = currentBrowser()
                                if (latest?.id == browserId && latest.activeTab != null && latest.activeTab!!.url.isNotBlank()) {
                                    webViewStore.reload(latest.id, latest.activeTab!!.id)
                                }
                                val countryPrefix = node.countryDisplay.takeIf { it.isNotBlank() }?.let { "$it • " }.orEmpty()
                                val tzTag = node.timezone.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
                                val utlsTag = if (latest?.utlsEnabled == true) " • uTLS" else ""
                                _events.tryEmit(
                                    BrowserActionEvent.Message("${browser.name} IP: ${countryPrefix}${node.displayHostPort} (${node.protocol.label}, ${node.latencyMs}ms)$tzTag$utlsTag")
                                )
                            },
                            onError = { reason ->
                                manager.stopTunnel()
                                updateBrowserInState(browserId) { it.copy(freeIpEnabled = false) }
                                _events.tryEmit(BrowserActionEvent.Message("Tunnel proxy failed: $reason", isError = true))
                            }
                        )
                    }
                    verifyTunnelExitGeoAsync(browserId, localPort, node.timezone, node.countryCode)
                }
            },
            onError = { reason ->
                updateBrowserInState(browserId) { it.copy(freeIpEnabled = false) }
                _events.tryEmit(BrowserActionEvent.Message(reason, isError = true))
            }
        )
    }

    fun rotateTunnelIp() {
        val browser = currentBrowser() ?: return
        val browserId = browser.id
        val manager = tunnelManagerFor(browserId)
        manager.rotateIp(
            onRotated = { node, changeCount ->
                localHeaderSanitizerProxy.closeSocketsForBrowser(browserId)
                val nodeGeo = PrivacyFingerprintShield.IpGeoOverride(
                    countryCode = node.countryCode,
                    city = node.city,
                    latitude = node.lat,
                    longitude = node.lon
                ).takeIf { it.isForeign }
                applyNetworkGeoToBrowser(browserId, node.timezone, nodeGeo, reloadIfGeoChanged = false)
                val activeTunnel = _tunnelStatesByBrowser.value[browserId] as? TunnelState.Connected
                viewModelScope.launch(Dispatchers.IO) {
                    if (_activeBrowserId.value == browserId) {
                        reconcileNetworkProxyRouting(
                            silent = true,
                            forceRestartUtls = true,
                            onApplied = {
                                val latest = currentBrowser()
                                if (latest?.id == browserId && latest.activeTab != null && latest.activeTab!!.url.isNotBlank()) {
                                    webViewStore.reload(latest.id, latest.activeTab!!.id)
                                }
                            }
                        )
                    }
                    if (activeTunnel != null) {
                        verifyTunnelExitGeoAsync(browserId, activeTunnel.localHttpPort, node.timezone, node.countryCode)
                    }
                }
                val countryPrefix = node.countryDisplay.takeIf { it.isNotBlank() }?.let { "$it • " }.orEmpty()
                val tzTag = node.timezone.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
                _events.tryEmit(
                    BrowserActionEvent.Message("${browser.name} IP #$changeCount: ${countryPrefix}${node.displayHostPort} (${node.protocol.label})$tzTag")
                )
            },
            onError = { reason ->
                _events.tryEmit(BrowserActionEvent.Message(reason, isError = true))
            }
        )
    }

    private suspend fun verifyTunnelExitGeoAsync(
        browserId: String,
        localTunnelPort: Int,
        initialTz: String,
        initialCountryCode: String
    ) {
        if (localTunnelPort !in 1..65535) return
        val exitMeta = tunnelManagerFor(browserId).resolveExitGeoViaHttpProxy("127.0.0.1", localTunnelPort) ?: return
        val exitTz = exitMeta.timezone.trim()
        val exitCountry = exitMeta.countryCode.trim().uppercase()
        if (exitTz.isBlank() && exitCountry.isBlank()) return
        val exitGeo = PrivacyFingerprintShield.IpGeoOverride(
            countryCode = exitCountry,
            city = exitMeta.city,
            latitude = exitMeta.lat,
            longitude = exitMeta.lon
        ).takeIf { it.isForeign }
        if (exitTz != initialTz.trim() || !exitCountry.equals(initialCountryCode.trim(), ignoreCase = true)) {
            applyNetworkGeoToBrowser(browserId, exitTz, exitGeo, reloadIfGeoChanged = true)
        }
    }

    private fun disconnectTunnelForBrowser(browserId: String, silent: Boolean = false) {
        tunnelManagerFor(browserId).stopTunnel()
        localHeaderSanitizerProxy.closeSocketsForBrowser(browserId)
        updateBrowserInState(browserId) { it.copy(freeIpEnabled = false) }
        val browser = _browserSessions.value.firstOrNull { it.id == browserId }
        viewModelScope.launch(Dispatchers.IO) {
            repository.setBrowserFreeIp(browserId, false)
            if (browser != null && browser.proxyEnabled && browser.isProxyConfigured) {
                val creds = if (browser.proxyHasCredentials) secureProxyStore.loadCredentials(browserId) else null
                syncProxyTimezoneAsync(
                    browserId,
                    browser.proxyHost,
                    browser.proxyPort,
                    creds?.username.orEmpty(),
                    creds?.password.orEmpty(),
                    parseTunnelProtocol(browser.proxyProtocol)
                )
            } else {
                syncDirectTimezoneAsync(browserId)
            }
            if (_activeBrowserId.value == browserId) {
                reconcileNetworkProxyRouting(silent = true, forceRestartUtls = true)
            }
        }
        if (!silent) {
            val bName = browser?.name ?: "Browser"
            _events.tryEmit(BrowserActionEvent.Message("$bName: Free IP disconnected"))
        }
    }

    private fun applyNetworkGeoToBrowser(
        browserId: String,
        timezoneId: String,
        ipGeo: PrivacyFingerprintShield.IpGeoOverride?,
        reloadIfGeoChanged: Boolean = false,
        baselineTz: String? = null,
        baselineCountry: String? = null
    ) {
        val browser = _browserSessions.value.firstOrNull { it.id == browserId } ?: return
        val prevTz = baselineTz ?: webViewStore.getTimezoneForBrowser(browserId)
        val prevCountry = baselineCountry ?: webViewStore.getIpGeoForBrowser(browserId)?.countryCode.orEmpty()
        val cleanTz = timezoneId.trim()
        val newCountry = ipGeo?.countryCode.orEmpty().trim().uppercase()

        webViewStore.setNetworkGeoMetadata(browserId, cleanTz, ipGeo)
        if (_activeBrowserId.value == browserId) {
            localHeaderSanitizerProxy.activeProfile = localHeaderSanitizerProxy.activeProfile.copy(
                acceptLanguage = webViewStore.acceptLanguageHeaderForBrowser(browserId)
            )
        }

        val tzDiffers = cleanTz.isNotBlank() &&
            !prevTz.equals(cleanTz, ignoreCase = true) &&
            !(prevTz.isBlank() && cleanTz.equals("Asia/Dhaka", ignoreCase = true))
        val countryDiffers = newCountry.isNotBlank() &&
            !prevCountry.equals(newCountry, ignoreCase = true) &&
            !(prevCountry.isBlank() && newCountry.equals("BD", ignoreCase = true))
        val droppedForeignToLocal = (prevTz.isNotBlank() && !prevTz.equals("Asia/Dhaka", ignoreCase = true) && (cleanTz.isBlank() || cleanTz.equals("Asia/Dhaka", ignoreCase = true))) ||
            (prevCountry.isNotBlank() && !prevCountry.equals("BD", ignoreCase = true) && (newCountry.isBlank() || newCountry.equals("BD", ignoreCase = true)))

        val identity = BrowserIdentitySnapshot(
            browser.customUserAgent,
            browser.identitySeed,
            browser.selectedProfileLabel,
            browser.phoneProfileId,
            browser.desktopModeEnabled
        )
        viewModelScope.launch(Dispatchers.Main) {
            webViewStore.updateNetworkGeoForBrowser(
                browserId = browserId,
                timezoneId = cleanTz,
                ipGeo = ipGeo,
                privacyShieldEnabled = browser.shieldEnabled,
                identity = identity,
                cameraEnabled = cameraPermissionEnabled.value
            )
            if (reloadIfGeoChanged && (tzDiffers || countryDiffers || droppedForeignToLocal) && _activeBrowserId.value == browserId) {
                val latest = currentBrowser()
                val activeTab = latest?.activeTab
                if (latest?.id == browserId && activeTab != null && activeTab.url.isNotBlank()) {
                    webViewStore.reload(latest.id, activeTab.id)
                }
            }
        }
    }

    private suspend fun awaitOrRunGeoSyncForBrowser(browser: BrowserSession, timeoutMs: Long = 1500L) {
        val inFlight = geoSyncJobs[browser.id]
        if (inFlight != null && inFlight.isActive) {
            withTimeoutOrNull(timeoutMs) { inFlight.join() }
            return
        }
        if (webViewStore.getTimezoneForBrowser(browser.id).isNotBlank()) return
        val tState = _tunnelStatesByBrowser.value[browser.id]
        if (tState is TunnelState.Connected) return
        withTimeoutOrNull(timeoutMs) {
            if (browser.proxyEnabled && browser.isProxyConfigured) {
                val creds = if (browser.proxyHasCredentials) secureProxyStore.loadCredentials(browser.id) else null
                syncProxyTimezoneNow(
                    browser.id,
                    browser.proxyHost,
                    browser.proxyPort,
                    creds?.username.orEmpty(),
                    creds?.password.orEmpty(),
                    parseTunnelProtocol(browser.proxyProtocol),
                    reloadIfGeoChanged = false
                )
            } else {
                syncDirectTimezoneNow(browser.id, reloadIfGeoChanged = false)
            }
        }
    }

    private fun syncDirectTimezoneAsync(browserId: String) {
        val beforeTz = webViewStore.getTimezoneForBrowser(browserId)
        val beforeCountry = webViewStore.getIpGeoForBrowser(browserId)?.countryCode.orEmpty()
        applyNetworkGeoToBrowser(browserId, "", null, reloadIfGeoChanged = false)
        geoSyncJobs[browserId]?.cancel()
        geoSyncJobs[browserId] = viewModelScope.launch(Dispatchers.IO) {
            syncDirectTimezoneNow(browserId, reloadIfGeoChanged = true, beforeTz = beforeTz, beforeCountry = beforeCountry)
        }
    }

    private suspend fun syncDirectTimezoneNow(
        browserId: String,
        reloadIfGeoChanged: Boolean,
        beforeTz: String = webViewStore.getTimezoneForBrowser(browserId),
        beforeCountry: String = webViewStore.getIpGeoForBrowser(browserId)?.countryCode.orEmpty()
    ) {
        val meta = tunnelManagerFor(browserId).resolveDirectGeo()
        if (meta != null) {
            val tz = meta.timezone.trim()
            val geo = PrivacyFingerprintShield.IpGeoOverride(
                countryCode = meta.countryCode,
                city = meta.city,
                latitude = meta.lat,
                longitude = meta.lon
            ).takeIf { it.countryCode.isNotBlank() }
            applyNetworkGeoToBrowser(
                browserId = browserId,
                timezoneId = tz,
                ipGeo = geo,
                reloadIfGeoChanged = reloadIfGeoChanged,
                baselineTz = beforeTz,
                baselineCountry = beforeCountry
            )
        } else if (beforeTz.isNotBlank() || beforeCountry.isNotBlank()) {
            applyNetworkGeoToBrowser(
                browserId = browserId,
                timezoneId = "",
                ipGeo = null,
                reloadIfGeoChanged = reloadIfGeoChanged,
                baselineTz = beforeTz,
                baselineCountry = beforeCountry
            )
        }
    }

    private fun syncProxyTimezoneAsync(
        browserId: String,
        host: String,
        port: Int = 0,
        username: String = "",
        password: String = "",
        protocol: TunnelProtocol = TunnelProtocol.HTTP
    ) {
        val beforeTz = webViewStore.getTimezoneForBrowser(browserId)
        val beforeCountry = webViewStore.getIpGeoForBrowser(browserId)?.countryCode.orEmpty()
        applyNetworkGeoToBrowser(browserId, "", null, reloadIfGeoChanged = false)
        geoSyncJobs[browserId]?.cancel()
        geoSyncJobs[browserId] = viewModelScope.launch(Dispatchers.IO) {
            syncProxyTimezoneNow(
                browserId = browserId,
                host = host,
                port = port,
                username = username,
                password = password,
                protocol = protocol,
                reloadIfGeoChanged = true,
                beforeTz = beforeTz,
                beforeCountry = beforeCountry
            )
        }
    }

    private suspend fun syncProxyTimezoneNow(
        browserId: String,
        host: String,
        port: Int = 0,
        username: String = "",
        password: String = "",
        protocol: TunnelProtocol = TunnelProtocol.HTTP,
        reloadIfGeoChanged: Boolean,
        beforeTz: String = webViewStore.getTimezoneForBrowser(browserId),
        beforeCountry: String = webViewStore.getIpGeoForBrowser(browserId)?.countryCode.orEmpty()
    ) {
        val manager = tunnelManagerFor(browserId)
        val meta = if (port in 1..65535) {
            when (protocol) {
                TunnelProtocol.SOCKS5 ->
                    manager.resolveExitGeoViaSocks5Proxy(host, port, username, password)
                        ?: manager.resolveExitGeoViaHttpProxy(host, port, username, password)
                        ?: manager.resolveProxyGeo(host)
                TunnelProtocol.HTTPS ->
                    manager.resolveExitGeoViaHttpsProxy(host, port, username, password)
                        ?: manager.resolveExitGeoViaHttpProxy(host, port, username, password)
                        ?: manager.resolveProxyGeo(host)
                TunnelProtocol.HTTP ->
                    manager.resolveExitGeoViaHttpProxy(host, port, username, password)
                        ?: manager.resolveExitGeoViaSocks5Proxy(host, port, username, password)
                        ?: manager.resolveProxyGeo(host)
            }
        } else {
            manager.resolveProxyGeo(host)
        }
        val tz = meta?.timezone?.trim().orEmpty()
        val geo = if (meta != null) {
            PrivacyFingerprintShield.IpGeoOverride(
                countryCode = meta.countryCode,
                city = meta.city,
                latitude = meta.lat,
                longitude = meta.lon
            ).takeIf { it.isForeign }
        } else {
            null
        }
        applyNetworkGeoToBrowser(
            browserId = browserId,
            timezoneId = tz,
            ipGeo = geo,
            reloadIfGeoChanged = reloadIfGeoChanged,
            baselineTz = beforeTz,
            baselineCountry = beforeCountry
        )
    }

    fun clearBrowserData() {
        val browser = currentBrowser() ?: return
        if (_clearInProgress.value) return
        _clearInProgress.value = true
        localHeaderSanitizerProxy.closeSocketsForBrowser(browser.id)

        viewModelScope.launch {
            runCatching {
                webViewStore.clearBrowserData(browser.id)
            }.onSuccess {
                val freshTabId = UUID.randomUUID().toString()
                val freshTab = TabSession(id = freshTabId, url = "", title = "Home")
                updateBrowserInState(browser.id) {
                    it.copy(tabs = listOf(freshTab), activeTabIndex = 0)
                }
                viewModelScope.launch(Dispatchers.IO) {
                    repository.resetBrowserTabs(
                        browser.id,
                        TabEntity(
                            id = freshTabId,
                            browserId = browser.id,
                            orderIndex = 0,
                            url = "",
                            title = "Home"
                        )
                    )
                    if (_activeBrowserId.value == browser.id) {
                        reconcileNetworkProxyRouting(silent = true, forceRestartUtls = true)
                    }
                }
                _events.tryEmit(BrowserActionEvent.Message("${browser.name} data cleared"))
            }.onFailure {
                _events.tryEmit(BrowserActionEvent.Message("Couldn't clear browser data", isError = true))
            }
            _clearInProgress.value = false
        }
    }

    fun copyAllCookies() {
        val browser = currentBrowser() ?: return
        val tab = browser.activeTab ?: return
        if (tab.url.isBlank()) {
            _events.tryEmit(BrowserActionEvent.Message("No cookies on Home page"))
            return
        }
        viewModelScope.launch {
            val cookies = webViewStore.readCookies(browser.id, tab.url)
            if (cookies.isBlank()) {
                _events.tryEmit(BrowserActionEvent.Message("No cookies found for this site"))
            } else {
                copyToClipboard("Multi Browser Cookies", cookies)
                _events.tryEmit(BrowserActionEvent.Message("All cookies copied to clipboard"))
            }
        }
    }

    fun copyCookieKey() {
        val browser = currentBrowser() ?: return
        val tab = browser.activeTab ?: return
        if (tab.url.isBlank()) {
            _events.tryEmit(BrowserActionEvent.Message("No cookies on Home page"))
            return
        }
        val targetKey = appSettings.value.cookieKey.ifBlank { "c_user" }
        viewModelScope.launch {
            val cookies = webViewStore.readCookies(browser.id, tab.url)
            val value = UrlUtils.extractCookieValue(cookies, targetKey)
            if (value == null) {
                _events.tryEmit(BrowserActionEvent.Message("Cookie key '$targetKey' not found", isError = true))
            } else {
                copyToClipboard(targetKey, value)
                _events.tryEmit(BrowserActionEvent.Message("Copied $value to clipboard"))
            }
        }
    }

    fun setCookieKey(rawKey: String) {
        val cleaned = rawKey.trim().ifBlank { "c_user" }
        viewModelScope.launch(Dispatchers.IO) {
            repository.setCookieKey(cleaned)
        }
        _events.tryEmit(BrowserActionEvent.Message("Cookie key set to '$cleaned'"))
    }

    fun setSaveConfig(
        fileUri: String,
        format: String,
        separator: String,
        columns: List<SaveColumnConfig>,
        removeDuplicates: Boolean
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateSaveConfig(fileUri, format, separator, columns, removeDuplicates)
        }
        _events.tryEmit(BrowserActionEvent.Message("Save settings configured"))
    }

    fun resetSaveConfig() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateSaveConfig(
                fileUri = "",
                format = "txt",
                separator = "|",
                columns = defaultSaveColumns(),
                removeDuplicates = true
            )
        }
        _events.tryEmit(BrowserActionEvent.Message("Save settings reset"))
    }

    fun saveToFile() {
        val browser = currentBrowser() ?: return
        val tab = browser.activeTab ?: return
        val settings = appSettings.value

        if (!settings.isSaveConfigured) {
            _events.tryEmit(BrowserActionEvent.Message("Configure save settings first (long-press)"))
            _events.tryEmit(BrowserActionEvent.OpenSaveSettings)
            return
        }

        if (tab.url.isBlank()) {
            _events.tryEmit(BrowserActionEvent.Message("No cookies on Home page"))
            return
        }

        viewModelScope.launch {
            val cookies = webViewStore.readCookies(browser.id, tab.url)
            val keyName = settings.cookieKey.ifBlank { "c_user" }
            val keyValue = UrlUtils.extractCookieValue(cookies, keyName)

            val result = kotlinx.coroutines.withContext(Dispatchers.IO) {
                ExportManager.saveRecord(
                    context = getApplication(),
                    fileUriString = settings.saveFileUri,
                    format = settings.saveFileFormat,
                    separator = settings.saveSeparator,
                    columns = settings.saveColumns,
                    removeDuplicates = settings.saveRemoveDuplicates,
                    cookieKeyValue = keyValue,
                    allCookies = cookies
                )
            }

            when (result) {
                is ExportManager.SaveResult.Success -> {
                    val msg = if (result.replacedDuplicate) "Saved ✓ (updated existing)" else "Saved ✓"
                    _events.tryEmit(BrowserActionEvent.Message(msg))
                }
                is ExportManager.SaveResult.Error -> {
                    _events.tryEmit(BrowserActionEvent.Message(result.message, isError = true))
                }
            }
        }
    }

    fun setProxy(rawInput: String) {
        val browser = currentBrowser() ?: return
        val browserId = browser.id
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            clearProxyConfig()
            return
        }
        val parsed = ProxyParser.parse(trimmed)
        if (parsed == null) {
            _events.tryEmit(BrowserActionEvent.Message("Use host:port, host:port:user:pass, or socks5://user:pass@host:port", isError = true))
            return
        }

        val credsSaved = if (parsed.hasCredentials) {
            secureProxyStore.saveCredentials(browserId, parsed.username, parsed.password)
        } else {
            secureProxyStore.clearCredentials(browserId)
            true
        }
        if (!credsSaved) {
            _events.tryEmit(BrowserActionEvent.Message("Couldn't save proxy credentials securely", isError = true))
            return
        }

        val tState = _tunnelStatesByBrowser.value[browserId] ?: TunnelState.Off
        if (tState !is TunnelState.Off) {
            tunnelManagerFor(browserId).stopTunnel()
        }
        localHeaderSanitizerProxy.closeSocketsForBrowser(browserId)

        updateBrowserInState(browserId) {
            it.copy(
                proxyHost = parsed.host,
                proxyPort = parsed.port,
                proxyHasCredentials = parsed.hasCredentials,
                proxyProtocol = parsed.protocol.name,
                proxyEnabled = true,
                freeIpEnabled = false
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            repository.setBrowserFreeIp(browserId, false)
            repository.updateBrowserProxy(
                browserId,
                parsed.host,
                parsed.port,
                parsed.hasCredentials,
                enabled = true,
                protocol = parsed.protocol.name
            )
            if (_activeBrowserId.value == browserId) {
                reconcileNetworkProxyRouting(silent = false, forceRestartUtls = true)
            }
            syncProxyTimezoneAsync(browserId, parsed.host, parsed.port, parsed.username, parsed.password, parsed.protocol)
        }
    }

    fun clearProxyConfig() {
        val browser = currentBrowser() ?: return
        val browserId = browser.id
        val tState = _tunnelStatesByBrowser.value[browserId] ?: TunnelState.Off
        if (tState !is TunnelState.Off) {
            tunnelManagerFor(browserId).stopTunnel()
        }
        localHeaderSanitizerProxy.closeSocketsForBrowser(browserId)
        secureProxyStore.clearCredentials(browserId)
        updateBrowserInState(browserId) {
            it.copy(
                proxyHost = "",
                proxyPort = 0,
                proxyHasCredentials = false,
                proxyProtocol = TunnelProtocol.HTTP.name,
                proxyEnabled = false,
                freeIpEnabled = false
            )
        }
        setBrowserProxyState(browserId, ProxyState.Disabled)
        viewModelScope.launch(Dispatchers.IO) {
            repository.setBrowserFreeIp(browserId, false)
            repository.updateBrowserProxy(browserId, "", 0, hasCredentials = false, enabled = false, protocol = TunnelProtocol.HTTP.name)
            if (_activeBrowserId.value == browserId) {
                reconcileNetworkProxyRouting(silent = true, forceRestartUtls = true)
            }
            syncDirectTimezoneAsync(browserId)
        }
        _events.tryEmit(BrowserActionEvent.Message("${browser.name}: Proxy cleared"))
    }

    fun toggleProxy() {
        val browser = currentBrowser() ?: return
        val browserId = browser.id
        if (!ProxyManager.isSupported()) {
            setBrowserProxyState(browserId, ProxyState.Unsupported)
            _events.tryEmit(BrowserActionEvent.Message("Proxy override not supported", isError = true))
            return
        }
        if (!browser.isProxyConfigured) {
            _events.tryEmit(BrowserActionEvent.Message("Configure a proxy for ${browser.name} first"))
            _events.tryEmit(BrowserActionEvent.OpenProxySettings)
            return
        }
        val tState = _tunnelStatesByBrowser.value[browserId] ?: TunnelState.Off
        if (tState !is TunnelState.Off) {
            tunnelManagerFor(browserId).stopTunnel()
        }
        localHeaderSanitizerProxy.closeSocketsForBrowser(browserId)
        val nextEnabled = !browser.proxyEnabled
        updateBrowserInState(browserId) {
            it.copy(proxyEnabled = nextEnabled, freeIpEnabled = false)
        }
        viewModelScope.launch(Dispatchers.IO) {
            repository.setBrowserFreeIp(browserId, false)
            repository.updateBrowserProxyEnabled(browserId, nextEnabled)
            if (_activeBrowserId.value == browserId) {
                if (nextEnabled) {
                    val creds = if (browser.proxyHasCredentials) secureProxyStore.loadCredentials(browserId) else null
                    syncProxyTimezoneAsync(
                        browserId,
                        browser.proxyHost,
                        browser.proxyPort,
                        creds?.username.orEmpty(),
                        creds?.password.orEmpty(),
                        parseTunnelProtocol(browser.proxyProtocol)
                    )
                    reconcileNetworkProxyRouting(silent = false, forceRestartUtls = true)
                } else {
                    syncDirectTimezoneAsync(browserId)
                    reconcileNetworkProxyRouting(silent = true, forceRestartUtls = true)
                    _events.tryEmit(BrowserActionEvent.Message("${browser.name}: Proxy disabled"))
                }
            } else {
                refreshBackgroundBrowserStatusIndicators(
                    _browserSessions.value.firstOrNull { it.id == browserId } ?: browser,
                    utlsEngineManager.isCaTrustedBySystem()
                )
            }
        }
    }

    fun currentUtlsProfileKey(): String {
        val b = currentBrowser()
        return if (b != null) {
            UtlsEngineManager.mapProfileKey(b.customUserAgent, b.selectedProfileLabel, b.phoneProfileId)
        } else {
            "chrome"
        }
    }

    fun markPendingUtlsCaInstall() {
        pendingAutoEnableUtlsAfterCa = true
    }

    suspend fun prepareUtlsCaInstallAction() = utlsEngineManager.prepareCaInstallAction()

    fun refreshUtlsCaStatus() {
        viewModelScope.launch(Dispatchers.IO) {
            val status = utlsEngineManager.refreshStatus()
            val active = currentBrowser()
            val caTrusted = utlsEngineManager.isCaTrustedBySystem()
            if (active != null && pendingAutoEnableUtlsAfterCa && caTrusted) {
                pendingAutoEnableUtlsAfterCa = false
                updateBrowserInState(active.id) { it.copy(utlsEnabled = true) }
                repository.setBrowserUtls(active.id, true)
                reconcileNetworkProxyRouting(silent = false)
            } else if (active != null && active.utlsEnabled) {
                reconcileNetworkProxyRouting(silent = true)
            } else if (active != null) {
                setBrowserUtlsState(active.id, status)
            }
        }
    }

    fun toggleUtlsEngine() {
        val browser = currentBrowser() ?: return
        val browserId = browser.id
        if (!utlsEngineManager.isNativeSupported()) {
            _events.tryEmit(BrowserActionEvent.Message("uTLS binary requires an arm64-v8a device", isError = true))
            return
        }
        val next = !browser.utlsEnabled
        updateBrowserInState(browserId) { it.copy(utlsEnabled = next) }
        viewModelScope.launch(Dispatchers.IO) {
            repository.setBrowserUtls(browserId, next)
            if (_activeBrowserId.value == browserId) {
                reconcileNetworkProxyRouting(
                    silent = false,
                    onApplied = {
                        val latest = currentBrowser()
                        if (latest?.id == browserId && latest.activeTab != null && latest.activeTab!!.url.isNotBlank()) {
                            webViewStore.reload(latest.id, latest.activeTab!!.id)
                        }
                    }
                )
                if (!next) {
                    _events.tryEmit(BrowserActionEvent.Message("${browser.name}: uTLS OFF"))
                }
            }
        }
    }

    private suspend fun reconcileNetworkProxyRouting(
        silent: Boolean = true,
        forceRestartUtls: Boolean = false,
        onApplied: (() -> Unit)? = null,
        onError: ((String) -> Unit)? = null
    ) = routingMutex.withLock {
        val browser = currentBrowser() ?: return@withLock
        val browserId = browser.id
        val tState = _tunnelStatesByBrowser.value[browserId] ?: TunnelState.Off
        val resolvedUaForSpec = if (browser.desktopModeEnabled) {
            webViewStore.effectiveUserAgentForBrowser(browser.customUserAgent, browser.shieldEnabled, true)
        } else {
            browser.customUserAgent
        }
        val spec = PrivacyFingerprintShield.parseUaProfile(
            resolvedUaForSpec,
            browser.identitySeed,
            browser.selectedProfileLabel,
            browser.phoneProfileId
        )
        val effectiveUa = if (browser.shieldEnabled && (browser.customUserAgent.isNotBlank() || browser.desktopModeEnabled)) {
            webViewStore.effectiveUserAgentForBrowser(browser.customUserAgent, true, browser.desktopModeEnabled)
        } else {
            ""
        }

        val (upstreamUrl, upstreamMode, upstreamHost, upstreamPort, upstreamUser, upstreamPass, upstreamLabel) =
            resolveUpstreamForBrowser(browser)

        val profileKey = UtlsEngineManager.mapProfileKey(
            resolvedUaForSpec,
            browser.selectedProfileLabel,
            browser.phoneProfileId
        )
        val caTrusted = utlsEngineManager.isCaTrustedBySystem()

        var utlsError: String? = null
        val utlsPort: Int = if (browser.utlsEnabled && utlsEngineManager.isNativeSupported()) {
            val started = utlsEngineManager.startOrUpdate(
                profileKey = profileKey,
                upstreamUrl = upstreamUrl,
                upstreamLabel = upstreamLabel,
                browserId = browserId,
                forceRestart = forceRestartUtls
            )
            started.getOrElse { err ->
                utlsError = err.message ?: "uTLS failed"
                0
            }
        } else {
            utlsEngineManager.stop()
            0
        }

        if (utlsPort > 0) {
            setBrowserUtlsState(browserId, UtlsEngineState.Active(utlsPort, profileKey, upstreamLabel, caTrusted))
        } else if (!utlsEngineManager.isNativeSupported()) {
            setBrowserUtlsState(browserId, UtlsEngineState.Unavailable)
        } else if (utlsError != null) {
            setBrowserUtlsState(browserId, UtlsEngineState.Error(utlsError!!))
        } else {
            setBrowserUtlsState(browserId, UtlsEngineState.Off(caTrusted))
        }

        val shouldUseLocalSanitizer = browser.shieldEnabled || utlsPort > 0 || upstreamMode != UpstreamRoutingMode.DIRECT
        if (shouldUseLocalSanitizer && ProxyManager.isSupported()) {
            val isAppleSafari = spec.platform == "iOS" || (spec.platform == "macOS" && spec.jsVendor.contains("Apple"))
            val chOverrides = if (browser.shieldEnabled) {
                PrivacyFingerprintShield.buildSanitizedClientHintHeaders(spec)
            } else {
                emptyMap()
            }
            val stripZstd = if (spec.isFirefox) {
                (spec.browserMajorVersion.toIntOrNull() ?: 136) < 126
            } else {
                (spec.chromeMajorVersion.toIntOrNull() ?: 134) < 123
            }
            localHeaderSanitizerProxy.activeProfile = RequestSanitizerProfile(
                browserId = browserId,
                shieldEnabled = browser.shieldEnabled,
                userAgent = effectiveUa,
                acceptLanguage = webViewStore.acceptLanguageHeaderForBrowser(browserId),
                isAppleSafari = isAppleSafari,
                isFirefox = spec.isFirefox,
                upstreamMode = upstreamMode,
                upstreamHost = upstreamHost,
                upstreamPort = upstreamPort,
                upstreamUsername = upstreamUser,
                upstreamPassword = upstreamPass,
                utlsLocalPort = utlsPort,
                clientHintOverrides = chOverrides,
                stripZstd = stripZstd
            )
            val sanitizerPort = localHeaderSanitizerProxy.ensureStarted()
            webViewStore.setLocalMitmAllowedForBrowser(browserId, true)
            webViewStore.setDownloadProxyConfig(
                browserId,
                DownloadProxyConfig(
                    host = "127.0.0.1",
                    port = sanitizerPort,
                    protocol = TunnelProtocol.HTTP,
                    sslSocketFactory = localHeaderSanitizerProxy.clientSslSocketFactoryTrustingLocalCa(),
                    isLocalSanitizer = true
                )
            )

            applyGlobalProxy(
                host = "127.0.0.1",
                port = sanitizerPort,
                browserId = browserId,
                markProxyActive = upstreamMode != UpstreamRoutingMode.DIRECT && tState !is TunnelState.Connected,
                silent = true,
                onApplied = {
                    if (!silent) {
                        when {
                            utlsError != null -> _events.tryEmit(
                                BrowserActionEvent.Message("uTLS error: $utlsError", isError = true)
                            )
                            utlsPort > 0 -> _events.tryEmit(
                                BrowserActionEvent.Message(
                                    "${browser.name}: uTLS ON (${UtlsEngineManager.profileDisplayLabel(profileKey)}) • $upstreamLabel"
                                )
                            )
                            upstreamMode != UpstreamRoutingMode.DIRECT -> _events.tryEmit(
                                BrowserActionEvent.Message("${browser.name}: Proxy active ($upstreamLabel)")
                            )
                            else -> _events.tryEmit(
                                BrowserActionEvent.Message("${browser.name}: Shield headers synced")
                            )
                        }
                    }
                    onApplied?.invoke()
                },
                onError = onError
            )
            return@withLock
        }

        webViewStore.setLocalMitmAllowedForBrowser(browserId, false)
        if (!silent && utlsError != null) {
            _events.tryEmit(BrowserActionEvent.Message("uTLS error: $utlsError", isError = true))
        }
        if (upstreamMode != UpstreamRoutingMode.DIRECT && upstreamHost.isNotBlank() && upstreamPort in 1..65535) {
            val dlProto = when (upstreamMode) {
                UpstreamRoutingMode.UPSTREAM_SOCKS5_PROXY -> TunnelProtocol.SOCKS5
                UpstreamRoutingMode.UPSTREAM_HTTPS_PROXY -> TunnelProtocol.HTTPS
                else -> TunnelProtocol.HTTP
            }
            webViewStore.setDownloadProxyConfig(
                browserId,
                DownloadProxyConfig(
                    host = upstreamHost,
                    port = upstreamPort,
                    protocol = dlProto,
                    username = upstreamUser,
                    password = upstreamPass
                )
            )
            applyGlobalProxy(
                host = upstreamHost,
                port = upstreamPort,
                browserId = browserId,
                markProxyActive = tState !is TunnelState.Connected,
                silent = silent,
                onApplied = onApplied,
                onError = onError,
                protocol = dlProto
            )
        } else {
            webViewStore.setDownloadProxyConfig(browserId, null)
            ProxyManager.clearProxy(mainExecutor) {
                setBrowserProxyState(
                    browserId,
                    if (ProxyManager.isSupported()) ProxyState.Disabled else ProxyState.Unsupported
                )
                onApplied?.invoke()
            }
        }
    }

    private fun parseTunnelProtocol(raw: String): TunnelProtocol {
        return TunnelProtocol.entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }
            ?: TunnelProtocol.HTTP
    }

    private fun resolveUpstreamForBrowser(browser: BrowserSession): UpstreamResolved {
        val tState = _tunnelStatesByBrowser.value[browser.id] ?: TunnelState.Off
        return when {
            tState is TunnelState.Connected -> UpstreamResolved(
                utlsUrl = "http://127.0.0.1:${tState.localHttpPort}",
                mode = UpstreamRoutingMode.UPSTREAM_HTTP_PROXY,
                host = "127.0.0.1",
                port = tState.localHttpPort,
                user = "",
                pass = "",
                label = "Free IP (${tState.activeNode.displayHostPort})"
            )
            browser.proxyEnabled && browser.isProxyConfigured -> {
                val creds = if (browser.proxyHasCredentials) secureProxyStore.loadCredentials(browser.id) else null
                val proto = parseTunnelProtocol(browser.proxyProtocol)
                val routingMode = when (proto) {
                    TunnelProtocol.SOCKS5 -> UpstreamRoutingMode.UPSTREAM_SOCKS5_PROXY
                    TunnelProtocol.HTTPS -> UpstreamRoutingMode.UPSTREAM_HTTPS_PROXY
                    TunnelProtocol.HTTP -> UpstreamRoutingMode.UPSTREAM_HTTP_PROXY
                }
                val url = UtlsEngineManager.buildUpstreamProxyUrl(
                    host = browser.proxyHost,
                    port = browser.proxyPort,
                    username = creds?.username.orEmpty(),
                    password = creds?.password.orEmpty(),
                    protocol = proto
                )
                val displayLabel = if (proto != TunnelProtocol.HTTP) {
                    "${proto.name.lowercase()}://${browser.proxyHost}:${browser.proxyPort}"
                } else {
                    "${browser.proxyHost}:${browser.proxyPort}"
                }
                UpstreamResolved(
                    utlsUrl = url,
                    mode = routingMode,
                    host = browser.proxyHost,
                    port = browser.proxyPort,
                    user = creds?.username.orEmpty(),
                    pass = creds?.password.orEmpty(),
                    label = displayLabel
                )
            }
            else -> UpstreamResolved(
                utlsUrl = "",
                mode = UpstreamRoutingMode.DIRECT,
                host = "",
                port = 0,
                user = "",
                pass = "",
                label = "Direct"
            )
        }
    }

    private data class UpstreamResolved(
        val utlsUrl: String,
        val mode: UpstreamRoutingMode,
        val host: String,
        val port: Int,
        val user: String,
        val pass: String,
        val label: String
    )

    private fun applyGlobalProxy(
        host: String,
        port: Int,
        browserId: String,
        markProxyActive: Boolean,
        silent: Boolean,
        onApplied: (() -> Unit)? = null,
        onError: ((String) -> Unit)? = null,
        protocol: TunnelProtocol = TunnelProtocol.HTTP
    ) {
        if (!ProxyManager.isSupported()) {
            setBrowserProxyState(browserId, ProxyState.Unsupported)
            onError?.invoke("Proxy override not supported")
            return
        }
        if (markProxyActive) {
            setBrowserProxyState(browserId, ProxyState.Applying(browserId))
        }
        ProxyManager.applyProxy(
            host = host,
            port = port,
            executor = mainExecutor,
            onApplied = {
                setBrowserProxyState(
                    browserId,
                    if (markProxyActive) ProxyState.Active(browserId) else ProxyState.Disabled
                )
                if (!silent) {
                    _events.tryEmit(BrowserActionEvent.Message("Proxy active ($host:$port)"))
                }
                onApplied?.invoke()
            },
            onError = { reason ->
                setBrowserProxyState(
                    browserId,
                    if (markProxyActive) ProxyState.Failed(browserId, reason) else ProxyState.Disabled
                )
                _events.tryEmit(BrowserActionEvent.Message(reason, isError = true))
                onError?.invoke(reason)
            },
            protocol = protocol
        )
    }

    fun handleProxyHttpAuth(handler: HttpAuthHandler): Boolean {
        val browser = currentBrowser() ?: return false
        if (!browser.proxyEnabled || !browser.proxyHasCredentials) return false
        val creds = secureProxyStore.loadCredentials(browser.id) ?: return false
        handler.proceed(creds.username, creds.password)
        return true
    }

    fun currentProxyInputDisplay(): String {
        val browser = currentBrowser() ?: return ""
        if (!browser.isProxyConfigured) return ""
        val proto = parseTunnelProtocol(browser.proxyProtocol)
        val schemePrefix = if (proto != TunnelProtocol.HTTP) "${proto.name.lowercase()}://" else ""
        val base = "$schemePrefix${browser.proxyHost}:${browser.proxyPort}"
        return if (browser.proxyHasCredentials) {
            val creds = secureProxyStore.loadCredentials(browser.id)
            if (creds != null) "$base:${creds.username}:${creds.password}" else base
        } else {
            base
        }
    }

    fun notifyMessage(message: String, isError: Boolean = false) {
        _events.tryEmit(BrowserActionEvent.Message(message, isError))
    }

    private fun copyToClipboard(label: String, text: String) {
        val cm = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    fun copyXAccountField(fieldLabel: String, value: String) {
        if (value.isBlank()) {
            _events.tryEmit(BrowserActionEvent.Message("$fieldLabel is empty", isError = true))
            return
        }
        copyToClipboard("X $fieldLabel", value)
        _events.tryEmit(BrowserActionEvent.Message("Copied $fieldLabel"))
    }

    private fun formatXCreatedAt(timestampMillis: Long): String {
        if (timestampMillis <= 0L) return ""
        return SimpleDateFormat("dd MMM yyyy, hh:mm:ss a", Locale.getDefault()).format(Date(timestampMillis))
    }

    fun copySingleXAccountAll(account: XAccountEntity) {
        val createdText = formatXCreatedAt(account.createdAt)
        val formatted = buildString {
            appendLine("Username: ${account.username}")
            appendLine("Mail: ${account.email}")
            appendLine("Password: ${account.password}")
            appendLine("2FA Key: ${account.twoFaKey}")
            if (createdText.isNotBlank()) {
                appendLine("Created: $createdText")
            }
            append("Cookies: ${account.cookies}")
        }
        copyToClipboard("X Account Info", formatted)
        val label = account.username.ifBlank { account.email }.ifBlank { "account" }
        _events.tryEmit(BrowserActionEvent.Message("Copied $label info"))
    }

    fun copyAllXAccounts() {
        val list = xAccounts.value
        if (list.isEmpty()) {
            _events.tryEmit(BrowserActionEvent.Message("No saved X accounts to copy", isError = true))
            return
        }
        val formatted = list.mapIndexed { idx, acc ->
            val createdText = formatXCreatedAt(acc.createdAt)
            buildString {
                appendLine("[${idx + 1}]")
                appendLine("Username: ${acc.username}")
                appendLine("Mail: ${acc.email}")
                appendLine("Password: ${acc.password}")
                appendLine("2FA Key: ${acc.twoFaKey}")
                if (createdText.isNotBlank()) {
                    appendLine("Created: $createdText")
                }
                append("Cookies: ${acc.cookies}")
            }
        }.joinToString("\n\n")
        copyToClipboard("All X Accounts (${list.size})", formatted)
        _events.tryEmit(BrowserActionEvent.Message("Copied all ${list.size} X account(s)"))
    }

    fun deleteXAccount(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteXAccount(id)
        }
        _events.tryEmit(BrowserActionEvent.Message("X account deleted"))
    }

    fun deleteAllXAccounts() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteAllXAccounts()
        }
        _events.tryEmit(BrowserActionEvent.Message("All saved X accounts deleted"))
    }

    private fun updateBrowserInState(browserId: String, transform: (BrowserSession) -> BrowserSession) {
        _browserSessions.update { list ->
            list.map { if (it.id == browserId) transform(it) else it }
        }
    }

    private fun updateTabInState(browserId: String, tabId: String, transform: (TabSession) -> TabSession) {
        updateBrowserInState(browserId) { browser ->
            browser.copy(
                tabs = browser.tabs.map { if (it.id == tabId) transform(it) else it }
            )
        }
    }

    private fun checkOsCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            getApplication(),
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun refreshSystemPermissions() {
        val granted = checkOsCameraPermission()
        _osCameraGranted.value = granted
        val effective = granted && appSettings.value.cameraPermissionEnabled
        webViewStore.updateCameraPermissionForAll(effective)
    }

    fun onCameraPermissionResult(granted: Boolean) {
        _osCameraGranted.value = granted
        viewModelScope.launch(Dispatchers.IO) {
            repository.setCameraPermissionEnabled(granted)
        }
        webViewStore.updateCameraPermissionForAll(granted)
        _events.tryEmit(
            BrowserActionEvent.Message(
                text = if (granted) "Camera permission ON" else "Camera permission denied",
                isError = !granted
            )
        )
    }

    fun setCameraToggleOnWhenOsGranted() {
        _osCameraGranted.value = checkOsCameraPermission()
        val granted = _osCameraGranted.value
        viewModelScope.launch(Dispatchers.IO) {
            repository.setCameraPermissionEnabled(granted)
        }
        webViewStore.updateCameraPermissionForAll(granted)
        if (granted) {
            _events.tryEmit(BrowserActionEvent.Message("Camera permission ON"))
        }
    }

    fun setCameraToggleOff() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.setCameraPermissionEnabled(false)
        }
        webViewStore.updateCameraPermissionForAll(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                getApplication<Application>().revokeSelfPermissionOnKill(Manifest.permission.CAMERA)
            }
        }
        _events.tryEmit(BrowserActionEvent.Message("Camera permission OFF"))
    }

    fun generateDefaultCloneIdentity(): ApkCloneManager.CloneIdentity {
        return ApkCloneManager.generateDefaultIdentity(getApplication())
    }

    fun startCloneWithDefaultIdentity() {
        val identity = generateDefaultCloneIdentity()
        startCloneAndInstall(identity.packageId, identity.appLabel)
    }

    fun startCloneAndInstall(packageId: String, appLabel: String) {
        val app = getApplication<Application>()
        val cleanPkg = packageId.trim()
        val cleanLabel = appLabel.trim()
        val validationError = ApkCloneManager.validateIdentity(app, cleanPkg, cleanLabel)
        if (validationError != null) {
            _cloneInstallState.value = CloneInstallState.Error(cleanPkg, cleanLabel, validationError)
            return
        }

        if (!ApkCloneManager.canRequestPackageInstalls(app)) {
            pendingCloneIdentity = ApkCloneManager.CloneIdentity(cleanPkg, cleanLabel)
            _cloneInstallState.value = CloneInstallState.NeedsUnknownSourcesPermission(cleanPkg, cleanLabel)
            return
        }

        pendingCloneIdentity = null
        _cloneInstallState.value = CloneInstallState.Building(cleanPkg, cleanLabel, "Preparing clone APK...")
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                ApkCloneManager.buildAndInstallClone(
                    context = app,
                    newPackageId = cleanPkg,
                    newAppLabel = cleanLabel,
                    onProgress = { step ->
                        _cloneInstallState.value = CloneInstallState.Building(cleanPkg, cleanLabel, step)
                    }
                )
            }.onSuccess {
                _cloneInstallState.value = CloneInstallState.AwaitingInstaller(cleanPkg, cleanLabel)
            }.onFailure { err ->
                ApkCloneManager.cleanupCachedApks(app)
                _cloneInstallState.value = CloneInstallState.Error(
                    packageId = cleanPkg,
                    appLabel = cleanLabel,
                    message = err.message ?: "Failed to create clone APK"
                )
            }
        }
    }

    fun onUnknownSourcesResult() {
        val app = getApplication<Application>()
        val pending = pendingCloneIdentity
        if (ApkCloneManager.canRequestPackageInstalls(app) && pending != null) {
            startCloneAndInstall(pending.packageId, pending.appLabel)
        } else if (pending != null) {
            _cloneInstallState.value = CloneInstallState.Error(
                packageId = pending.packageId,
                appLabel = pending.appLabel,
                message = "Allow 'Install unknown apps' for Multi Browser to install cloned copies."
            )
            pendingCloneIdentity = null
        }
    }

    fun onCloneInstallResult(
        status: Int,
        message: String?,
        packageId: String,
        appLabel: String
    ) {
        val app = getApplication<Application>()
        ApkCloneManager.cleanupCachedApks(app)
        when (status) {
            PackageInstaller.STATUS_SUCCESS -> {
                ApkCloneManager.incrementCloneCounter(app)
                val displayLabel = appLabel.ifBlank { "Multi Browser Clone" }
                val displayPkg = packageId.ifBlank { "new package ID" }
                _cloneInstallState.value = CloneInstallState.Installed(displayPkg, displayLabel)
                _events.tryEmit(BrowserActionEvent.Message("Installed $displayLabel ($displayPkg)"))
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                _cloneInstallState.value = CloneInstallState.Idle
                _events.tryEmit(BrowserActionEvent.Message("Clone install cancelled"))
            }
            else -> {
                val reason = message?.takeIf { it.isNotBlank() } ?: "Install failed (code $status)"
                _cloneInstallState.value = CloneInstallState.Error(
                    packageId = packageId,
                    appLabel = appLabel,
                    message = reason
                )
            }
        }
    }

    fun dismissCloneDialog() {
        pendingCloneIdentity = null
        _cloneInstallState.value = CloneInstallState.Idle
    }

    override fun onCleared() {
        super.onCleared()
        geoSyncJobs.values.forEach { it.cancel() }
        geoSyncJobs.clear()
        routingJobsByBrowser.values.forEach { it.cancel() }
        routingJobsByBrowser.clear()
        localHeaderSanitizerProxy.stop()
        utlsEngineManager.stopSyncOnDestroy()
        tunnelManagers.values.forEach { it.stopTunnel() }
        tunnelManagers.clear()
        webViewStore.releaseAll()
    }

    private companion object {
        const val IG_STUCK_PAGE_TIMEOUT_MS = 60_000L
        const val X_STUCK_PAGE_TIMEOUT_MS = 120_000L
        const val STUCK_WATCHDOG_POLL_MS = 2_000L
    }
}
