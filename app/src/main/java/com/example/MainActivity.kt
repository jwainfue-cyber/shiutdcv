package com.example

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.webkit.CookieManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.access.AccessGateState
import com.example.access.AccessRepository
import com.example.access.AccessViewModel
import com.example.access.BootAnchorStore
import com.example.access.DeviceSecurityHelper
import com.example.access.FirestoreProvider
import com.example.access.GoogleAuthHelper
import com.example.access.MainProcessAccessState
import com.example.ui.components.AdminControlDialog
import com.example.ui.components.AuthenticatedLockGateScreen
import com.example.ui.components.BlastBrowserScreen
import com.example.ui.components.UnauthenticatedGateScreen
import com.example.ui.theme.BlastBrowserTheme
import com.example.viewmodel.BrowserViewModel
import com.example.viewmodel.PinnedLinksViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth

class MainActivity : ComponentActivity() {

    private val browserViewModel: BrowserViewModel by viewModels()
    private val pinnedLinksViewModel: PinnedLinksViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        handleViewIntent(intent)

        setContent {
            BlastBrowserTheme {
                AppAccessRoot(
                    browserViewModel = browserViewModel,
                    pinnedLinksViewModel = pinnedLinksViewModel
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleViewIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        browserViewModel.refreshUtlsCaStatus()
        browserViewModel.refreshSystemPermissions()
    }

    override fun onPause() {
        super.onPause()
        runCatching { CookieManager.getInstance().flush() }
    }

    private fun handleViewIntent(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_VIEW -> {
                val url = intent.dataString
                if (!url.isNullOrBlank()) {
                    browserViewModel.handleIncomingExternalUrl(url)
                }
            }
            ACTION_AUTOMATION_SIGNUP -> {
                val url = intent.getStringExtra(EXTRA_AUTOMATION_URL).orEmpty()
                    .ifBlank { TelegramActivity.INSTAGRAM_SIGNUP_URL }
                browserViewModel.openAutomationSignupUrl(url)
            }
            ACTION_AUTOMATION_OTP_READY -> {
                browserViewModel.notifyAutomationOtpReady()
            }
            actionCloneInstallStatus(this) -> {
                val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                val pkgId = intent.getStringExtra(EXTRA_CLONE_PACKAGE_ID).orEmpty()
                val label = intent.getStringExtra(EXTRA_CLONE_LABEL).orEmpty()
                if (status == PackageInstaller.STATUS_PENDING_USER_ACTION && confirmIntent != null) {
                    runCatching {
                        startActivity(confirmIntent)
                    }.onFailure { err ->
                        browserViewModel.onCloneInstallResult(
                            status = PackageInstaller.STATUS_FAILURE,
                            message = err.message ?: "Could not open installer prompt",
                            packageId = pkgId,
                            appLabel = label
                        )
                    }
                } else {
                    browserViewModel.onCloneInstallResult(
                        status = status,
                        message = message,
                        packageId = pkgId,
                        appLabel = label
                    )
                }
            }
        }
    }

    companion object {
        const val ACTION_AUTOMATION_SIGNUP = "com.aistudio.multibrowser.m7x4kp.ACTION_AUTOMATION_SIGNUP"
        const val ACTION_AUTOMATION_OTP_READY = "com.aistudio.multibrowser.m7x4kp.ACTION_AUTOMATION_OTP_READY"
        const val ACTION_RETURN_FROM_TELEGRAM = "com.aistudio.multibrowser.m7x4kp.ACTION_RETURN_FROM_TELEGRAM"
        const val EXTRA_AUTOMATION_URL = "extra_automation_url"
        const val EXTRA_CLONE_PACKAGE_ID = "extra_clone_package_id"
        const val EXTRA_CLONE_LABEL = "extra_clone_label"

        fun actionCloneInstallStatus(context: Context): String =
            "${context.packageName}.ACTION_CLONE_INSTALL_STATUS"
    }
}

@Composable
private fun AppAccessRoot(
    browserViewModel: BrowserViewModel,
    pinnedLinksViewModel: PinnedLinksViewModel
) {
    val auth = remember { Firebase.auth }
    var currentUser by remember { mutableStateOf(auth.currentUser) }

    DisposableEffect(auth) {
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            currentUser = firebaseAuth.currentUser
        }
        auth.addAuthStateListener(listener)
        onDispose { auth.removeAuthStateListener(listener) }
    }

    val context = LocalContext.current
    val user = currentUser
    if (user == null) {
        LaunchedEffect(Unit) {
            MainProcessAccessState.clear()
            BootAnchorStore(context).clear()
        }
        UnauthenticatedGateScreen(
            onAuthSuccess = { currentUser = Firebase.auth.currentUser }
        )
    } else {
        val uid = user.uid
        key(uid) {
            AuthenticatedAppShell(
                currentUserId = uid,
                browserViewModel = browserViewModel,
                pinnedLinksViewModel = pinnedLinksViewModel
            )
        }
    }
}

@Composable
private fun AuthenticatedAppShell(
    currentUserId: String,
    browserViewModel: BrowserViewModel,
    pinnedLinksViewModel: PinnedLinksViewModel
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val accessViewModel: AccessViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val db = FirestoreProvider.get(app)
                val repo = AccessRepository(db)
                val deviceFingerprint = DeviceSecurityHelper.computeDeviceFingerprint(app)
                val clonerViolation = DeviceSecurityHelper.detectClonerViolation(app)
                AccessViewModel(
                    repository = repo,
                    currentUserId = currentUserId,
                    deviceFingerprint = deviceFingerprint,
                    clonerViolation = clonerViolation,
                    bootAnchorStore = BootAnchorStore(app)
                )
            }
        }
    )

    // Always re-verify server clock and block status whenever activity resumes
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, accessViewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                accessViewModel.syncWithServer(forceLockOnFailure = false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val gateState by accessViewModel.gateState.collectAsStateWithLifecycle()
    val activationInProgress by accessViewModel.activationInProgress.collectAsStateWithLifecycle()
    val actionMessage by accessViewModel.actionMessage.collectAsStateWithLifecycle()
    var showAdminControl by remember { mutableStateOf(false) }

    LaunchedEffect(gateState) {
        val current = gateState
        if (current is AccessGateState.Unlocked) {
            MainProcessAccessState.markUnlocked(current)
        } else {
            MainProcessAccessState.clearAccessOnly()
        }
    }

    val performSignOut: () -> Unit = {
        showAdminControl = false
        MainProcessAccessState.clear()
        BootAnchorStore(context).clear()
        GoogleAuthHelper.signOut(credentialManager = credentialManager, scope = scope)
    }

    when (val state = gateState) {
        is AccessGateState.Unlocked -> {
            BlastBrowserScreen(
                browserViewModel = browserViewModel,
                pinnedLinksViewModel = pinnedLinksViewModel,
                accessState = state,
                onOpenAdminControl = {
                    if (state.isAdmin) {
                        showAdminControl = true
                    }
                },
                onSignOut = performSignOut
            )

            if (showAdminControl && state.isAdmin) {
                val adminUsers by accessViewModel.adminUsersState.collectAsStateWithLifecycle()
                val adminKeys by accessViewModel.adminKeysState.collectAsStateWithLifecycle()
                AdminControlDialog(
                    usersState = adminUsers,
                    keysState = adminKeys,
                    actionMessage = actionMessage,
                    onToggleBlock = { accessViewModel.toggleUserBlock(it) },
                    onResetDevice = { accessViewModel.resetUserDevice(it) },
                    onSeedPresetKeys = { accessViewModel.seedPresetKeys() },
                    onGenerateExtraKey = { accessViewModel.generateExtraKey(it) },
                    onClearMessage = { accessViewModel.clearActionMessage() },
                    onDismiss = { showAdminControl = false }
                )
            }
        }

        else -> {
            showAdminControl = false
            AuthenticatedLockGateScreen(
                gateState = state,
                activationInProgress = activationInProgress,
                actionMessage = actionMessage,
                onRedeemKey = { accessViewModel.redeemLicenseKey(it) },
                onRetrySync = { accessViewModel.syncWithServer(forceLockOnFailure = true) },
                onSignOut = performSignOut,
                onClearMessage = { accessViewModel.clearActionMessage() }
            )
        }
    }
}
