package com.xaarlox.keytlin.testutil

import com.xaarlox.keytlin.data.local.StoredVault
import com.xaarlox.keytlin.data.local.SyncState
import com.xaarlox.keytlin.data.local.SyncStateLocalDataSource
import com.xaarlox.keytlin.data.local.VaultLocalDataSource
import com.xaarlox.keytlin.domain.models.EncryptedVault
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** Room replacement: keeps only the encrypted vault, exactly like the real database */
class InMemoryVaultLocalDataSource : VaultLocalDataSource {
    private val stored = MutableStateFlow<StoredVault?>(null)
    private var version = 0L

    override fun observeHasVault(): Flow<Boolean> = stored.map { it != null }

    override suspend fun hasVault(): Boolean = stored.value != null

    override suspend fun load(): StoredVault? = stored.value

    override suspend fun save(vault: EncryptedVault): Long {
        version++
        stored.value = StoredVault(vault, version, updatedAt = version)
        return version
    }

    override suspend fun clear() {
        stored.value = null
    }
}

class InMemorySyncStateLocalDataSource : SyncStateLocalDataSource {
    var state: SyncState? = null

    override suspend fun get(): SyncState? = state

    override suspend fun save(state: SyncState) {
        this.state = state
    }

    override suspend fun markSynced(serverVersion: Long, syncedLocalVersion: Long, syncedAt: Long) {
        state = state?.copy(
            serverVersion = serverVersion,
            syncedLocalVersion = syncedLocalVersion,
            lastSyncedAt = syncedAt
        )
    }

    override suspend fun clear() {
        state = null
    }
}