package com.xaarlox.keytlin.testutil

import com.xaarlox.keytlin.data.DefaultVaultRepository
import com.xaarlox.keytlin.domain.crypto.VaultBlobCodec
import com.xaarlox.keytlin.domain.service.VaultMerger
import kotlinx.coroutines.Dispatchers

/**
 * One "phone": a real [DefaultVaultRepository] with its own local storage and sync state.
 * Devices created with the same [server] synchronize with each other
 */
class TestDevice(val server: FakeSyncServer = FakeSyncServer()) {
    val local = InMemoryVaultLocalDataSource()
    val syncState = InMemorySyncStateLocalDataSource()
    val codec = VaultBlobCodec()

    val repository = DefaultVaultRepository(
        localDataSource = local,
        syncStateDataSource = syncState,
        remoteDataSource = server,
        crypto = testVaultCrypto(codec),
        codec = codec,
        merger = VaultMerger(),
        ioDispatcher = Dispatchers.Unconfined
    )
}