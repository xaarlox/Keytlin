package com.xaarlox.keytlin.ui.screens.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xaarlox.keytlin.ui.components.input.PasswordTextField

/**
 * The master password was changed on another device: the server copy is encrypted
 * with it, so it is needed to continue syncing. The password is kept only in this
 * dialog's memory (not saved across process death)
 */
@Composable
fun NewPasswordDialog(
    errorText: String?,
    isSyncing: Boolean,
    onSubmit: (String) -> Unit,
    onInputChange: () -> Unit,
    onDismiss: () -> Unit
) {
    var password by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { if (!isSyncing) onDismiss() },
        icon = { Icon(Icons.Outlined.ManageAccounts, contentDescription = null) },
        title = { Text("Master Password Changed") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = "The master password was changed on another device. Enter the new " +
                            "password to continue syncing. After that, this device is unlocked " +
                            "with the new password too.",
                    style = MaterialTheme.typography.bodyMedium
                )

                Spacer(modifier = Modifier.height(16.dp))

                PasswordTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        onInputChange()
                    },
                    label = "New Master Password",
                    isError = errorText != null,
                    errorText = errorText
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSubmit(password) },
                enabled = password.isNotEmpty() && !isSyncing
            ) { Text(if (isSyncing) "Syncing…" else "Continue") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSyncing) { Text("Cancel") }
        }
    )
}