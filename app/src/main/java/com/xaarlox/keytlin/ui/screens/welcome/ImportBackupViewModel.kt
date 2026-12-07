package com.xaarlox.keytlin.ui.screens.welcome

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xaarlox.keytlin.data.ImportResult
import com.xaarlox.keytlin.data.VaultRepository
import com.xaarlox.keytlin.data.backup.BackupFileStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

data class ImportBackupUiState(
    val isLoading: Boolean = false,
    val errorText: String? = null,
    val isImported: Boolean = false
)

/** Import of a .ktln backup file from the welcome screen */
@HiltViewModel
class ImportBackupViewModel @Inject constructor(
    private val repository: VaultRepository,
    private val backupFileStore: BackupFileStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(ImportBackupUiState())
    val uiState: StateFlow<ImportBackupUiState> = _uiState.asStateFlow()

    fun importFrom(uri: Uri) {
        if (_uiState.value.isLoading) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorText = null) }
            val errorText = try {
                when (repository.importBackup(backupFileStore.read(uri))) {
                    ImportResult.SUCCESS -> null
                    ImportResult.INVALID_FILE -> "This file is not a Keytlin backup"
                }
            } catch (e: IOException) {
                "Could not read the file"
            }
            _uiState.update {
                it.copy(isLoading = false, errorText = errorText, isImported = errorText == null)
            }
        }
    }
}