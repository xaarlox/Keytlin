package com.xaarlox.keytlin.domain.crypto

import com.xaarlox.keytlin.domain.models.EncryptedPayload
import com.xaarlox.keytlin.domain.models.EncryptedVault
import com.xaarlox.keytlin.domain.models.Vault
import com.xaarlox.keytlin.domain.models.VaultEntry
import com.xaarlox.keytlin.domain.models.VaultHeader
import com.xaarlox.keytlin.testutil.testVaultCrypto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class VaultCryptoTest {

    private val crypto = testVaultCrypto()
    private val vault = Vault(
        entries = listOf(
            VaultEntry(id = "1", title = "GitHub", username = "octocat", password = "s3cret-Pa55")
        )
    )

    @Test
    fun seal_thenOpenWithSameKey_returnsOriginalVault() {
        val header = crypto.newHeader()
        val key = crypto.deriveKey(MASTER_PASSWORD, header)

        val opened = crypto.open(crypto.seal(vault, key, header), key)

        assertEquals(vault, opened)
    }

    @Test
    fun open_withWrongPassword_returnsNull() {
        val header = crypto.newHeader()
        val sealed = crypto.seal(vault, crypto.deriveKey(MASTER_PASSWORD, header), header)

        val wrongKey = crypto.deriveKey("wrong password", header)

        assertNull(crypto.open(sealed, wrongKey))
    }

    @Test
    fun open_withTamperedHeader_returnsNull() {
        // The header is not encrypted but is bound to the ciphertext as AAD:
        // e.g. lowering the KDF cost must be detected even with the correct key
        val header = crypto.newHeader()
        val key = crypto.deriveKey(MASTER_PASSWORD, header)
        val sealed = crypto.seal(vault, key, header)

        val weakerHeader = VaultHeader(
            salt = header.salt,
            kdfParams = header.kdfParams.copy(iterations = 1)
        )

        assertNull(crypto.open(EncryptedVault(weakerHeader, sealed.payload), key))
    }

    @Test
    fun open_withTamperedCiphertext_returnsNull() {
        val header = crypto.newHeader()
        val key = crypto.deriveKey(MASTER_PASSWORD, header)
        val sealed = crypto.seal(vault, key, header)

        val flipped =
            sealed.payload.ciphertext.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        val tampered = EncryptedVault(
            header,
            EncryptedPayload(sealed.payload.iv, flipped, sealed.payload.authTag)
        )

        assertNull(crypto.open(tampered, key))
    }

    @Test
    fun seal_sameVaultTwice_usesFreshIv() {
        // Reusing an IV with the same key breaks AES-GCM completely
        val header = crypto.newHeader()
        val key = crypto.deriveKey(MASTER_PASSWORD, header)

        val first = crypto.seal(vault, key, header).payload
        val second = crypto.seal(vault, key, header).payload

        assertFalse(first.iv.contentEquals(second.iv))
        assertFalse(first.ciphertext.contentEquals(second.ciphertext))
    }

    @Test
    fun newHeader_generatesRandomSalt() {
        val first = crypto.newHeader()
        val second = crypto.newHeader()

        assertEquals(VaultHeader.SALT_LENGTH, first.salt.size)
        assertFalse(first.salt.contentEquals(second.salt))
    }

    @Test
    fun sealedBytes_doNotContainPlaintext() {
        val header = crypto.newHeader()
        val key = crypto.deriveKey(MASTER_PASSWORD, header)

        val blob = VaultBlobCodec().encode(crypto.seal(vault, key, header))

        val text = String(blob, Charsets.ISO_8859_1)
        listOf("GitHub", "octocat", "s3cret-Pa55").forEach { secret ->
            assertFalse("'$secret' leaked into the blob", text.contains(secret))
        }
    }

    private companion object {
        const val MASTER_PASSWORD = "correct horse battery staple"
    }
}