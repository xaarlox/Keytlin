package com.xaarlox.keytlin.data.remote

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import retrofit2.HttpException
import java.io.IOException
import kotlin.io.encoding.Base64

/** Vault record on the server: encrypted blob and its version */
class RemoteVault(
    /** null right after registration, until the first upload */
    val blob: ByteArray?,
    val version: Long
)

/** Result of uploading a new vault version */
sealed interface UploadResult {
    /** Written; [version] is the new server version */
    data class Success(val version: Long) : UploadResult

    /** Another device has already uploaded a newer version: download, merge and retry */
    data class Conflict(val currentVersion: Long) : UploadResult

    /** There is no vault with this token on the server (it was deleted) */
    data object NotFound : UploadResult
}

/** The server answered with an unexpected HTTP status (5xx, 4xx other than 404/409) */
class SyncServerException(val code: Int, cause: Throwable? = null) :
    IOException("Sync server responded with HTTP $code", cause)

/**
 * Remote data source (sync server, /api/vaults/).
 * The server stores only encrypted bytes and the version number
 *
 * All methods throw [IOException] when the server is unreachable
 * and [SyncServerException] (also an IOException) for unexpected responses
 */
interface SyncRemoteDataSource {

    /** Creates an empty vault record on the server and returns its token (sync code) */
    suspend fun register(): String

    /** @return the vault, or null if there is no vault with this token */
    suspend fun download(token: String): RemoteVault?

    suspend fun upload(token: String, blob: ByteArray, baseVersion: Long): UploadResult

    /** Deletes the vault from the server; a vault that is already gone counts as deleted */
    suspend fun delete(token: String)
}

/** Implementation over the REST API via Retrofit */
class RetrofitSyncRemoteDataSource(
    private val api: SyncApi,
    private val json: Json
) : SyncRemoteDataSource {

    override suspend fun register(): String = call { api.register().token }

    override suspend fun download(token: String): RemoteVault? = try {
        val dto = api.get(token)
        RemoteVault(blob = dto.blob?.let(::decodeBlob), version = dto.version)
    } catch (e: HttpException) {
        if (e.code() == HTTP_NOT_FOUND) null else throw SyncServerException(e.code(), e)
    } catch (e: SerializationException) {
        throw SyncServerException(HTTP_OK, e)
    }

    override suspend fun upload(token: String, blob: ByteArray, baseVersion: Long): UploadResult =
        try {
            val dto = api.update(token, VaultUpdateDto(Base64.encode(blob), baseVersion))
            UploadResult.Success(dto.version)
        } catch (e: HttpException) {
            when (e.code()) {
                HTTP_NOT_FOUND -> UploadResult.NotFound
                HTTP_CONFLICT -> UploadResult.Conflict(parseConflict(e))
                else -> throw SyncServerException(e.code(), e)
            }
        } catch (e: SerializationException) {
            throw SyncServerException(HTTP_OK, e)
        }

    override suspend fun delete(token: String) {
        val response = api.delete(token)
        if (!response.isSuccessful && response.code() != HTTP_NOT_FOUND) {
            throw SyncServerException(response.code())
        }
    }

    private inline fun <T> call(block: () -> T): T = try {
        block()
    } catch (e: HttpException) {
        throw SyncServerException(e.code(), e)
    } catch (e: SerializationException) {
        throw SyncServerException(HTTP_OK, e)
    }

    private fun decodeBlob(value: String): ByteArray = try {
        Base64.decode(value)
    } catch (e: IllegalArgumentException) {
        throw SyncServerException(HTTP_OK, e)
    }

    /** 409 body: {"detail": ..., "code": "version_conflict", "current_version": N} */
    private fun parseConflict(e: HttpException): Long {
        val body = e.response()?.errorBody()?.string()
            ?: throw SyncServerException(e.code(), e)
        return try {
            json.decodeFromString<VersionConflictDto>(body).currentVersion
        } catch (parseError: SerializationException) {
            throw SyncServerException(e.code(), parseError)
        }
    }

    private companion object {
        const val HTTP_OK = 200
        const val HTTP_NOT_FOUND = 404
        const val HTTP_CONFLICT = 409
    }
}