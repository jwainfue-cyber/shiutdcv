package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.PhonelinkErase
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.access.AdminStreamState
import com.example.access.LicenseCatalog
import com.example.access.LicenseKeyRecord
import com.example.access.UserAccessRecord
import com.example.ui.theme.BlastEmerald
import com.example.ui.theme.BlastEmeraldBright
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.WarningAmber

@Composable
fun AdminControlDialog(
    usersState: AdminStreamState<List<UserAccessRecord>>,
    keysState: AdminStreamState<List<LicenseKeyRecord>>,
    actionMessage: String?,
    onToggleBlock: (UserAccessRecord) -> Unit,
    onResetDevice: (UserAccessRecord) -> Unit,
    onSeedPresetKeys: () -> Unit,
    onGenerateExtraKey: (Int) -> Unit,
    onClearMessage: () -> Unit,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    var selectedTab by remember { mutableIntStateOf(0) }
    var userSearch by remember { mutableStateOf("") }
    var keyDurationFilter by remember { mutableIntStateOf(0) } // 0=All, 1, 7, 30
    var showOnlyUnusedKeys by remember { mutableStateOf(false) }

    LaunchedEffect(actionMessage) {
        if (!actionMessage.isNullOrBlank()) {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(actionMessage)
            onClearMessage()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .testTag("admin_control_dialog"),
            color = MaterialTheme.colorScheme.background
        ) {
            Scaffold(
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = {
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier.navigationBarsPadding()
                    )
                },
                topBar = {
                    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 3.dp) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AdminPanelSettings,
                                    contentDescription = null,
                                    tint = BlastEmeraldBright,
                                    modifier = Modifier.size(26.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "User Control Panel",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Admin: ${LicenseCatalog.ADMIN_EMAIL}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = onDismiss,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("admin_close_button")
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Close User Control")
                                }
                            }

                            val userCount = (usersState as? AdminStreamState.Success)?.data?.size ?: 0
                            val keyCount = (keysState as? AdminStreamState.Success)?.data?.size ?: 0
                            TabRow(selectedTabIndex = selectedTab) {
                                Tab(
                                    selected = selectedTab == 0,
                                    onClick = { selectedTab = 0 },
                                    text = { Text("Users ($userCount)") },
                                    modifier = Modifier.testTag("admin_users_tab")
                                )
                                Tab(
                                    selected = selectedTab == 1,
                                    onClick = { selectedTab = 1 },
                                    text = { Text("License Keys ($keyCount)") },
                                    modifier = Modifier.testTag("admin_keys_tab")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .navigationBarsPadding()
                ) {
                    if (selectedTab == 0) {
                        UsersAdminTab(
                            state = usersState,
                            search = userSearch,
                            onSearchChange = { userSearch = it },
                            onToggleBlock = onToggleBlock,
                            onResetDevice = onResetDevice
                        )
                    } else {
                        LicenseKeysAdminTab(
                            state = keysState,
                            durationFilter = keyDurationFilter,
                            onlyUnused = showOnlyUnusedKeys,
                            onDurationFilterChange = { keyDurationFilter = it },
                            onOnlyUnusedChange = { showOnlyUnusedKeys = it },
                            onSeedPresetKeys = onSeedPresetKeys,
                            onGenerateExtraKey = onGenerateExtraKey,
                            onCopyKey = { code ->
                                clipboard.setText(AnnotatedString(code))
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UsersAdminTab(
    state: AdminStreamState<List<UserAccessRecord>>,
    search: String,
    onSearchChange: (String) -> Unit,
    onToggleBlock: (UserAccessRecord) -> Unit,
    onResetDevice: (UserAccessRecord) -> Unit
) {
    when (state) {
        AdminStreamState.Loading -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = BlastEmeraldBright)
            }
        }
        is AdminStreamState.Error -> {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(state.message, color = ErrorRed, style = MaterialTheme.typography.bodyMedium)
            }
        }
        is AdminStreamState.Success -> {
            val filtered = remember(state.data, search) {
                val q = search.trim().lowercase()
                if (q.isEmpty()) state.data
                else state.data.filter {
                    it.email.lowercase().contains(q) ||
                        it.displayName.lowercase().contains(q) ||
                        it.activeLicenseKey.lowercase().contains(q)
                }
            }
            Column(modifier = Modifier.fillMaxSize()) {
                OutlinedTextField(
                    value = search,
                    onValueChange = onSearchChange,
                    placeholder = { Text("Search user email or key...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .testTag("admin_user_search_input")
                )

                if (filtered.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = "No users found yet. Signed-in users appear here in real time.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(filtered, key = { it.userId.ifBlank { it.id } }) { user ->
                            UserAccessAdminCard(
                                user = user,
                                onToggleBlock = { onToggleBlock(user) },
                                onResetDevice = { onResetDevice(user) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UserAccessAdminCard(
    user: UserAccessRecord,
    onToggleBlock: () -> Unit,
    onResetDevice: () -> Unit
) {
    val isAdminRow = LicenseCatalog.isAdminEmail(user.email)
    val nowSec = System.currentTimeMillis() / 1000L
    val activatedSec = user.licenseActivatedAt?.seconds
    val durationDays = user.licenseDurationDays.toInt()
    val expiresSec = if (activatedSec != null && durationDays > 0) {
        activatedSec + durationDays.toLong() * 86_400L
    } else null
    val remainingSec = if (expiresSec != null) (expiresSec - nowSec) else null

    val (badgeText, badgeColor) = when {
        isAdminRow -> "ADMIN" to BlastEmeraldBright
        user.blocked -> "BLOCKED" to ErrorRed
        remainingSec != null && remainingSec > 0L ->
            "ACTIVE • ${formatDurationShort(remainingSec)}" to BlastEmeraldBright
        user.activeLicenseKey.isNotBlank() -> "EXPIRED" to WarningAmber
        else -> "NO LICENSE" to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (user.blocked) ErrorRed.copy(alpha = 0.6f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
        ),
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("admin_user_card_${user.userId}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = user.email.ifBlank { user.userId },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (user.displayName.isNotBlank()) {
                        Text(
                            text = user.displayName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = badgeColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.55f))
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeColor,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Key: ${user.activeLicenseKey.ifBlank { "None" }}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Device: ${if (user.deviceId.isBlank()) "Unbound" else user.deviceId.take(10) + "…"}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (!isAdminRow) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onToggleBlock,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (user.blocked) BlastEmerald else ErrorRed,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .testTag("admin_block_toggle_${user.userId}")
                    ) {
                        Icon(
                            imageVector = if (user.blocked) Icons.Rounded.CheckCircle else Icons.Rounded.Block,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (user.blocked) "Unblock User" else "Block User")
                    }

                    if (user.deviceId.isNotBlank()) {
                        OutlinedButton(
                            onClick = onResetDevice,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .height(44.dp)
                                .testTag("admin_reset_device_${user.userId}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PhonelinkErase,
                                contentDescription = "Reset device lock",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Reset Device")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LicenseKeysAdminTab(
    state: AdminStreamState<List<LicenseKeyRecord>>,
    durationFilter: Int,
    onlyUnused: Boolean,
    onDurationFilterChange: (Int) -> Unit,
    onOnlyUnusedChange: (Boolean) -> Unit,
    onSeedPresetKeys: () -> Unit,
    onGenerateExtraKey: (Int) -> Unit,
    onCopyKey: (String) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                FilterChip(
                    selected = durationFilter == 0,
                    onClick = { onDurationFilterChange(0) },
                    label = { Text("All") }
                )
            }
            item {
                FilterChip(
                    selected = durationFilter == 1,
                    onClick = { onDurationFilterChange(1) },
                    label = { Text("1 Day") }
                )
            }
            item {
                FilterChip(
                    selected = durationFilter == 7,
                    onClick = { onDurationFilterChange(7) },
                    label = { Text("7 Days") }
                )
            }
            item {
                FilterChip(
                    selected = durationFilter == 30,
                    onClick = { onDurationFilterChange(30) },
                    label = { Text("1 Month") }
                )
            }
            item {
                FilterChip(
                    selected = onlyUnused,
                    onClick = { onOnlyUnusedChange(!onlyUnused) },
                    label = { Text("Unused Only") }
                )
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                OutlinedButton(
                    onClick = onSeedPresetKeys,
                    modifier = Modifier.testTag("admin_seed_keys_button")
                ) {
                    Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Sync 30 Keys")
                }
            }
            item {
                Button(
                    onClick = { onGenerateExtraKey(1) },
                    colors = ButtonDefaults.buttonColors(containerColor = BlastEmerald, contentColor = Color.White)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("1D Key")
                }
            }
            item {
                Button(
                    onClick = { onGenerateExtraKey(7) },
                    colors = ButtonDefaults.buttonColors(containerColor = BlastEmerald, contentColor = Color.White)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("7D Key")
                }
            }
            item {
                Button(
                    onClick = { onGenerateExtraKey(30) },
                    colors = ButtonDefaults.buttonColors(containerColor = BlastEmerald, contentColor = Color.White)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("1M Key")
                }
            }
        }

        when (state) {
            AdminStreamState.Loading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = BlastEmeraldBright)
                }
            }
            is AdminStreamState.Error -> {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(state.message, color = ErrorRed)
                }
            }
            is AdminStreamState.Success -> {
                val filtered = remember(state.data, durationFilter, onlyUnused) {
                    state.data.filter { key ->
                        (durationFilter == 0 || key.durationDays.toInt() == durationFilter) &&
                            (!onlyUnused || !key.used)
                    }
                }
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filtered, key = { it.id }) { key ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                1.dp,
                                if (key.used) MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                                else BlastEmeraldBright.copy(alpha = 0.45f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Key,
                                    contentDescription = null,
                                    tint = if (key.used) MaterialTheme.colorScheme.onSurfaceVariant else BlastEmeraldBright,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = key.id,
                                        style = MaterialTheme.typography.titleSmall.copy(fontFamily = MonoFontFamily),
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = if (key.used) {
                                            "${LicenseCatalog.durationLabel(key.durationDays.toInt())} • Used by ${key.redeemedByEmail.ifBlank { key.redeemedByUid }}"
                                        } else {
                                            "${LicenseCatalog.durationLabel(key.durationDays.toInt())} • Unused (Ready)"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (key.used) WarningAmber else BlastEmeraldBright,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = { onCopyKey(key.id) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("copy_key_${key.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentCopy,
                                        contentDescription = "Copy ${key.id}"
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

fun formatDurationShort(totalSeconds: Long): String {
    val safe = totalSeconds.coerceAtLeast(0L)
    val days = safe / 86_400L
    val hours = (safe % 86_400L) / 3_600L
    val mins = (safe % 3_600L) / 60L
    val secs = safe % 60L
    return when {
        days > 0 -> "${days}d ${hours}h"
        hours > 0 -> "${hours}h ${mins}m"
        else -> "${mins}m ${secs}s"
    }
}
