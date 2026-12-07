package com.xaarlox.keytlin.data

import com.xaarlox.keytlin.domain.models.VaultEntry
import kotlinx.coroutines.flow.Flow

/**
 * Single point of access to vault data for the presentation layer
 *
 * Reads occur via [Flow]: any data change (addition, editing,
 * deletion, locking) automatically propagates to all subscribed screens
 */
interface VaultRepository {

    val isUnlocked: Flow<Boolean>

    fun observeHasVault(): Flow<Boolean>

    fun observeEntries(): Flow<List<VaultEntry>>

    fun observeEntry(id: String): Flow<VaultEntry?>

    suspend fun getEntry(id: String): VaultEntry?

    suspend fun hasVault(): Boolean

    suspend fun createVault(masterPassword: String)

    suspend fun unlock(masterPassword: String): Boolean

    fun lock()

    suspend fun saveEntry(entry: VaultEntry)

    suspend fun deleteEntry(id: String)

    /**
     * Downloads the encrypted vault by sync code and replaces the local one with it.
     * The vault stays locked: it is opened with the master password afterwards
     */
    suspend fun restoreFromSyncCode(code: String): RestoreResult

    /**
     * Two-way synchronization with the server (requires an unlocked vault):
     * registers the vault on the first call, uploads local changes,
     * and merges entries if another device has uploaded a newer version
     */
    suspend fun sync(): SyncResult

    /** Sync code and status for the settings screen */
    suspend fun getSyncInfo(): SyncInfo

    /**
     * Re-encrypts the vault with a key derived from [newPassword] and a new salt.
     * If the device is bound to the server, other devices' changes are synced in first
     * (they are encrypted with the old key), and the re-encrypted vault is uploaded afterwards
     */
    suspend fun changeMasterPassword(
        currentPassword: String,
        newPassword: String
    ): ChangePasswordResult
}

class VaultLockedException : IllegalStateException("Vault is locked")

enum class SyncResult {
    SYNCED,
    LOCKED,
    NETWORK_ERROR,
    SERVER_ERROR,

    /** The vault was deleted from the server; the device is unbound, the next sync gets a new code */
    VAULT_NOT_ON_SERVER,

    /** The server version cannot be decrypted with the current key (different master password) */
    CANNOT_DECRYPT,

    /** Other devices kept uploading during every retry */
    TOO_MANY_CONFLICTS
}

enum class ChangePasswordResult {
    SUCCESS,
    WRONG_PASSWORD,
    LOCKED,

    /** Bound to the server but could not sync first (offline): changing now would lose changes */
    SYNC_REQUIRED
}

enum class RestoreResult {
    SUCCESS,
    NOT_FOUND,

    /** The code exists, but nothing has been uploaded to it yet */
    EMPTY_VAULT,
    NETWORK_ERROR,
    INVALID_DATA
}

class SyncInfo(
    /** null until the first successful registration on the server */
    val syncCode: String?,
    val lastSyncedAt: Long?,
    val hasPendingChanges: Boolean
) {
    override fun toString() =
        "SyncInfo(hasCode=${syncCode != null}, lastSyncedAt=$lastSyncedAt, hasPendingChanges=$hasPendingChanges)"
}