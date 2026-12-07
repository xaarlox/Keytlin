package com.xaarlox.keytlin.ui.screens.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xaarlox.keytlin.data.DeleteResult
import com.xaarlox.keytlin.data.SyncResult
import com.xaarlox.keytlin.data.VaultRepository
import com.xaarlox.keytlin.data.backup.BackupFileStore
import com.xaarlox.keytlin.data.security.AutoLockManager
import com.xaarlox.keytlin.data.settings.AutoLockSettings
import com.xaarlox.keytlin.data.settings.AutoLockTimeout
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

data class SettingsUiState(
    val autoLockTimeout: AutoLockTimeout = AutoLockTimeout.DEFAULT,
    val isAutoLockDialogVisible: Boolean = false,
    val isSyncing: Boolean = false,
    /** null until the vault has been registered on the server (first sync) */
    val syncCode: String? = null,
    val lastSyncedAt: Long? = null,
    val hasPendingChanges: Boolean = false,
    val isSyncCodeVisible: Boolean = false,
    /** Shown when the master password was changed on another device */
    val isNewPasswordPromptVisible: Boolean = false,
    val newPasswordError: String? = null,
    val isDeleteDialogVisible: Boolean = false,
    val isDeleting: Boolean = false,
    val deleteError: String? = null,
    /** One-time message for the snackbar */
    val message: String? = null
) {
    override fun toString() =
        "SettingsUiState(autoLockTimeout=$autoLockTimeout, isSyncing=$isSyncing, hasCode=${syncCode != null}, " +
                "lastSyncedAt=$lastSyncedAt, hasPendingChanges=$hasPendingChanges, " +
                "isSyncCodeVisible=$isSyncCodeVisible, " +
                "isNewPasswordPromptVisible=$isNewPasswordPromptVisible, message=$message)"
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repository: VaultRepository,
    private val autoLockSettings: AutoLockSettings,
    private val autoLockManager: AutoLockManager,
    private val backupFileStore: BackupFileStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            autoLockSettings.timeout.collect { timeout ->
                _uiState.update { it.copy(autoLockTimeout = timeout) }
            }
        }
    }

    /** Reloads the sync status (called each time the screen is shown) */
    fun refresh() {
        viewModelScope.launch { refreshSyncInfo() }
    }

    fun onAutoLockClick() = _uiState.update { it.copy(isAutoLockDialogVisible = true) }

    fun onAutoLockSelect(timeout: AutoLockTimeout) {
        autoLockSettings.setTimeout(timeout)
        _uiState.update { it.copy(isAutoLockDialogVisible = false) }
    }

    fun onAutoLockDismiss() = _uiState.update { it.copy(isAutoLockDialogVisible = false) }

    /** Name suggested in the "Save as" file picker */
    fun backupFileName(): String = BackupFileStore.suggestedFileName()

    /** Called right before opening the system file picker (it sends the app to the background) */
    fun onBeforeFilePicker() = autoLockManager.expectExternalActivity()

    /** Writes the encrypted vault to the file chosen in the picker */
    fun exportTo(uri: Uri) {
        viewModelScope.launch {
            val bytes = repository.exportBackup()
            val message = when {
                bytes == null -> "There is no vault to export"
                else -> try {
                    backupFileStore.write(uri, bytes)
                    "Backup saved. It opens only with your master password"
                } catch (e: IOException) {
                    "Could not save the backup file"
                }
            }
            showMessage(message)
        }
    }

    fun onDeleteClick() = _uiState.update { it.copy(isDeleteDialogVisible = true) }

    fun onDeleteDismiss() =
        _uiState.update { it.copy(isDeleteDialogVisible = false, deleteError = null) }

    fun onDeleteInputChange() = _uiState.update { it.copy(deleteError = null) }

    /**
     * On success the vault is locked; AppNavigation then leaves Settings,
     * and the lock screen sees there is no vault and opens the welcome screen
     */
    fun deleteAllData(password: String, deleteFromServer: Boolean) {
        if (_uiState.value.isDeleting || password.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isDeleting = true, deleteError = null) }
            val error = when (repository.deleteAllData(password, deleteFromServer)) {
                DeleteResult.SUCCESS -> null
                DeleteResult.WRONG_PASSWORD -> "Incorrect password"
                DeleteResult.NETWORK_ERROR ->
                    "Could not reach the sync server. Nothing was deleted"

                DeleteResult.LOCKED -> "Vault is locked"
            }
            _uiState.update {
                it.copy(
                    isDeleting = false,
                    deleteError = error,
                    isDeleteDialogVisible = error != null
                )
            }
        }
    }

    /** Clears decrypted data from memory; all subscribed screens will receive an empty list */
    fun lockVault() = repository.lock()

    fun syncNow() {
        if (_uiState.value.isSyncing) return
        viewModelScope.launch { onSyncFinished(performSync { repository.sync() }) }
    }

    /**
     * Shows the sync code. The code appears only after the first synchronization
     * (the server issues it on registration), so sync first if there is none yet
     */
    fun onSyncCodeClick() {
        if (_uiState.value.isSyncing) return
        viewModelScope.launch {
            if (_uiState.value.syncCode == null) {
                val result = performSync { repository.sync() }
                if (result != SyncResult.SYNCED) {
                    onSyncFinished(result)
                    return@launch
                }
            }
            _uiState.update { it.copy(isSyncCodeVisible = it.syncCode != null) }
        }
    }

    fun onSyncCodeDismiss() = _uiState.update { it.copy(isSyncCodeVisible = false) }

    fun onSyncCodeCopied() = _uiState.update { it.copy(message = "Sync code copied") }

    /** Password entered in the prompt after [SyncResult.PASSWORD_CHANGED] */
    fun onNewPasswordSubmit(password: String) {
        if (_uiState.value.isSyncing || password.isEmpty()) return
        viewModelScope.launch {
            val result = performSync { repository.syncWithNewPassword(password) }
            if (result == SyncResult.WRONG_PASSWORD) {
                _uiState.update { it.copy(newPasswordError = "Incorrect password") }
                return@launch
            }
            _uiState.update { it.copy(isNewPasswordPromptVisible = false, newPasswordError = null) }
            if (result == SyncResult.SYNCED) {
                showMessage("Synced. From now on, unlock with the new master password")
            } else {
                onSyncFinished(result)
            }
        }
    }

    fun onNewPasswordDismiss() =
        _uiState.update { it.copy(isNewPasswordPromptVisible = false, newPasswordError = null) }

    fun onNewPasswordInputChange() = _uiState.update { it.copy(newPasswordError = null) }

    fun showMessage(message: String) = _uiState.update { it.copy(message = message) }

    fun onMessageShown() = _uiState.update { it.copy(message = null) }

    private fun onSyncFinished(result: SyncResult) {
        if (result == SyncResult.PASSWORD_CHANGED) {
            _uiState.update { it.copy(isNewPasswordPromptVisible = true) }
        } else {
            _uiState.update { it.copy(message = result.message()) }
        }
    }

    private suspend fun performSync(block: suspend () -> SyncResult): SyncResult {
        _uiState.update { it.copy(isSyncing = true) }
        val result = try {
            block()
        } finally {
            _uiState.update { it.copy(isSyncing = false) }
        }
        refreshSyncInfo()
        return result
    }

    private suspend fun refreshSyncInfo() {
        val info = repository.getSyncInfo()
        _uiState.update {
            it.copy(
                syncCode = info.syncCode,
                lastSyncedAt = info.lastSyncedAt,
                hasPendingChanges = info.hasPendingChanges
            )
        }
    }

    private fun SyncResult.message(): String = when (this) {
        SyncResult.SYNCED -> "Vault is up to date"
        SyncResult.LOCKED -> "Unlock the vault to sync"
        SyncResult.NETWORK_ERROR -> "Sync server is unreachable. Check the connection"
        SyncResult.SERVER_ERROR -> "Sync server error. Try again later"
        SyncResult.VAULT_NOT_ON_SERVER ->
            "Vault was removed from the server. Sync again to get a new sync code"

        SyncResult.CANNOT_DECRYPT -> "Server copy is damaged or belongs to another vault"
        SyncResult.PASSWORD_CHANGED -> "Master password was changed on another device"
        SyncResult.WRONG_PASSWORD -> "Incorrect password"

        SyncResult.TOO_MANY_CONFLICTS -> "Vault is being changed on another device. Try again"
    }
}