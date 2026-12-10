package com.xaarlox.keytlin.domain.crypto

import com.xaarlox.keytlin.domain.models.EncryptedPayload
import com.xaarlox.keytlin.domain.models.EncryptedVault
import com.xaarlox.keytlin.domain.models.KdfParams
import com.xaarlox.keytlin.domain.models.VaultHeader
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.nio.ByteBuffer

class VaultBlobCodecTest {

    private val codec = VaultBlobCodec()

    private val vault = EncryptedVault(
        header = VaultHeader(salt = ByteArray(16) { it.toByte() }, kdfParams = KdfParams()),
        payload = EncryptedPayload(
            iv = ByteArray(12) { 1 },
            ciphertext = ByteArray(100) { 2 },
            authTag = ByteArray(16) { 3 }
        )
    )

    @Test
    fun encode_thenDecode_returnsSameVault() {
        assertEquals(vault, codec.decode(codec.encode(vault)))
    }

    @Test
    fun encode_startsWithHeaderBytes() {
        // The same bytes are used as AES-GCM AAD, so they must match the stored header exactly
        val header = codec.headerBytes(vault.header)

        assertArrayEquals(header, codec.encode(vault).copyOfRange(0, header.size))
    }

    @Test
    fun decode_rejectsForeignFile() {
        val notAVault = "PK\u0003\u0004 this is a zip file".toByteArray()

        assertInvalid(notAVault)
    }

    @Test
    fun decode_rejectsUnsupportedVersion() {
        val bytes = codec.encode(vault)
        ByteBuffer.wrap(bytes).putInt(VERSION_OFFSET, VaultHeader.CURRENT_VERSION + 1)

        assertInvalid(bytes)
    }

    @Test
    fun decode_rejectsTruncatedData() {
        val bytes = codec.encode(vault)

        assertInvalid(bytes.copyOf(bytes.size - 1))
    }

    @Test
    fun decode_rejectsTrailingBytes() {
        assertInvalid(codec.encode(vault) + 0)
    }

    @Test
    fun decode_rejectsUnsafeKdfParameters() {
        // A tampered backup must not make the device run Argon2id with absurd parameters
        listOf(
            KdfParams(memoryKib = 1),
            KdfParams(iterations = 0),
            KdfParams(parallelism = 1000),
            KdfParams(memoryKib = Int.MAX_VALUE)
        ).forEach { params ->
            val withParams = EncryptedVault(
                VaultHeader(salt = vault.header.salt, kdfParams = params),
                vault.payload
            )
            assertInvalid(codec.encode(withParams))
        }
    }

    @Test
    fun decode_rejectsOversizedLengthField() {
        val hugeSalt = EncryptedVault(VaultHeader(salt = ByteArray(1000)), vault.payload)

        assertInvalid(codec.encode(hugeSalt))
    }

    private fun assertInvalid(bytes: ByteArray) {
        assertThrows(InvalidVaultFormatException::class.java) { codec.decode(bytes) }
    }

    private companion object {
        const val VERSION_OFFSET = 4 // right after the "KTLN" magic
    }
}