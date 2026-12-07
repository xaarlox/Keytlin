package com.xaarlox.keytlin.data

import com.xaarlox.keytlin.data.local.SyncState
import com.xaarlox.keytlin.data.local.SyncStateLocalDataSource
import com.xaarlox.keytlin.data.local.VaultLocalDataSource
import com.xaarlox.keytlin.data.remote.SyncRemoteDataSource
import com.xaarlox.keytlin.data.remote.SyncServerException
import com.xaarlox.keytlin.data.remote.UploadResult
import com.xaarlox.keytlin.domain.crypto.InvalidVaultFormatException
import com.xaarlox.keytlin.domain.crypto.VaultBlobCodec
import com.xaarlox.keytlin.domain.crypto.VaultCrypto
import com.xaarlox.keytlin.domain.models.EncryptedVault
import com.xaarlox.keytlin.domain.models.Vault
import com.xaarlox.keytlin.domain.models.VaultEntry
import com.xaarlox.keytlin.domain.models.VaultHeader
import com.xaarlox.keytlin.domain.service.VaultMerger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.security.MessageDigest

/**
 * Unlocked in-memory vault: decrypted content + key derived from the master password.
 * The key is retained for the session to avoid executing slow Argon2id on every save.
 * Compared by reference (not a data class) — this is used in compareAndSet
 */
private class Session(
    val vault: Vault,
    val key: ByteArray,
    val header: VaultHeader
) {
    fun withVault(vault: Vault) = Session(vault, key, header)
    fun wipe() = key.fill(0)
}

/**
 * Vault repository
 *
 * - Read: the decrypted vault is held in [MutableStateFlow] (single source of truth),
 *   screens receive updates via Flow.
 * - Write: modification → AES-GCM encryption with session key → save to database → state update.
 *   Database first, then memory: the UI will never present data that is not on disk.
 * - Only encrypted bytes are stored in the database
 * - Sync: only encrypted bytes go to the server; conflicts are merged on the device ([sync])
 */
class DefaultVaultRepository(
    private val localDataSource: VaultLocalDataSource,
    private val syncStateDataSource: SyncStateLocalDataSource,
    private val remoteDataSource: SyncRemoteDataSource,
    private val crypto: VaultCrypto,
    private val codec: VaultBlobCodec,
    private val merger: VaultMerger,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis
) : VaultRepository {

    private val session = MutableStateFlow<Session?>(null)
    private val writeMutex = Mutex()

    override val isUnlocked: Flow<Boolean> =
        session.map { it != null }.distinctUntilChanged()

    override fun observeHasVault(): Flow<Boolean> = localDataSource.observeHasVault()

    override fun observeEntries(): Flow<List<VaultEntry>> =
        session.map { it?.vault?.activeEntries.orEmpty() }.distinctUntilChanged()

    override fun observeEntry(id: String): Flow<VaultEntry?> =
        session.map { it?.vault?.find(id) }.distinctUntilChanged()

    override suspend fun getEntry(id: String): VaultEntry? = session.value?.vault?.find(id)

    override suspend fun hasVault(): Boolean = withContext(ioDispatcher) {
        localDataSource.hasVault()
    }

    override suspend fun createVault(masterPassword: String) = withContext(ioDispatcher) {
        writeMutex.withLock {
            val header = crypto.newHeader()
            val key = crypto.deriveKey(masterPassword, header)
            val vault = Vault()

            // The new vault is not associated with any vault on the server
            syncStateDataSource.clear()
            localDataSource.clear()
            localDataSource.save(crypto.seal(vault, key, header))

            session.getAndUpdate { Session(vault, key, header) }?.wipe()
            Unit
        }
    }

    override suspend fun unlock(masterPassword: String): Boolean = withContext(ioDispatcher) {
        val stored = localDataSource.load() ?: return@withContext false
        val header = stored.encrypted.header
        val key = crypto.deriveKey(masterPassword, header)
        val vault = crypto.open(stored.encrypted, key)
        if (vault == null) {
            key.fill(0)
            return@withContext false
        }
        session.getAndUpdate { Session(vault, key, header) }?.wipe()
        true
    }

    override fun lock() {
        val previous = session.getAndUpdate { null } ?: return
        if (writeMutex.tryLock()) {
            try {
                previous.wipe()
            } finally {
                writeMutex.unlock()
            }
        }
    }

    override suspend fun saveEntry(entry: VaultEntry) = mutate { vault ->
        if (vault.find(entry.id) == null) vault.withEntry(entry) else vault.withUpdated(entry)
    }

    override suspend fun deleteEntry(id: String) =
        mutate { vault -> vault.withDeleted(id, clock()) }

    override suspend fun restoreFromSyncCode(code: String): RestoreResult =
        withContext(ioDispatcher) {
            // The server issues UUIDs; anything else cannot be a sync code (and would get a 422)
            val token = code.trim().lowercase()
            if (!SYNC_CODE_PATTERN.matches(token)) return@withContext RestoreResult.NOT_FOUND

            val remote = try {
                remoteDataSource.download(token)
            } catch (e: IOException) {
                return@withContext RestoreResult.NETWORK_ERROR
            } ?: return@withContext RestoreResult.NOT_FOUND

            val blob = remote.blob ?: return@withContext RestoreResult.EMPTY_VAULT
            val encrypted = try {
                codec.decode(blob)
            } catch (e: InvalidVaultFormatException) {
                return@withContext RestoreResult.INVALID_DATA
            }

            writeMutex.withLock {
                session.getAndUpdate { null }?.wipe()
                localDataSource.clear()
                val localVersion = localDataSource.save(encrypted)
                syncStateDataSource.save(
                    SyncState(
                        token = token,
                        serverVersion = remote.version,
                        syncedLocalVersion = localVersion,
                        lastSyncedAt = clock()
                    )
                )
            }
            RestoreResult.SUCCESS
        }

    override suspend fun sync(): SyncResult = withContext(ioDispatcher) {
        // Under writeMutex: edits made during synchronization wait and are not lost
        writeMutex.withLock {
            val current = session.value ?: return@withLock SyncResult.LOCKED
            syncSafely(current)
        }
    }

    override suspend fun syncWithNewPassword(newPassword: String): SyncResult =
        withContext(ioDispatcher) {
            writeMutex.withLock {
                val current = session.value ?: return@withLock SyncResult.LOCKED
                val state = syncStateDataSource.get() ?: return@withLock syncSafely(current)
                try {
                    val remote = remoteDataSource.download(state.token)
                        ?: return@withLock forgetServerVault()
                    val blob = remote.blob ?: return@withLock syncSafely(current)
                    val remoteEncrypted = try {
                        codec.decode(blob)
                    } catch (e: InvalidVaultFormatException) {
                        return@withLock SyncResult.CANNOT_DECRYPT
                    }

                    // The server header (salt, KDF parameters) + the new password = the new key
                    val key = crypto.deriveKey(newPassword, remoteEncrypted.header)
                    val canOpen = try {
                        crypto.open(remoteEncrypted, key) != null
                    } catch (e: IllegalArgumentException) {
                        false
                    }
                    if (!canOpen) {
                        key.fill(0)
                        return@withLock SyncResult.WRONG_PASSWORD
                    }

                    // Re-encrypt this device's content with the new key; the regular sync
                    // below then merges it with the server version (same header now)
                    localDataSource.save(crypto.seal(current.vault, key, remoteEncrypted.header))
                    val rekeyed = Session(current.vault, key, remoteEncrypted.header)
                    if (!session.compareAndSet(current, rekeyed)) {
                        key.fill(0)
                        current.wipe()
                        return@withLock SyncResult.LOCKED
                    }
                    current.wipe()
                    syncLocked(rekeyed)
                } catch (e: SyncServerException) {
                    SyncResult.SERVER_ERROR
                } catch (e: IOException) {
                    SyncResult.NETWORK_ERROR
                }
            }
        }

    override suspend fun exportBackup(): ByteArray? = withContext(ioDispatcher) {
        localDataSource.load()?.let { codec.encode(it.encrypted) }
    }

    override suspend fun importBackup(bytes: ByteArray): ImportResult = withContext(ioDispatcher) {
        // Only the format is checked here; the password is checked on unlock (AES-GCM tag)
        val encrypted = try {
            codec.decode(bytes)
        } catch (e: InvalidVaultFormatException) {
            return@withContext ImportResult.INVALID_FILE
        }

        writeMutex.withLock {
            session.getAndUpdate { null }?.wipe()
            syncStateDataSource.clear()
            localDataSource.clear()
            localDataSource.save(encrypted)
        }
        ImportResult.SUCCESS
    }

    override suspend fun deleteAllData(password: String, deleteFromServer: Boolean): DeleteResult =
        withContext(ioDispatcher) {
            writeMutex.withLock {
                val current = session.value ?: return@withLock DeleteResult.LOCKED
                if (!matchesSessionKey(
                        password,
                        current
                    )
                ) return@withLock DeleteResult.WRONG_PASSWORD

                val state = syncStateDataSource.get()
                if (deleteFromServer && state != null) {
                    try {
                        remoteDataSource.delete(state.token)
                    } catch (e: IOException) {
                        return@withLock DeleteResult.NETWORK_ERROR
                    }
                }

                // Disk first, then memory: the screen shown after locking must see no vault
                syncStateDataSource.clear()
                localDataSource.clear()
                session.getAndUpdate { null }?.wipe()
                DeleteResult.SUCCESS
            }
        }

    override suspend fun changeMasterPassword(
        currentPassword: String,
        newPassword: String
    ): ChangePasswordResult = withContext(ioDispatcher) {
        writeMutex.withLock {
            val start = session.value ?: return@withLock ChangePasswordResult.LOCKED
            if (!matchesSessionKey(currentPassword, start)) {
                return@withLock ChangePasswordResult.WRONG_PASSWORD
            }

            // Server changes are encrypted with the old key: merge them in before re-keying,
            // otherwise they could not be decrypted afterwards and would be overwritten
            val isBound = syncStateDataSource.get() != null
            if (isBound && syncSafely(start) != SyncResult.SYNCED) {
                return@withLock ChangePasswordResult.SYNC_REQUIRED
            }
            val current = session.value ?: return@withLock ChangePasswordResult.LOCKED

            // New salt → new key; the old key is wiped from memory
            val header = crypto.newHeader()
            val key = crypto.deriveKey(newPassword, header)
            localDataSource.save(crypto.seal(current.vault, key, header))

            val rekeyed = Session(current.vault, key, header)
            if (session.compareAndSet(current, rekeyed)) {
                current.wipe()
                // If the upload fails now, the next sync uploads the re-encrypted vault
                if (isBound) syncSafely(rekeyed)
            } else {
                // Locked in the meantime: the disk already has the new encryption
                key.fill(0)
                current.wipe()
            }
            ChangePasswordResult.SUCCESS
        }
    }

    override suspend fun getSyncInfo(): SyncInfo = withContext(ioDispatcher) {
        val state = syncStateDataSource.get()
        val localVersion = localDataSource.load()?.localVersion ?: 0L
        SyncInfo(
            syncCode = state?.token,
            lastSyncedAt = state?.lastSyncedAt,
            hasPendingChanges = state == null || localVersion > state.syncedLocalVersion
        )
    }

    /**
     * Synchronization algorithm (called under [writeMutex]):
     *
     * 1. No sync state yet → register on the server (POST) and remember the token.
     * 2. Download the server version (GET).
     * 3. Server version == the one we are based on:
     *    no local changes → nothing to do; otherwise upload the local blob (PUT).
     * 4. Server version is newer (another device uploaded): decrypt it with the session key
     *    and merge entry by entry ([VaultMerger]). If the result equals the server version,
     *    simply adopt it; otherwise save the merged vault locally and upload it.
     * 5. PUT returned 409 → someone uploaded in between: repeat from step 2.
     *
     * The server only ever receives encrypted bytes; merging happens on the device
     */
    private suspend fun syncLocked(start: Session): SyncResult {
        var current = start
        var state = syncStateDataSource.get() ?: registerOnServer()

        repeat(MAX_SYNC_ATTEMPTS) {
            val stored = localDataSource.load() ?: return SyncResult.LOCKED
            val hasLocalChanges = stored.localVersion > state.syncedLocalVersion
            val remote = remoteDataSource.download(state.token) ?: return forgetServerVault()

            val upload: EncryptedVault
            val uploadLocalVersion: Long
            val remoteBlob = remote.blob

            if (remote.version == state.serverVersion || remoteBlob == null) {
                if (!hasLocalChanges && remote.version == state.serverVersion) {
                    syncStateDataSource.markSynced(remote.version, stored.localVersion, clock())
                    return SyncResult.SYNCED
                }
                state = state.copy(serverVersion = remote.version)
                upload = stored.encrypted
                uploadLocalVersion = stored.localVersion
            } else {
                // Not a Keytlin vault, corrupted content or a different key → cannot merge
                val remoteEncrypted = try {
                    codec.decode(remoteBlob)
                } catch (e: InvalidVaultFormatException) {
                    return SyncResult.CANNOT_DECRYPT
                }
                val remoteVault = try {
                    crypto.open(remoteEncrypted, current.key)
                } catch (e: IllegalArgumentException) {
                    null // decrypted, but the content is not a valid vault JSON
                } ?: return if (remoteEncrypted.header != current.header) {
                    // Different salt/KDF parameters: re-encrypted with a new master password
                    SyncResult.PASSWORD_CHANGED
                } else {
                    SyncResult.CANNOT_DECRYPT
                }

                val merged =
                    if (hasLocalChanges) merger.merge(current.vault, remoteVault) else remoteVault

                if (merged.entries.toSet() == remoteVault.entries.toSet()) {
                    // Nothing new on this device: take the server version as is, no upload
                    val localVersion = localDataSource.save(remoteEncrypted)
                    replaceSession(current, remoteVault) ?: return SyncResult.LOCKED
                    syncStateDataSource.markSynced(remote.version, localVersion, clock())
                    return SyncResult.SYNCED
                }

                upload = crypto.seal(merged, current.key, current.header)
                uploadLocalVersion = localDataSource.save(upload)
                current = replaceSession(current, merged) ?: return SyncResult.LOCKED
                state = state.copy(serverVersion = remote.version)
            }

            val blob = codec.encode(upload)
            when (val result = remoteDataSource.upload(state.token, blob, state.serverVersion)) {
                is UploadResult.Success -> {
                    syncStateDataSource.markSynced(result.version, uploadLocalVersion, clock())
                    return SyncResult.SYNCED
                }

                is UploadResult.Conflict -> Unit // another device was faster: download and merge again
                UploadResult.NotFound -> return forgetServerVault()
            }
        }
        return SyncResult.TOO_MANY_CONFLICTS
    }

    private suspend fun syncSafely(current: Session): SyncResult = try {
        syncLocked(current)
    } catch (e: SyncServerException) {
        SyncResult.SERVER_ERROR
    } catch (e: IOException) {
        SyncResult.NETWORK_ERROR
    }

    /** Re-derives the key from [password] and compares it with the session key in constant time */
    private fun matchesSessionKey(password: String, current: Session): Boolean {
        val derived = crypto.deriveKey(password, current.header)
        return try {
            MessageDigest.isEqual(derived, current.key)
        } finally {
            derived.fill(0)
        }
    }

    /** First synchronization: the server creates an empty record and issues the sync code */
    private suspend fun registerOnServer(): SyncState {
        val state = SyncState(
            token = remoteDataSource.register(),
            serverVersion = 0,
            syncedLocalVersion = 0,
            lastSyncedAt = null
        )
        syncStateDataSource.save(state)
        return state
    }

    /** The token no longer exists on the server: unbind, the next sync registers again */
    private suspend fun forgetServerVault(): SyncResult {
        syncStateDataSource.clear()
        return SyncResult.VAULT_NOT_ON_SERVER
    }

    /**
     * Puts the new vault content into the session.
     * @return the new session, or null if the vault was locked in the meantime (key wiped)
     */
    private fun replaceSession(current: Session, vault: Vault): Session? {
        val updated = current.withVault(vault)
        if (session.compareAndSet(current, updated)) return updated
        current.wipe()
        return null
    }

    private suspend fun mutate(transform: (Vault) -> Vault) = withContext(ioDispatcher) {
        writeMutex.withLock {
            val current = session.value ?: throw VaultLockedException()
            val updated = transform(current.vault)
            localDataSource.save(crypto.seal(updated, current.key, current.header))

            if (!session.compareAndSet(current, current.withVault(updated))) current.wipe()
        }
    }

    private companion object {
        /** How many times to retry after a 409 before giving up */
        const val MAX_SYNC_ATTEMPTS = 3

        val SYNC_CODE_PATTERN =
            Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
    }
}