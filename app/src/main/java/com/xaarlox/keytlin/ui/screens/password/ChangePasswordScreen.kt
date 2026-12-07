package com.xaarlox.keytlin.ui.screens.password

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xaarlox.keytlin.ui.components.common.PrimaryButton
import com.xaarlox.keytlin.ui.components.common.ScreenColumn
import com.xaarlox.keytlin.ui.components.common.WarningBanner
import com.xaarlox.keytlin.ui.components.input.PasswordTextField

@Composable
fun ChangePasswordScreen(
    uiState: ChangePasswordUiState,
    onCurrentPasswordChange: (String) -> Unit,
    onNewPasswordChange: (String) -> Unit,
    onConfirmPasswordChange: (String) -> Unit,
    onChangeClick: () -> Unit,
    onBackClick: () -> Unit
) {
    val error = uiState.error
    val isCurrentError = error == ChangePasswordError.EMPTY_CURRENT ||
            error == ChangePasswordError.WRONG_CURRENT
    val isNewError = error != null && !isCurrentError

    ScreenColumn(verticalPadding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBackClick) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back"
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Text(
                text = "Change Password",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        Spacer(modifier = Modifier.height(32.dp))

        WarningBanner(
            text = "The new password cannot be recovered if lost. " +
                    "Other devices will ask for it on their next sync."
        )

        Spacer(modifier = Modifier.height(24.dp))

        PasswordTextField(
            value = uiState.currentPassword,
            onValueChange = onCurrentPasswordChange,
            label = "Current Password",
            isError = isCurrentError,
            errorText = if (isCurrentError) error?.message else null
        )

        Spacer(modifier = Modifier.height(16.dp))

        PasswordTextField(
            value = uiState.newPassword,
            onValueChange = onNewPasswordChange,
            label = "New Password",
            isError = isNewError
        )

        Spacer(modifier = Modifier.height(16.dp))

        PasswordTextField(
            value = uiState.confirmPassword,
            onValueChange = onConfirmPasswordChange,
            label = "Confirm New Password",
            isError = isNewError,
            errorText = if (isNewError) error?.message else null
        )

        Spacer(modifier = Modifier.height(48.dp))

        PrimaryButton(
            text = if (uiState.isLoading) "Re-encrypting…" else "Change Password",
            onClick = onChangeClick,
            enabled = !uiState.isLoading
        )
    }
}