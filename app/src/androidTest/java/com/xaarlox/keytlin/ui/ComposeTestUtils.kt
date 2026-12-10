package com.xaarlox.keytlin.ui

import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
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

/*
 * Masking is checked on what the field displays, not on SemanticsProperties.Password:
 * that key only marks a password-type field and stays set after "Show password".
 * EditableText holds the displayed (visually transformed) text, InputText the raw value
 */

private fun displayedText(node: SemanticsNode): String? =
    node.config.getOrNull(SemanticsProperties.EditableText)?.text

/** The field holds [secret] but displays it masked (bullets of the same length) */
fun isMasked(secret: String): SemanticsMatcher =
    SemanticsMatcher("displays '$secret' masked") { node ->
        val shown = displayedText(node)
        shown != null && shown.length == secret.length && shown != secret
    }

/** The field displays [secret] as plain text */
fun isRevealed(secret: String): SemanticsMatcher =
    SemanticsMatcher("displays '$secret' as plain text") { node ->
        displayedText(node) == secret
    }