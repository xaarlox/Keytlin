package com.xaarlox.keytlin.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule

/** Argon2id with 64 MiB runs for up to a few seconds on slower phones */
const val CRYPTO_TIMEOUT_MS = 15_000L

/** Waits until a node with exactly this text appears (e.g. after unlocking the vault) */
fun ComposeTestRule.waitForText(text: String, timeoutMillis: Long = CRYPTO_TIMEOUT_MS) {
    waitUntil(timeoutMillis) {
        onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }
}

/** Waits until no node shows this text anymore (e.g. after leaving a screen) */
fun ComposeTestRule.waitUntilGone(text: String, timeoutMillis: Long = CRYPTO_TIMEOUT_MS) {
    waitUntil(timeoutMillis) {
        onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty()
    }
}

/** A text field whose content is masked with bullets */
val isPasswordField: SemanticsMatcher = SemanticsMatcher.keyIsDefined(SemanticsProperties.Password)

/** A text field whose content is shown as plain text */
val isNotPasswordField: SemanticsMatcher =
    SemanticsMatcher.keyNotDefined(SemanticsProperties.Password)