package com.xaarlox.keytlin.ui.screens.auth

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xaarlox.keytlin.ui.isMasked
import com.xaarlox.keytlin.ui.isRevealed
import com.xaarlox.keytlin.ui.theme.KeytlinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Create-vault and lock screens in isolation: state in, callbacks out */
@RunWith(AndroidJUnit4::class)
class AuthScreensTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun createVault_passesTypedPasswordsAndCreateClick() {
        var master by mutableStateOf("")
        var confirm by mutableStateOf("")
        var createClicked = false
        composeRule.setContent {
            KeytlinTheme {
                CreateVaultScreen(
                    masterPassword = master,
                    onMasterPasswordChange = { master = it },
                    confirmPassword = confirm,
                    onConfirmPasswordChange = { confirm = it },
                    errorText = null,
                    onCreateClick = { createClicked = true }
                )
            }
        }

        composeRule.onNodeWithText("Master Password").performTextInput("first-pass")
        composeRule.onNodeWithText("Confirm Password").performTextInput("second-pass")
        composeRule.onNodeWithText("Create").performClick()

        assertEquals("first-pass", master)
        assertEquals("second-pass", confirm)
        assertTrue(createClicked)
    }

    @Test
    fun createVault_showsWarningAndError() {
        composeRule.setContent {
            KeytlinTheme {
                CreateVaultScreen(
                    masterPassword = "a",
                    onMasterPasswordChange = {},
                    confirmPassword = "b",
                    onConfirmPasswordChange = {},
                    errorText = "Passwords do not match",
                    onCreateClick = {}
                )
            }
        }

        composeRule.onNodeWithText("Master Password cannot be recovered if lost.")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Passwords do not match").assertIsDisplayed()
    }

    @Test
    fun lockedScreen_masksPasswordUntilRevealed() {
        composeRule.setContent {
            KeytlinTheme {
                VaultLockedScreen(
                    password = SECRET,
                    onPasswordChange = {},
                    isError = false,
                    onUnlockClick = {}
                )
            }
        }

        composeRule.onNode(hasSetTextAction()).assert(isMasked(SECRET))

        composeRule.onNodeWithContentDescription("Show password").performClick()
        composeRule.onNode(hasSetTextAction()).assert(isRevealed(SECRET))

        composeRule.onNodeWithContentDescription("Hide password").performClick()
        composeRule.onNode(hasSetTextAction()).assert(isMasked(SECRET))
    }

    @Test
    fun lockedScreen_showsErrorOnlyAfterWrongPassword() {
        var isError by mutableStateOf(false)
        var unlockClicks = 0
        composeRule.setContent {
            KeytlinTheme {
                VaultLockedScreen(
                    password = "wrong",
                    onPasswordChange = {},
                    isError = isError,
                    onUnlockClick = { unlockClicks++ }
                )
            }
        }

        composeRule.onNodeWithText("Incorrect password").assertDoesNotExist()

        composeRule.onNodeWithText("Unlock").performClick()
        isError = true

        composeRule.onNodeWithText("Incorrect password").assertIsDisplayed()
        assertEquals(1, unlockClicks)
    }

    private companion object {
        const val SECRET = "s3cret-master"
    }
}