package com.xaarlox.keytlin.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.xaarlox.keytlin.ui.screens.generator.GeneratorScreen
import com.xaarlox.keytlin.ui.screens.generator.GeneratorViewModel
import com.xaarlox.keytlin.ui.screens.password.ChangePasswordScreen
import com.xaarlox.keytlin.ui.screens.password.ChangePasswordViewModel
import com.xaarlox.keytlin.ui.screens.settings.SettingsScreen
import com.xaarlox.keytlin.ui.screens.settings.SettingsViewModel
import com.xaarlox.keytlin.ui.screens.vault.EntryDetailsScreen
import com.xaarlox.keytlin.ui.screens.vault.EntryDetailsViewModel
import com.xaarlox.keytlin.ui.screens.vault.VaultListViewModel
import com.xaarlox.keytlin.ui.screens.vault.VaultScreen

fun NavGraphBuilder.mainGraph(navController: NavController) {
    composable(Route.Vault.path) {
        val viewModel: VaultListViewModel = hiltViewModel()
        val uiState by viewModel.uiState.collectAsStateWithLifecycle()

        VaultScreen(
            uiState = uiState,
            onQueryChange = viewModel::onQueryChange,
            onSearchToggle = viewModel::onSearchToggle,
            onSortChange = viewModel::onSortChange,
            onItemClick = { id -> navController.navigate(Route.EntryDetails.create(id)) },
            onAddClick = { navController.navigate(Route.NewEntry.path) },
            onNavigateToGenerator = { navController.navigateToTab(Route.Generator) },
            onNavigateToSettings = { navController.navigateToTab(Route.Settings) }
        )
    }

    composable(Route.Generator.path) {
        val viewModel: GeneratorViewModel = hiltViewModel()
        val uiState by viewModel.uiState.collectAsStateWithLifecycle()

        GeneratorScreen(
            uiState = uiState,
            onLengthChange = viewModel::onLengthChange,
            onUppercaseChange = viewModel::onUppercaseChange,
            onLowercaseChange = viewModel::onLowercaseChange,
            onDigitsChange = viewModel::onDigitsChange,
            onSymbolsChange = viewModel::onSymbolsChange,
            onRegenerateClick = viewModel::regenerate,
            onNavigateToVault = { navController.navigateToTab(Route.Vault) },
            onNavigateToSettings = { navController.navigateToTab(Route.Settings) }
        )
    }

    composable(Route.Settings.path) { backStackEntry ->
        val viewModel: SettingsViewModel = hiltViewModel()
        val uiState by viewModel.uiState.collectAsStateWithLifecycle()

        LaunchedEffect(Unit) {
            // The status may have changed on other screens (new entries = unsent changes)
            viewModel.refresh()
            // Result of a screen opened from Settings (e.g. password changed)
            backStackEntry.savedStateHandle.remove<String>(Route.RESULT_MESSAGE)
                ?.let(viewModel::showMessage)
        }

        SettingsScreen(
            uiState = uiState,
            onNavigateToVault = { navController.navigateToTab(Route.Vault) },
            onNavigateToGenerator = { navController.navigateToTab(Route.Generator) },
            onChangePasswordClick = { navController.navigate(Route.ChangePassword.path) },
            onAutoLockClick = viewModel::onAutoLockClick,
            onAutoLockSelect = viewModel::onAutoLockSelect,
            onAutoLockDismiss = viewModel::onAutoLockDismiss,
            onLockVaultClick = {
                viewModel.lockVault()
                navController.navigate(Route.VaultLocked.path) {
                    popUpTo(0) { inclusive = true }
                }
            },
            onSyncCodeClick = viewModel::onSyncCodeClick,
            onSyncCodeDismiss = viewModel::onSyncCodeDismiss,
            onSyncCodeCopied = viewModel::onSyncCodeCopied,
            onSyncNowClick = viewModel::syncNow,
            onNewPasswordSubmit = viewModel::onNewPasswordSubmit,
            onNewPasswordInputChange = viewModel::onNewPasswordInputChange,
            onNewPasswordDismiss = viewModel::onNewPasswordDismiss,
            onMessageShown = viewModel::onMessageShown,
            backupFileName = viewModel::backupFileName,
            onBeforeFilePicker = viewModel::onBeforeFilePicker,
            onExportFileChosen = viewModel::exportTo,
            onDeleteClick = viewModel::onDeleteClick,
            onDeleteConfirm = viewModel::deleteAllData,
            onDeleteInputChange = viewModel::onDeleteInputChange,
            onDeleteDismiss = viewModel::onDeleteDismiss
        )
    }

    composable(Route.ChangePassword.path) {
        val viewModel: ChangePasswordViewModel = hiltViewModel()
        val uiState by viewModel.uiState.collectAsStateWithLifecycle()

        LaunchedEffect(uiState.isChanged) {
            if (uiState.isChanged) {
                navController.previousBackStackEntry?.savedStateHandle
                    ?.set(Route.RESULT_MESSAGE, "Master password changed")
                navController.popBackStack()
            }
        }

        ChangePasswordScreen(
            uiState = uiState,
            onCurrentPasswordChange = viewModel::onCurrentPasswordChange,
            onNewPasswordChange = viewModel::onNewPasswordChange,
            onConfirmPasswordChange = viewModel::onConfirmPasswordChange,
            onChangeClick = viewModel::changePassword,
            onBackClick = { navController.popBackStack() }
        )
    }

    composable(Route.NewEntry.path) {
        EntryDetailsDestination(navController)
    }

    composable(
        route = Route.EntryDetails.path,
        arguments = listOf(
            navArgument(Route.ARG_ENTRY_ID) { type = NavType.StringType }
        )
    ) {
        // entryId is passed to the ViewModel via SavedStateHandle
        EntryDetailsDestination(navController)
    }
}

@Composable
private fun EntryDetailsDestination(navController: NavController) {
    val viewModel: EntryDetailsViewModel = hiltViewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(uiState.isFinished) {
        if (uiState.isFinished) navController.popBackStack()
    }

    EntryDetailsScreen(
        uiState = uiState,
        onTitleChange = viewModel::onTitleChange,
        onUsernameChange = viewModel::onUsernameChange,
        onPasswordChange = viewModel::onPasswordChange,
        onUrlChange = viewModel::onUrlChange,
        onNotesChange = viewModel::onNotesChange,
        onGeneratePasswordClick = viewModel::generatePassword,
        onBackClick = { navController.popBackStack() },
        onSaveClick = viewModel::save,
        onDeleteClick = viewModel::delete,
        onErrorShown = viewModel::onErrorShown
    )
}