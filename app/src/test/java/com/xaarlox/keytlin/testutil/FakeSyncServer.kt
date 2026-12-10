package com.xaarlox.keytlin.testutil

import com.xaarlox.keytlin.data.remote.RemoteVault
import com.xaarlox.keytlin.data.remote.SyncRemoteDataSource
import com.xaarlox.keytlin.data.remote.UploadResult
import java.io.IOException
import java.util.UUID

/**
 * In-memory sync server with the same contract as server/app/routes/vaults.py:
 * UUID tokens, a version per vault and optimistic locking on upload (409 on a stale base version).
 * One instance can be shared by several repositories to simulate several devices
 */
class FakeSyncServer : SyncRemoteDataSource {

    private class Record(var blob: ByteArray?, var version: Long)

    private val vaults = mutableMapOf<String, Record>()

    /** When true, every call fails as if the device were offline */
    var offline = false

    /** Runs once right before the next upload is applied: lets a test sneak in another device */
    var beforeNextUpload: (suspend () -> Unit)? = null

    var uploadCount = 0
        private set

    fun blobOf(token: String): ByteArray? = vaults[token]?.blob

    fun versionOf(token: String): Long? = vaults[token]?.version

    fun deleteOnServer(token: String) {
        vaults.remove(token)
    }

    override suspend fun register(): String {
        checkOnline()
        val token = UUID.randomUUID().toString()
        vaults[token] = Record(blob = null, version = 0)
        return token
    }

    override suspend fun download(token: String): RemoteVault? {
        checkOnline()
        val record = vaults[token] ?: return null
        return RemoteVault(record.blob?.copyOf(), record.version)
    }

    override suspend fun upload(token: String, blob: ByteArray, baseVersion: Long): UploadResult {
        checkOnline()
        beforeNextUpload?.let { hook ->
            beforeNextUpload = null
            hook()
        }
        val record = vaults[token] ?: return UploadResult.NotFound
        if (record.version != baseVersion) return UploadResult.Conflict(record.version)
        record.blob = blob.copyOf()
        record.version++
        uploadCount++
        return UploadResult.Success(record.version)
    }

    override suspend fun delete(token: String) {
        checkOnline()
        vaults.remove(token)
    }

    private fun checkOnline() {
        if (offline) throw IOException("offline")
    }
}