package com.xaarlox.keytlin.ui.screens.password

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xaarlox.keytlin.data.ChangePasswordResult
import com.xaarlox.keytlin.data.VaultRepository
import com.xaarlox.keytlin.ui.screens.auth.CreateVaultViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class ChangePasswordError(val message: String) {
    EMPTY_CURRENT("Enter your current master password"),
    TOO_SHORT("Use at least ${CreateVaultViewModel.MIN_PASSWORD_LENGTH} characters"),
    MISMATCH("Passwords do not match"),
    SAME_AS_CURRENT("New password must differ from the current one"),
    WRONG_CURRENT("Incorrect current password"),
    SYNC_REQUIRED("Could not sync with the server. Connect to it and try again"),
    LOCKED("Vault is locked")
}

data class ChangePasswordUiState(
    val currentPassword: String = "",
    val newPassword: String = "",
    val confirmPassword: String = "",
    val error: ChangePasswordError? = null,
    val isLoading: Boolean = false,
    val isChanged: Boolean = false
) {
    override fun toString() =
        "ChangePasswordUiState(error=$error, isLoading=$isLoading, isChanged=$isChanged)"
}

@HiltViewModel
class ChangePasswordViewModel @Inject constructor(
    private val repository: VaultRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(ChangePasswordUiState())
    val uiState: StateFlow<ChangePasswordUiState> = _uiState.asStateFlow()

    fun onCurrentPasswordChange(value: String) =
        _uiState.update { it.copy(currentPassword = value, error = null) }

    fun onNewPasswordChange(value: String) =
        _uiState.update { it.copy(newPassword = value, error = null) }

    fun onConfirmPasswordChange(value: String) =
        _uiState.update { it.copy(confirmPassword = value, error = null) }

    fun changePassword() {
        val state = _uiState.value
        if (state.isLoading) return

        val error = when {
            state.currentPassword.isEmpty() -> ChangePasswordError.EMPTY_CURRENT
            state.newPassword.length < CreateVaultViewModel.MIN_PASSWORD_LENGTH ->
                ChangePasswordError.TOO_SHORT

            state.newPassword != state.confirmPassword -> ChangePasswordError.MISMATCH
            state.newPassword == state.currentPassword -> ChangePasswordError.SAME_AS_CURRENT
            else -> null
        }
        if (error != null) {
            _uiState.update { it.copy(error = error) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            // Slow: two Argon2id derivations (check the current password, derive the new key)
            val result = repository.changeMasterPassword(state.currentPassword, state.newPassword)
            _uiState.update {
                when (result) {
                    ChangePasswordResult.SUCCESS -> ChangePasswordUiState(isChanged = true)
                    ChangePasswordResult.WRONG_PASSWORD ->
                        it.copy(isLoading = false, error = ChangePasswordError.WRONG_CURRENT)

                    ChangePasswordResult.SYNC_REQUIRED ->
                        it.copy(isLoading = false, error = ChangePasswordError.SYNC_REQUIRED)

                    ChangePasswordResult.LOCKED ->
                        it.copy(isLoading = false, error = ChangePasswordError.LOCKED)
                }
            }
        }
    }
}