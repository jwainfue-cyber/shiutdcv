package com.example.ui.components

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.TelegramActivity
import com.example.access.AccessGateState
import com.example.access.LicenseCatalog
import com.example.browser.PrivacyFingerprintShield
import com.example.data.model.BrowserActionEvent
import com.example.data.model.BrowserSession
import com.example.data.model.PinnedLink
import com.example.viewmodel.BrowserViewModel
import com.example.viewmodel.PinnedLinksViewModel
import kotlinx.coroutines.launch

@Composable
fun BlastBrowserScreen(
    browserViewModel: BrowserViewModel,
    pinnedLinksViewModel: PinnedLinksViewModel,
    accessState: AccessGateState.Unlocked,
    onOpenAdminControl: () -> Unit = {},
    onSignOut: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }

    val browserSessions by browserViewModel.browserSessions.collectAsStateWithLifecycle()
    val activeBrowserId by browserViewModel.activeBrowserId.collectAsStateWithLifecycle()
    val appSettings by browserViewModel.appSettings.collectAsStateWithLifecycle()
    val proxyState by browserViewModel.proxyState.collectAsStateWithLifecycle()
    val tunnelState by browserViewModel.tunnelState.collectAsStateWithLifecycle()
    val utlsState by browserViewModel.utlsState.collectAsStateWithLifecycle()
    val clearInProgress by browserViewModel.clearInProgress.collectAsStateWithLifecycle()
    val cameraPermissionEnabled by browserViewModel.cameraPermissionEnabled.collectAsStateWithLifecycle()
    val osCameraGranted by browserViewModel.osCameraGranted.collectAsStateWithLifecycle()
    val xAutoEnabled by browserViewModel.xAutoEnabled.collectAsStateWithLifecycle()
    val xAccounts by browserViewModel.xAccounts.collectAsStateWithLifecycle()
    val cloneInstallState by browserViewModel.cloneInstallState.collectAsStateWithLifecycle()
    val pinnedLinks by pinnedLinksViewModel.pinnedLinks.collectAsStateWithLifecycle()

    val activeBrowser = remember(browserSessions, activeBrowserId) {
        browserSessions.firstOrNull { it.id == activeBrowserId } ?: browserSessions.firstOrNull()
    }
    val activeTab = activeBrowser?.activeTab

    LaunchedEffect(activeBrowserId) {
        if (activeBrowserId.isNotBlank()) {
            pinnedLinksViewModel.setBrowserId(activeBrowserId)
        }
    }

    var showBrowserSelectorSheet by remember { mutableStateOf(false) }
    var browserToClose by remember { mutableStateOf<BrowserSession?>(null) }
    var showClearDataDialog by remember { mutableStateOf(false) }
    var showCookieKeyDialog by remember { mutableStateOf(false) }
    var showProxyDialog by remember { mutableStateOf(false) }
    var showSaveSettingsDialog by remember { mutableStateOf(false) }
    var showUserAgentSheet by remember { mutableStateOf(false) }
    var showPrivacyShieldDialog by remember { mutableStateOf(false) }
    var showTunnelDialog by remember { mutableStateOf(false) }
    var showUtlsDialog by remember { mutableStateOf(false) }
    var showMultiProfileNotice by remember { mutableStateOf(false) }
    var showCameraSettingsDialog by remember { mutableStateOf(false) }
    var showXInfoDialog by remember { mutableStateOf(false) }
    var showLicenseInfoDialog by remember { mutableStateOf(false) }
    var customCloneIdentity by remember { mutableStateOf<com.example.browser.ApkCloneManager.CloneIdentity?>(null) }

    var showPinnedLinkSheet by remember { mutableStateOf(false) }
    var editingPinnedLink by remember { mutableStateOf<PinnedLink?>(null) }

    var pendingPickedSaveUri by remember { mutableStateOf<String?>(null) }
    var pendingFileChooserCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }

    val openExistingDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            pendingPickedSaveUri = uri.toString()
        }
    }

    val createTxtDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            pendingPickedSaveUri = uri.toString()
        }
    }

    val createXlsxDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        )
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            pendingPickedSaveUri = uri.toString()
        }
    }

    val webFileChooserLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        pendingFileChooserCallback?.onReceiveValue(
            if (uris.isEmpty()) null else uris.toTypedArray()
        )
        pendingFileChooserCallback = null
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        browserViewModel.onCameraPermissionResult(granted)
        if (!granted) {
            val activity = context as? Activity
            val canAskAgain = activity != null &&
                ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
            if (!canAskAgain) {
                showCameraSettingsDialog = true
            }
        }
    }

    val unknownSourcesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        browserViewModel.onUnknownSourcesResult()
    }

    fun openAppDetailsSettings() {
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}")
                )
            )
        }
    }

    fun handleToggleCameraPermission() {
        if (cameraPermissionEnabled) {
            browserViewModel.setCameraToggleOff()
        } else {
            val osGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
            if (osGranted) {
                browserViewModel.setCameraToggleOnWhenOsGranted()
            } else {
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
        }
    }

    LaunchedEffect(Unit) {
        browserViewModel.events.collect { event ->
            when (event) {
                is BrowserActionEvent.Message -> {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(event.text)
                }
                BrowserActionEvent.OpenSaveSettings -> {
                    pendingPickedSaveUri = null
                    showSaveSettingsDialog = true
                }
                BrowserActionEvent.OpenProxySettings -> showProxyDialog = true
                BrowserActionEvent.OpenCookieKeyDialog -> showCookieKeyDialog = true
                BrowserActionEvent.OpenUtlsDialog -> showUtlsDialog = true
                BrowserActionEvent.MultiProfileUnavailable -> showMultiProfileNotice = true
                is BrowserActionEvent.OpenTelegramVault -> {
                    context.startActivity(
                        TelegramActivity.createIntent(
                            context = context,
                            targetHash = event.targetHash,
                            popupMode = event.popupMode
                        )
                    )
                }
            }
        }
    }

    BackHandler(enabled = drawerState.isOpen || (activeTab != null && activeTab.url.isNotBlank())) {
        if (drawerState.isOpen) {
            scope.launch { drawerState.close() }
        } else {
            browserViewModel.goBack()
        }
    }

    val licenseBadgeLabel = remember(accessState.isAdmin, accessState.remainingSeconds) {
        if (accessState.isAdmin) "" else formatDurationShort(accessState.remainingSeconds)
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = drawerState.isOpen,
        drawerContent = {
            AboutDrawerSheet(
                onCloseMenu = { scope.launch { drawerState.close() } },
                onOpenPhoneVersions = { showUserAgentSheet = true },
                onOpenUtlsEngine = { showUtlsDialog = true },
                onOpenTelegram = {
                    context.startActivity(TelegramActivity.createIntent(context))
                },
                cameraEnabled = cameraPermissionEnabled,
                onToggleCamera = { handleToggleCameraPermission() },
                onCloneApp = { browserViewModel.startCloneWithDefaultIdentity() },
                signedInEmail = accessState.email,
                isAdmin = accessState.isAdmin,
                licenseSummary = if (accessState.isAdmin) {
                    "Admin Master Access"
                } else {
                    "${LicenseCatalog.durationLabel(accessState.durationDays)} • ${formatDurationShort(accessState.remainingSeconds)} left"
                },
                onOpenAdminControl = onOpenAdminControl,
                onSignOut = onSignOut
            )
        }
    ) {
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 2.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                    ) {
                        BrowserChipRail(
                            browserSessions = browserSessions,
                            activeBrowserId = activeBrowserId,
                            onOpenDrawer = { scope.launch { drawerState.open() } },
                            onBrowserSelected = { browserViewModel.switchBrowser(it) },
                            onBrowserClosed = { browserToClose = it },
                            onAddBrowser = { showBrowserSelectorSheet = true },
                            onLongPressAddBrowser = { showBrowserSelectorSheet = true },
                            isDesktopMode = activeBrowser?.desktopModeEnabled ?: false,
                            onToggleDesktopMode = { browserViewModel.toggleDesktopMode() },
                            onOpenTelegram = {
                                context.startActivity(TelegramActivity.createIntent(context))
                            },
                            isAdmin = accessState.isAdmin,
                            licenseStatusLabel = licenseBadgeLabel,
                            onOpenAdminControl = onOpenAdminControl,
                            onOpenLicenseInfo = { showLicenseInfoDialog = true }
                        )

                        if (activeBrowser != null) {
                            TabChipStrip(
                                tabs = activeBrowser.tabs,
                                activeTabIndex = activeBrowser.activeTabIndex,
                                activeUaLabel = activeBrowser.selectedProfileLabel.ifBlank { activeBrowser.userAgent.shortName },
                                onTabSelected = { browserViewModel.switchTab(it) },
                                onTabClosed = { browserViewModel.closeTab(it) },
                                onAddTab = { browserViewModel.addTab() },
                                onOpenUserAgentPicker = { showUserAgentSheet = true }
                            )
                        }

                        AddressBar(
                            currentUrl = activeTab?.url.orEmpty(),
                            isLoading = activeTab?.isLoading ?: false,
                            progress = activeTab?.progress ?: 0,
                            canGoBack = activeTab?.canGoBack ?: false,
                            canGoForward = activeTab?.canGoForward ?: false,
                            onBack = { browserViewModel.goBack() },
                            onForward = { browserViewModel.goForward() },
                            onNavigate = { browserViewModel.navigateToUrl(it) },
                            onReload = { browserViewModel.reload() },
                            onStop = { browserViewModel.stopLoading() },
                            onHome = { browserViewModel.goHome() }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    }
                }
            },
            bottomBar = {
                BottomActionMenu(
                    proxyState = proxyState,
                    tunnelState = tunnelState,
                    utlsState = utlsState,
                    privacyShieldEnabled = activeBrowser?.shieldEnabled ?: true,
                    autoSignupEnabled = activeBrowser?.autoEnabled ?: false,
                    configuredCookieKey = appSettings.cookieKey,
                    isSaveConfigured = appSettings.isSaveConfigured,
                    clearInProgress = clearInProgress,
                    onToggleTunnel = { browserViewModel.toggleTunnel() },
                    onShowTunnelDialog = { showTunnelDialog = true },
                    onRotateTunnelIp = { browserViewModel.rotateTunnelIp() },
                    onRandomizeDevice = { browserViewModel.randomizeDeviceIdentity() },
                    onClearData = { browserViewModel.clearBrowserData() },
                    onCopyAllCookies = { browserViewModel.copyAllCookies() },
                    onCopyCookieKey = { browserViewModel.copyCookieKey() },
                    onConfigureCookieKey = { showCookieKeyDialog = true },
                    onSaveClick = { browserViewModel.saveToFile() },
                    onConfigureSave = {
                        pendingPickedSaveUri = null
                        showSaveSettingsDialog = true
                    },
                    onToggleProxy = { browserViewModel.toggleProxy() },
                    onConfigureProxy = { showProxyDialog = true },
                    onTogglePrivacyShield = { browserViewModel.togglePrivacyShield() },
                    onShowPrivacyShieldInfo = { showPrivacyShieldDialog = true },
                    onToggleUtls = { browserViewModel.toggleUtlsEngine() },
                    onShowUtlsDialog = { showUtlsDialog = true },
                    onToggleAutoSignup = { browserViewModel.toggleAutoSignup() },
                    xAutoEnabled = xAutoEnabled,
                    onToggleXAuto = { browserViewModel.toggleXAuto() },
                    xAccountCount = xAccounts.size,
                    onOpenXInfo = { showXInfoDialog = true },
                    onOpenUserAgent = { showUserAgentSheet = true },
                    cameraEnabled = cameraPermissionEnabled,
                    onToggleCamera = { handleToggleCameraPermission() },
                    onOpenCameraSettings = { showCameraSettingsDialog = true },
                    onCloneApp = { browserViewModel.startCloneWithDefaultIdentity() },
                    onCustomizeCloneApp = {
                        customCloneIdentity = browserViewModel.generateDefaultCloneIdentity()
                    }
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .imePadding()
            ) {
                if (activeBrowser != null && activeTab != null) {
                    if (activeTab.url.isBlank()) {
                        val activeShield = activeBrowser.shieldEnabled
                        val hardwareSummary = remember(
                            activeBrowser.customUserAgent,
                            activeBrowser.identitySeed,
                            activeBrowser.selectedProfileLabel,
                            activeBrowser.phoneProfileId,
                            activeShield
                        ) {
                            if (activeShield) {
                                PrivacyFingerprintShield.summaryForSeed(
                                    activeBrowser.customUserAgent,
                                    activeBrowser.identitySeed,
                                    activeBrowser.selectedProfileLabel,
                                    activeBrowser.phoneProfileId
                                )
                            } else {
                                "Real hardware exposed (Shield OFF)"
                            }
                        }
                        HomeQuickLaunchGrid(
                            browserName = activeBrowser.name,
                            activeUaLabel = activeBrowser.selectedProfileLabel.ifBlank { activeBrowser.userAgent.displayName },
                            hardwareSummary = hardwareSummary,
                            tunnelState = tunnelState,
                            pinnedLinks = pinnedLinks,
                            onLinkClick = { link -> browserViewModel.navigateToUrl(link.url) },
                            onLinkLongClick = { link ->
                                editingPinnedLink = link
                                showPinnedLinkSheet = true
                            },
                            onAddLink = {
                                editingPinnedLink = null
                                showPinnedLinkSheet = true
                            },
                            onOpenPhoneVersions = { showUserAgentSheet = true },
                            onRandomizeDevice = { browserViewModel.randomizeDeviceIdentity() },
                            onToggleTunnel = { browserViewModel.toggleTunnel() },
                            onRotateTunnelIp = { browserViewModel.rotateTunnelIp() },
                            onShowTunnelDialog = { showTunnelDialog = true },
                            cameraEnabled = cameraPermissionEnabled,
                            onToggleCamera = { handleToggleCameraPermission() },
                            onOpenCameraSettings = { showCameraSettingsDialog = true },
                            onCloneAppClick = { browserViewModel.startCloneWithDefaultIdentity() },
                            onCloneAppCustomize = {
                                customCloneIdentity = browserViewModel.generateDefaultCloneIdentity()
                            }
                        )
                    } else {
                        WebViewHost(
                            browserId = activeBrowser.id,
                            tabId = activeTab.id,
                            url = activeTab.url,
                            loadRequestId = activeTab.loadRequestId,
                            userAgentString = activeBrowser.customUserAgent,
                            identitySeed = activeBrowser.identitySeed,
                            profileLabel = activeBrowser.selectedProfileLabel,
                            phoneProfileId = activeBrowser.phoneProfileId,
                            privacyShieldEnabled = activeBrowser.shieldEnabled,
                            autoSignupEnabled = activeBrowser.autoEnabled,
                            desktopModeEnabled = activeBrowser.desktopModeEnabled,
                            cameraEnabled = cameraPermissionEnabled,
                            store = browserViewModel.webViewStore,
                            onPageStarted = { tabId, u ->
                                browserViewModel.onPageStarted(activeBrowser.id, tabId, u)
                            },
                            onPageFinished = { tabId, u, back, fwd ->
                                browserViewModel.onPageFinished(activeBrowser.id, tabId, u, back, fwd)
                            },
                            onUrlChanged = { tabId, u, back, fwd ->
                                browserViewModel.onUrlChanged(activeBrowser.id, tabId, u, back, fwd)
                            },
                            onTitleChanged = { tabId, t ->
                                browserViewModel.onTitleChanged(activeBrowser.id, tabId, t)
                            },
                            onProgress = { tabId, p ->
                                browserViewModel.onProgressChanged(activeBrowser.id, tabId, p)
                            },
                            onOpenInNewTab = { bId, u ->
                                browserViewModel.openInNewTab(bId, u)
                            },
                            onFileChooser = { callback, params ->
                                pendingFileChooserCallback?.onReceiveValue(null)
                                pendingFileChooserCallback = callback
                                val accept = params.acceptTypes.firstOrNull { it.isNotBlank() } ?: "*/*"
                                webFileChooserLauncher.launch(accept)
                                true
                            },
                            onProxyHttpAuth = { handler ->
                                browserViewModel.handleProxyHttpAuth(handler)
                            },
                            onProxyOrNetworkError = { msg ->
                                browserViewModel.notifyMessage(msg, isError = true)
                            },
                            onInfoMessage = { msg ->
                                browserViewModel.notifyMessage(msg)
                            },
                            onMultiProfileStatus = { supported ->
                                browserViewModel.onMultiProfileStatus(supported)
                            },
                            onVerifyLocalCaCert = { error ->
                                browserViewModel.verifyLocalCaCert(error)
                            },
                            onRequestOtpFromTelegram = {
                                browserViewModel.requestOtpFromBridge()
                            },
                            onHumanOrErrorDetected = { reason ->
                                browserViewModel.onHumanOrErrorFromBridge(reason)
                            },
                            onMailRestrictionDetected = { failedEmail ->
                                browserViewModel.onMailRestrictionFromBridge(failedEmail)
                            },
                            onSignupCompletedCandidate = { bId ->
                                browserViewModel.onSignupCompletedCandidateFromBridge(bId)
                            },
                            onRequestXOtpFromTelegram = { isExtra2fa ->
                                browserViewModel.requestXOtpFromBridge(isExtra2fa)
                            },
                            onXAccountCreated = { bId, cid ->
                                browserViewModel.onXAccountCreatedFromBridge(bId, cid)
                            },
                            onXCompletedAndSendToTelegram = { bId, cid ->
                                browserViewModel.onXCompletedAndSendToTelegram(bId, cid)
                            },
                            onXHumanOrErrorDetected = { bId, reason ->
                                browserViewModel.onXHumanOrErrorFromBridge(bId, reason)
                            }
                        )
                    }
                }
            }
        }
    }

    if (showBrowserSelectorSheet) {
        BrowserSelectorSheet(
            onSelectPhoneAndBrowser = { customName, phoneProfile, preset ->
                browserViewModel.addBrowser(customName, preset, phoneProfile)
            },
            onDismiss = { showBrowserSelectorSheet = false }
        )
    }

    browserToClose?.let { target ->
        CloseBrowserDialog(
            browserName = target.name,
            onDismiss = { browserToClose = null },
            onConfirm = {
                browserViewModel.closeBrowser(target.id)
                browserToClose = null
            }
        )
    }

    if (showClearDataDialog && activeBrowser != null) {
        ClearDataDialog(
            browserName = activeBrowser.name,
            onDismiss = { showClearDataDialog = false },
            onConfirm = {
                browserViewModel.clearBrowserData()
                showClearDataDialog = false
            }
        )
    }

    if (showCookieKeyDialog) {
        CookieKeyDialog(
            currentKey = appSettings.cookieKey,
            onDismiss = { showCookieKeyDialog = false },
            onConfirm = { key ->
                browserViewModel.setCookieKey(key)
                showCookieKeyDialog = false
            }
        )
    }

    if (showProxyDialog) {
        ProxySettingsDialog(
            currentProxy = browserViewModel.currentProxyInputDisplay(),
            onDismiss = { showProxyDialog = false },
            onSave = { raw ->
                browserViewModel.setProxy(raw)
                showProxyDialog = false
            },
            onClearProxy = {
                browserViewModel.clearProxyConfig()
                showProxyDialog = false
            }
        )
    }

    if (showSaveSettingsDialog) {
        SaveSettingsDialog(
            currentFileUri = appSettings.saveFileUri,
            currentFormat = appSettings.saveFileFormat,
            currentSeparator = appSettings.saveSeparator,
            currentColumns = appSettings.saveColumns,
            currentRemoveDuplicates = appSettings.saveRemoveDuplicates,
            pendingPickedUri = pendingPickedSaveUri,
            onSelectExistingFile = {
                openExistingDocumentLauncher.launch(
                    arrayOf(
                        "text/plain",
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                    )
                )
            },
            onCreateNewFile = { name, format ->
                if (format == "xlsx") {
                    val fileName = if (name.endsWith(".xlsx")) name else "$name.xlsx"
                    createXlsxDocumentLauncher.launch(fileName)
                } else {
                    val fileName = if (name.endsWith(".txt")) name else "$name.txt"
                    createTxtDocumentLauncher.launch(fileName)
                }
            },
            onReset = {
                browserViewModel.resetSaveConfig()
                pendingPickedSaveUri = null
                showSaveSettingsDialog = false
            },
            onDismiss = {
                pendingPickedSaveUri = null
                showSaveSettingsDialog = false
            },
            onConfirm = { uri, fmt, sep, cols, dedup ->
                browserViewModel.setSaveConfig(uri, fmt, sep, cols, dedup)
                pendingPickedSaveUri = null
                showSaveSettingsDialog = false
            }
        )
    }

    if (showUserAgentSheet && activeBrowser != null) {
        UserAgentSheet(
            currentType = activeBrowser.userAgent,
            currentUserAgent = activeBrowser.customUserAgent,
            currentProfileLabel = activeBrowser.selectedProfileLabel,
            onSelectQuickType = { type -> browserViewModel.setUserAgent(type) },
            onSelectPhoneProfile = { profile -> browserViewModel.setPhoneProfile(profile) },
            onApplyCustomUa = { rawUa -> browserViewModel.setCustomUserAgentString(rawUa) },
            onDismiss = { showUserAgentSheet = false }
        )
    }

    if (showPinnedLinkSheet) {
        PinnedLinkSheet(
            editingLink = editingPinnedLink,
            onDismiss = {
                showPinnedLinkSheet = false
                editingPinnedLink = null
            },
            onSave = { title, url, isDefaultOpen ->
                val editing = editingPinnedLink
                if (editing == null) {
                    pinnedLinksViewModel.addLink(title, url, isDefaultOpen)
                } else {
                    pinnedLinksViewModel.updateLink(editing, title, url, isDefaultOpen)
                }
                showPinnedLinkSheet = false
                editingPinnedLink = null
            },
            onDelete = { link ->
                pinnedLinksViewModel.deleteLink(link.id)
                showPinnedLinkSheet = false
                editingPinnedLink = null
            }
        )
    }

    if (showPrivacyShieldDialog) {
        PrivacyShieldDialog(
            enabled = activeBrowser?.shieldEnabled ?: true,
            onToggle = { browserViewModel.togglePrivacyShield() },
            onDismiss = { showPrivacyShieldDialog = false }
        )
    }

    if (showTunnelDialog) {
        TunnelStatusDialog(
            tunnelState = tunnelState,
            customPoolText = browserViewModel.getCustomTunnelPool(),
            onToggleTunnel = { browserViewModel.toggleTunnel() },
            onRotateIp = { browserViewModel.rotateTunnelIp() },
            onSaveCustomPool = { browserViewModel.saveCustomTunnelPool(it) },
            onDismiss = { showTunnelDialog = false }
        )
    }

    if (showUtlsDialog) {
        UtlsEngineDialog(
            utlsState = utlsState,
            currentProfileKey = browserViewModel.currentUtlsProfileKey(),
            onInstallCa = {
                scope.launch {
                    when (val action = browserViewModel.prepareUtlsCaInstallAction()) {
                        is com.example.browser.CaInstallAction.LaunchLegacyInstaller -> {
                            browserViewModel.markPendingUtlsCaInstall()
                            showUtlsDialog = false
                            runCatching { context.startActivity(action.intent) }
                                .onFailure {
                                    browserViewModel.notifyMessage("Couldn't open certificate installer", isError = true)
                                }
                        }
                        is com.example.browser.CaInstallAction.SavedToDownloadsAndOpenSettings -> {
                            browserViewModel.markPendingUtlsCaInstall()
                            showUtlsDialog = false
                            browserViewModel.notifyMessage("Saved ${action.fileName} to Downloads → Install CA certificate")
                            runCatching { context.startActivity(action.settingsIntent) }
                                .onFailure {
                                    browserViewModel.notifyMessage("Saved ${action.fileName} to Downloads. Open Settings → Security → Install CA.", isError = true)
                                }
                        }
                        is com.example.browser.CaInstallAction.Failure -> {
                            browserViewModel.notifyMessage(action.reason, isError = true)
                        }
                    }
                }
            },
            onToggleUtls = { browserViewModel.toggleUtlsEngine() },
            onDismiss = { showUtlsDialog = false }
        )
    }

    if (showMultiProfileNotice) {
        MultiProfileUnavailableDialog(onDismiss = { showMultiProfileNotice = false })
    }

    if (showCameraSettingsDialog) {
        CameraPermissionSettingsDialog(
            osGranted = osCameraGranted,
            onOpenSystemSettings = { openAppDetailsSettings() },
            onDismiss = { showCameraSettingsDialog = false }
        )
    }

    customCloneIdentity?.let { initialIdentity ->
        CloneAppIdentityDialog(
            initialPackageId = initialIdentity.packageId,
            initialAppLabel = initialIdentity.appLabel,
            onRandomize = { browserViewModel.generateDefaultCloneIdentity() },
            onConfirm = { pkgId, label ->
                customCloneIdentity = null
                browserViewModel.startCloneAndInstall(pkgId, label)
            },
            onDismiss = { customCloneIdentity = null }
        )
    }

    CloneAppStatusDialog(
        state = cloneInstallState,
        onOpenUnknownSources = {
            unknownSourcesLauncher.launch(
                com.example.browser.ApkCloneManager.unknownSourcesSettingsIntent(context)
            )
        },
        onRetry = { pkgId, label ->
            browserViewModel.startCloneAndInstall(pkgId, label)
        },
        onDismiss = { browserViewModel.dismissCloneDialog() }
    )

    if (showXInfoDialog) {
        XInfoDialog(
            accounts = xAccounts,
            onCopyField = { label, value -> browserViewModel.copyXAccountField(label, value) },
            onCopySingleAccount = { account -> browserViewModel.copySingleXAccountAll(account) },
            onCopyAllAccounts = { browserViewModel.copyAllXAccounts() },
            onDeleteAccount = { id -> browserViewModel.deleteXAccount(id) },
            onDeleteAllAccounts = { browserViewModel.deleteAllXAccounts() },
            onDismiss = { showXInfoDialog = false }
        )
    }

    if (showLicenseInfoDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showLicenseInfoDialog = false },
            title = { androidx.compose.material3.Text("License Status") },
            text = {
                Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                    androidx.compose.material3.Text("Account: ${accessState.email}")
                    androidx.compose.material3.Text("Key: ${accessState.activeKey}")
                    androidx.compose.material3.Text("Plan: ${LicenseCatalog.durationLabel(accessState.durationDays)}")
                    androidx.compose.material3.Text(
                        "Time Remaining: ${formatDurationShort(accessState.remainingSeconds)} (Server-verified)"
                    )
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { showLicenseInfoDialog = false }) {
                    androidx.compose.material3.Text("OK")
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        showLicenseInfoDialog = false
                        onSignOut()
                    }
                ) {
                    androidx.compose.material3.Text("Sign Out")
                }
            }
        )
    }
}
