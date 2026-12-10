package com.xaarlox.keytlin.ui.screens.vault

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xaarlox.keytlin.domain.models.VaultEntry
import com.xaarlox.keytlin.domain.service.PasswordStrengthEvaluator
import com.xaarlox.keytlin.ui.isMasked
import com.xaarlox.keytlin.ui.theme.KeytlinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Vault list and entry details screens in isolation: state in, callbacks out */
@RunWith(AndroidJUnit4::class)
class VaultScreensTest {

    @get:Rule
    val composeRule = createComposeRule()

    // Vault list

    @Test
    fun vaultList_showsEntries_andReportsClickedId() {
        var clickedId: String? = null
        setVaultScreen(
            VaultListUiState(entries = listOf(GITHUB, MAIL), isLoading = false),
            onItemClick = { clickedId = it })

        composeRule.onNodeWithText("GitHub").assertIsDisplayed()
        composeRule.onNodeWithText("octocat").assertIsDisplayed()
        composeRule.onNodeWithText("Mail").assertIsDisplayed()

        composeRule.onNodeWithText("Mail").performClick()

        assertEquals(MAIL.id, clickedId)
    }

    @Test
    fun vaultList_emptyVault_showsHint() {
        setVaultScreen(VaultListUiState(isLoading = false))

        composeRule.onNodeWithText("Your vault is empty").assertIsDisplayed()
    }

    @Test
    fun vaultList_searchWithoutResults_showsNothingFound() {
        setVaultScreen(VaultListUiState(query = "zzz", isSearchActive = true, isLoading = false))

        composeRule.onNodeWithText("Nothing found").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Close search").assertIsDisplayed()
    }

    @Test
    fun vaultList_addButton_opensNewEntry() {
        var addClicked = false
        setVaultScreen(VaultListUiState(isLoading = false), onAddClick = { addClicked = true })

        composeRule.onNodeWithContentDescription("Add new item").performClick()

        assertTrue(addClicked)
    }

    // Entry details

    @Test
    fun newEntry_hasNoDeleteButton_andPasswordIsMasked() {
        setEntryScreen(EntryDetailsUiState(password = "s3cret-Pa55"))

        composeRule.onNodeWithText("New Entry").assertIsDisplayed()
        composeRule.onNodeWithText("Delete Entry").assertDoesNotExist()
        composeRule.onNode(hasSetTextAction() and hasText("Password"))
            .assert(isMasked("s3cret-Pa55"))
    }

    @Test
    fun existingEntry_showsTitleAndDeleteButton() {
        var deleteClicked = false
        setEntryScreen(
            EntryDetailsUiState(title = "GitHub", username = "octocat", isEditing = true),
            onDeleteClick = { deleteClicked = true }
        )

        composeRule.onNodeWithText("Delete Entry").performScrollTo().performClick()

        assertTrue(deleteClicked)
    }

    @Test
    fun entryForm_passesInputAndSave() {
        var username = ""
        var saveClicked = false
        setEntryScreen(
            EntryDetailsUiState(),
            onUsernameChange = { username = it },
            onSaveClick = { saveClicked = true }
        )

        composeRule.onNodeWithText("Username/Email").performTextInput("octocat")
        composeRule.onNodeWithContentDescription("Save").performClick()

        assertEquals("octocat", username)
        assertTrue(saveClicked)
    }

    @Test
    fun entryForm_showsTitleValidationError() {
        setEntryScreen(EntryDetailsUiState(titleError = "Title is required"))

        composeRule.onNodeWithText("Title is required").assertIsDisplayed()
    }

    @Test
    fun breachedPassword_showsWarningWithBothChoices() {
        var saveClicked = false
        var generateClicked = false
        setEntryScreen(
            EntryDetailsUiState(
                password = "password",
                analysis = PasswordStrengthEvaluator().analyze("password"),
                passwordBreach = PasswordBreachStatus.Breached(occurrences = 9_545_824)
            ),
            onSaveClick = { saveClicked = true },
            onGeneratePasswordClick = { generateClicked = true }
        )

        composeRule.onNodeWithText("Password Breached").assertIsDisplayed()

        composeRule.onNodeWithText("Save Anyway").performScrollTo().performClick()
        composeRule.onNodeWithText("Change Password").performScrollTo().performClick()

        assertTrue(saveClicked)
        assertTrue(generateClicked)
    }

    private fun setVaultScreen(
        state: VaultListUiState,
        onItemClick: (String) -> Unit = {},
        onAddClick: () -> Unit = {}
    ) {
        composeRule.setContent {
            KeytlinTheme {
                VaultScreen(
                    uiState = state,
                    onQueryChange = {},
                    onSearchToggle = {},
                    onSortChange = {},
                    onItemClick = onItemClick,
                    onAddClick = onAddClick,
                    onNavigateToGenerator = {},
                    onNavigateToSettings = {}
                )
            }
        }
    }

    private fun setEntryScreen(
        state: EntryDetailsUiState,
        onUsernameChange: (String) -> Unit = {},
        onGeneratePasswordClick: () -> Unit = {},
        onSaveClick: () -> Unit = {},
        onDeleteClick: () -> Unit = {}
    ) {
        composeRule.setContent {
            KeytlinTheme {
                EntryDetailsScreen(
                    uiState = state,
                    onTitleChange = {},
                    onUsernameChange = onUsernameChange,
                    onPasswordChange = {},
                    onUrlChange = {},
                    onNotesChange = {},
                    onGeneratePasswordClick = onGeneratePasswordClick,
                    onBackClick = {},
                    onSaveClick = onSaveClick,
                    onDeleteClick = onDeleteClick,
                    onErrorShown = {}
                )
            }
        }
    }

    private companion object {
        val GITHUB = VaultEntry(id = "1", title = "GitHub", username = "octocat", password = "pw1")
        val MAIL =
            VaultEntry(id = "2", title = "Mail", username = "me@example.com", password = "pw2")
    }
}