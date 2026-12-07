package com.xaarlox.keytlin.ui.screens.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.xaarlox.keytlin.data.settings.AutoLockTimeout
import com.xaarlox.keytlin.ui.components.layout.MainScaffold
import com.xaarlox.keytlin.ui.components.list.SettingsListItem
import com.xaarlox.keytlin.ui.components.list.SettingsSectionHeader
import java.text.DateFormat
import java.util.Date

@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    onNavigateToVault: () -> Unit,
    onNavigateToGenerator: () -> Unit,
    onChangePasswordClick: () -> Unit,
    onAutoLockClick: () -> Unit,
    onAutoLockSelect: (AutoLockTimeout) -> Unit,
    onAutoLockDismiss: () -> Unit,
    onLockVaultClick: () -> Unit,
    onSyncCodeClick: () -> Unit,
    onSyncCodeDismiss: () -> Unit,
    onSyncCodeCopied: () -> Unit,
    onSyncNowClick: () -> Unit,
    onNewPasswordSubmit: (String) -> Unit,
    onNewPasswordInputChange: () -> Unit,
    onNewPasswordDismiss: () -> Unit,
    onMessageShown: () -> Unit,
    backupFileName: () -> String,
    onBeforeFilePicker: () -> Unit,
    onExportFileChosen: (Uri) -> Unit,
    onDeleteClick: () -> Unit,
    onDeleteConfirm: (password: String, deleteFromServer: Boolean) -> Unit,
    onDeleteInputChange: () -> Unit,
    onDeleteDismiss: () -> Unit
) {
    // System "Save as" dialog: the user chooses where the backup goes (Downloads, Drive, ...)
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(BACKUP_MIME_TYPE)
    ) { uri -> if (uri != null) onExportFileChosen(uri) }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(uiState.message) {
        uiState.message?.let {
            snackbarHostState.showSnackbar(it)
            onMessageShown()
        }
    }

    val syncCode = uiState.syncCode
    if (uiState.isSyncCodeVisible && syncCode != null) {
        SyncCodeDialog(code = syncCode, onCopied = onSyncCodeCopied, onDismiss = onSyncCodeDismiss)
    }

    if (uiState.isAutoLockDialogVisible) {
        AutoLockDialog(
            selected = uiState.autoLockTimeout,
            onSelect = onAutoLockSelect,
            onDismiss = onAutoLockDismiss
        )
    }

    if (uiState.isDeleteDialogVisible) {
        DeleteDataDialog(
            isSyncedWithServer = uiState.syncCode != null,
            errorText = uiState.deleteError,
            isDeleting = uiState.isDeleting,
            onConfirm = onDeleteConfirm,
            onInputChange = onDeleteInputChange,
            onDismiss = onDeleteDismiss
        )
    }

    if (uiState.isNewPasswordPromptVisible) {
        NewPasswordDialog(
            errorText = uiState.newPasswordError,
            isSyncing = uiState.isSyncing,
            onSubmit = onNewPasswordSubmit,
            onInputChange = onNewPasswordInputChange,
            onDismiss = onNewPasswordDismiss
        )
    }

    MainScaffold(
        title = "Settings",
        selectedTab = 2,
        onNavigateToVault = onNavigateToVault,
        onNavigateToGenerator = onNavigateToGenerator,
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            item {
                SettingsSectionHeader("Security")
                SettingsListItem(
                    title = "Change Master Password",
                    icon = Icons.Outlined.ManageAccounts,
                    onClick = onChangePasswordClick
                )
                SettingsListItem(
                    title = "Auto-lock Timeout",
                    subtitle = when (uiState.autoLockTimeout) {
                        AutoLockTimeout.NEVER -> "Never lock automatically"
                        AutoLockTimeout.IMMEDIATELY -> "Lock when leaving the app"
                        else -> "Lock ${uiState.autoLockTimeout.label.lowercase()} in background"
                    },
                    icon = Icons.Outlined.Schedule,
                    onClick = onAutoLockClick
                )
                SettingsListItem(
                    title = "Lock Vault Now",
                    icon = Icons.Rounded.Cancel,
                    onClick = onLockVaultClick
                )
            }

            item {
                SettingsSectionHeader("Sync")
                SettingsListItem(
                    title = "Sync Code",
                    subtitle = if (uiState.syncCode != null) {
                        "Show code for another device"
                    } else {
                        "Sync once to get a code"
                    },
                    icon = Icons.Outlined.QrCodeScanner,
                    onClick = onSyncCodeClick
                )
                SettingsListItem(
                    title = "Sync Now",
                    subtitle = syncStatus(uiState),
                    icon = Icons.Rounded.Sync,
                    onClick = onSyncNowClick
                )
            }

            item {
                SettingsSectionHeader("Data")
                SettingsListItem(
                    title = "Export Backup",
                    subtitle = "Encrypted file, opens with your master password",
                    icon = Icons.Outlined.CloudUpload,
                    onClick = {
                        onBeforeFilePicker()
                        exportLauncher.launch(backupFileName())
                    }
                )
                SettingsListItem(
                    title = "Delete All Data",
                    icon = Icons.Outlined.Delete,
                    isDestructive = true,
                    onClick = onDeleteClick,
                    showDivider = false
                )
            }
        }
    }
}

private fun syncStatus(state: SettingsUiState): String {
    val lastSyncedAt = state.lastSyncedAt
    return when {
        state.isSyncing -> "Syncing…"
        lastSyncedAt == null -> "Not synced yet"
        else -> {
            val time = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                .format(Date(lastSyncedAt))
            val pending = if (state.hasPendingChanges) " · unsent changes" else ""
            "Last synced $time$pending"
        }
    }
}

private const val BACKUP_MIME_TYPE = "application/octet-stream"