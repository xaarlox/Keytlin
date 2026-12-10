package com.xaarlox.keytlin.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.xaarlox.keytlin.MainActivity
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * End-to-end flows through the real app: navigation, view models, repository, Argon2id and AES-GCM.
 * Only the database is replaced (in memory, see InMemoryDatabaseModule), so every test starts
 * from the welcome screen and the vault already on the phone stays untouched
 */
@HiltAndroidTest
class VaultFlowTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    @Test
    fun createVault_rejectsShortAndMismatchedPasswords() {
        composeRule.onNodeWithText("Create New Vault").performClick()

        typeInto("Master Password", "short")
        typeInto("Confirm Password", "short")
        composeRule.onNodeWithText("Create").performClick()
        composeRule.onNodeWithText("Use at least 8 characters").assertIsDisplayed()

        clear("Master Password")
        clear("Confirm Password")
        typeInto("Master Password", MASTER_PASSWORD)
        typeInto("Confirm Password", "$MASTER_PASSWORD!")
        composeRule.onNodeWithText("Create").performClick()
        composeRule.onNodeWithText("Passwords do not match").assertIsDisplayed()
    }

    @Test
    fun createVault_addEntry_lock_andUnlockWithMasterPassword() {
        createVault()
        addEntry(title = "GitHub", username = "octocat", password = ENTRY_PASSWORD)

        composeRule.onNodeWithText("GitHub").assertIsDisplayed()
        composeRule.onNodeWithText("octocat").assertIsDisplayed()

        // Lock from Settings: decrypted data must disappear
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.onNodeWithText("Lock Vault Now").performClick()
        composeRule.waitForText("Vault Locked")
        composeRule.onNodeWithText("GitHub").assertDoesNotExist()

        // Wrong password keeps the vault locked
        typeInto("Master Password", "not my password")
        composeRule.onNodeWithText("Unlock").performClick()
        composeRule.waitForText("Incorrect password")

        // Correct password decrypts the saved entry again
        clear("Master Password")
        typeInto("Master Password", MASTER_PASSWORD)
        composeRule.onNodeWithText("Unlock").performClick()
        composeRule.waitForText("GitHub")
        composeRule.onNodeWithText("octocat").assertIsDisplayed()
    }

    @Test
    fun searchFiltersEntries_andDeletedEntryDisappears() {
        createVault()
        addEntry(title = "GitHub", username = "octocat", password = ENTRY_PASSWORD)
        addEntry(title = "Mail", username = "me@example.com", password = "$ENTRY_PASSWORD-2")

        composeRule.onNodeWithContentDescription("Search").performClick()
        composeRule.onNode(hasSetTextAction() and hasText("Search")).performTextInput("git")
        composeRule.waitUntilGone("Mail")
        composeRule.onNodeWithText("GitHub").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Close search").performClick()
        composeRule.waitForText("Mail")

        composeRule.onNodeWithText("GitHub").performClick()
        composeRule.waitForText("Delete Entry")
        composeRule.onNodeWithText("Delete Entry").performScrollTo().performClick()

        composeRule.waitUntilGone("GitHub")
        composeRule.onNodeWithText("Mail").assertIsDisplayed()
    }

    private fun createVault() {
        composeRule.onNodeWithText("Create New Vault").performClick()
        typeInto("Master Password", MASTER_PASSWORD)
        typeInto("Confirm Password", MASTER_PASSWORD)
        composeRule.onNodeWithText("Create").performClick()
        composeRule.waitForText("Your vault is empty")
    }

    private fun addEntry(title: String, username: String, password: String) {
        composeRule.onNodeWithContentDescription("Add new item").performClick()
        composeRule.waitForText("New Entry")
        typeInto("Website/App Name", title)
        typeInto("Username/Email", username)
        typeInto("Password", password)
        composeRule.onNodeWithContentDescription("Save").performClick()
        // Back on the list once the entry is encrypted and stored
        composeRule.waitUntilGone("New Entry")
        composeRule.waitForText(title)
    }

    private fun typeInto(label: String, text: String) {
        composeRule.onNode(hasSetTextAction() and hasText(label)).performTextInput(text)
    }

    private fun clear(label: String) {
        composeRule.onNode(hasSetTextAction() and hasText(label)).performTextClearance()
    }

    private companion object {
        const val MASTER_PASSWORD = "correct horse battery staple"

        // Random enough not to be in Have I Been Pwned, so no breach warning pops up
        const val ENTRY_PASSWORD = "Kt7#vQ2!mZ9@wL4x"
    }
}