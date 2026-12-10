package com.xaarlox.keytlin.testutil

import com.xaarlox.keytlin.domain.crypto.AesGcmCipher
import com.xaarlox.keytlin.domain.crypto.KeyDerivationFunction
import com.xaarlox.keytlin.domain.crypto.VaultBlobCodec
import com.xaarlox.keytlin.domain.crypto.VaultCrypto
import com.xaarlox.keytlin.domain.models.KdfParams
import com.xaarlox.keytlin.domain.service.VaultSerializer
import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * Fast replacement for Argon2id (a native library that does not run in JVM unit tests).
 * SHA-256 over password, salt and parameters: deterministic and depends on every input,
 * which is all the vault logic relies on
 */
class FakeKeyDerivation : KeyDerivationFunction {
    override fun deriveKey(password: ByteArray, salt: ByteArray, params: KdfParams): ByteArray {
        val paramBytes = ByteBuffer.allocate(12)
            .putInt(params.memoryKib)
            .putInt(params.iterations)
            .putInt(params.parallelism)
            .array()
        return MessageDigest.getInstance("SHA-256").run {
            update(password)
            update(salt)
            update(paramBytes)
            digest()
        }
    }
}

/** [VaultCrypto] wired with real AES-GCM, serializer and codec, but the fast KDF */
fun testVaultCrypto(codec: VaultBlobCodec = VaultBlobCodec()) = VaultCrypto(
    kdf = FakeKeyDerivation(),
    cipher = AesGcmCipher(),
    serializer = VaultSerializer(),
    codec = codec
)