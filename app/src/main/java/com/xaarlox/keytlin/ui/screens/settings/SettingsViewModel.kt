package com.xaarlox.keytlin.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xaarlox.keytlin.data.SyncResult
import com.xaarlox.keytlin.data.VaultRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val isSyncing: Boolean = false,
    /** null until the vault has been registered on the server (first sync) */
    val syncCode: String? = null,
    val lastSyncedAt: Long? = null,
    val hasPendingChanges: Boolean = false,
    val isSyncCodeVisible: Boolean = false,
    /** One-time message for the snackbar */
    val message: String? = null
) {
    override fun toString() =
        "SettingsUiState(isSyncing=$isSyncing, hasCode=${syncCode != null}, " +
                "lastSyncedAt=$lastSyncedAt, hasPendingChanges=$hasPendingChanges, " +
                "isSyncCodeVisible=$isSyncCodeVisible, message=$message)"
}

@HiltViewModel
class SettingsViewModel @Inject constructor(private val repository: VaultRepository) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    /** Reloads the sync status (called each time the screen is shown) */
    fun refresh() {
        viewModelScope.launch { refreshSyncInfo() }
    }

    /** Clears decrypted data from memory; all subscribed screens will receive an empty list */
    fun lockVault() = repository.lock()

    fun syncNow() {
        if (_uiState.value.isSyncing) return
        viewModelScope.launch {
            val result = performSync()
            _uiState.update { it.copy(message = result.message()) }
        }
    }

    /**
     * Shows the sync code. The code appears only after the first synchronization
     * (the server issues it on registration), so sync first if there is none yet
     */
    fun onSyncCodeClick() {
        if (_uiState.value.isSyncing) return
        viewModelScope.launch {
            if (_uiState.value.syncCode == null) {
                val result = performSync()
                if (result != SyncResult.SYNCED) {
                    _uiState.update { it.copy(message = result.message()) }
                    return@launch
                }
            }
            _uiState.update { it.copy(isSyncCodeVisible = it.syncCode != null) }
        }
    }

    fun onSyncCodeDismiss() = _uiState.update { it.copy(isSyncCodeVisible = false) }

    fun onSyncCodeCopied() = _uiState.update { it.copy(message = "Sync code copied") }

    fun showMessage(message: String) = _uiState.update { it.copy(message = message) }

    fun onMessageShown() = _uiState.update { it.copy(message = null) }

    private suspend fun performSync(): SyncResult {
        _uiState.update { it.copy(isSyncing = true) }
        val result = try {
            repository.sync()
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

        SyncResult.CANNOT_DECRYPT ->
            "Server copy cannot be decrypted with this master password"

        SyncResult.TOO_MANY_CONFLICTS -> "Vault is being changed on another device. Try again"
    }
}