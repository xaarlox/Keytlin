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

    /**
     * Continues synchronization after [SyncResult.PASSWORD_CHANGED]: derives the key from
     * the password set on another device, re-encrypts this device's vault with it
     * and merges. From then on this device is unlocked with the new password
     */
    suspend fun syncWithNewPassword(newPassword: String): SyncResult

    /** Sync code and status for the settings screen */
    suspend fun getSyncInfo(): SyncInfo

    /**
     * The encrypted vault in KTLN format (the same bytes as on the server) for a backup file.
     * Opens only with the master password. null if there is no vault
     */
    suspend fun exportBackup(): ByteArray?

    /**
     * Replaces the local vault with one from a backup file. The vault stays locked
     * and is no longer bound to the sync server (the backup may be from another server)
     */
    suspend fun importBackup(bytes: ByteArray): ImportResult

    /**
     * Deletes the vault and sync state from the device after checking the master password;
     * with [deleteFromServer] also the server copy (first, so a failure leaves everything intact).
     * The vault is locked afterwards and the app returns to the welcome screen
     */
    suspend fun deleteAllData(password: String, deleteFromServer: Boolean): DeleteResult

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

    /** The server version cannot be decrypted (corrupted or not from this vault) */
    CANNOT_DECRYPT,

    /** The master password was changed on another device: ask for it, then [VaultRepository.syncWithNewPassword] */
    PASSWORD_CHANGED,

    /** [VaultRepository.syncWithNewPassword] got a password that does not open the server version */
    WRONG_PASSWORD,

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

enum class DeleteResult {
    SUCCESS,
    WRONG_PASSWORD,
    LOCKED,

    /** The server copy could not be deleted; nothing was deleted on the device either */
    NETWORK_ERROR
}

enum class ImportResult {
    SUCCESS,

    /** Not a Keytlin backup, or an unsupported format version */
    INVALID_FILE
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