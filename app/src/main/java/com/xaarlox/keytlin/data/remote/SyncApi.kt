package com.xaarlox.keytlin.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path

/**
 * Keytlin sync server REST API (server/app/routes/vaults.py)
 *
 * The server stores only the encrypted blob (KTLN format) and its version number.
 * The blob is transferred in JSON as a standard Base64 string
 */
interface SyncApi {

    /** Registers a new vault: the server returns the token (sync code) and version 0 */
    @POST("api/vaults")
    suspend fun register(): VaultCreatedDto

    /** @throws retrofit2.HttpException 404 if there is no vault with this token */
    @GET("api/vaults/{token}")
    suspend fun get(@Path("token") token: String): VaultDto

    /**
     * Optimistic locking: succeeds only if [VaultUpdateDto.baseVersion] equals the server version.
     * @throws retrofit2.HttpException 409 with [VersionConflictDto] in the body otherwise
     */
    @PUT("api/vaults/{token}")
    suspend fun update(@Path("token") token: String, @Body body: VaultUpdateDto): VaultUpdatedDto

    /** 204 on success, 404 if there is no such vault (Response: the status is checked manually) */
    @DELETE("api/vaults/{token}")
    suspend fun delete(@Path("token") token: String): Response<Unit>
}

@Serializable
data class VaultCreatedDto(
    @SerialName("token") val token: String,
    @SerialName("version") val version: Long
)

@Serializable
data class VaultDto(
    @SerialName("token") val token: String,
    /** null until the first upload after registration */
    @SerialName("blob") val blob: String? = null,
    @SerialName("version") val version: Long
)

@Serializable
data class VaultUpdateDto(
    @SerialName("blob") val blob: String,
    @SerialName("base_version") val baseVersion: Long
)

@Serializable
data class VaultUpdatedDto(
    @SerialName("version") val version: Long
)

@Serializable
data class VersionConflictDto(
    @SerialName("code") val code: String,
    @SerialName("current_version") val currentVersion: Long
)