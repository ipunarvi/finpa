package com.example.finpa.data.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

@Serializable
private data class DriveFileListResponse(
    val files: List<DriveFileMeta> = emptyList()
)

@Serializable
data class DriveFileMeta(
    val id: String,
    val name: String = "",
    val modifiedTime: String = "",
    val size: String = "0"
)

/**
 * Lightweight OkHttp REST client for Google Drive API v3 private appDataFolder.
 *
 * Uses ONLY the non-sensitive `drive.appdata` scope — Finpa can strictly read/write
 * its own hidden snapshot file (`finpa_sync_v1.dat`) and has zero access to any of
 * the user's personal Google Drive files.
 */
class GoogleDriveSyncClient {

    private val filesApiBase = "https://www.googleapis.com/drive/v3/files"
    private val uploadApiBase = "https://www.googleapis.com/upload/drive/v3/files"

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    suspend fun findSnapshotFile(accessToken: String): DriveFileMeta? = withContext(Dispatchers.IO) {
        val url = filesApiBase.toHttpUrl().newBuilder()
            .addQueryParameter("spaces", "appDataFolder")
            .addQueryParameter("q", "name = '$SNAPSHOT_FILE_NAME' and trashed = false")
            .addQueryParameter("fields", "files(id,name,modifiedTime,size)")
            .addQueryParameter("orderBy", "modifiedTime desc")
            .addQueryParameter("pageSize", "5")
            .build()

        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            val bodyStr = response.body.string()
            if (!response.isSuccessful) {
                throw friendlyDriveError(response.code, bodyStr)
            }
            json.decodeFromString<DriveFileListResponse>(bodyStr).files.firstOrNull()
        }
    }

    suspend fun downloadSnapshotBytes(accessToken: String, fileId: String): ByteArray = withContext(Dispatchers.IO) {
        val url = "$filesApiBase/$fileId".toHttpUrl().newBuilder()
            .addQueryParameter("alt", "media")
            .build()

        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw friendlyDriveError(response.code, response.body.string())
            }
            response.body.bytes()
        }
    }

    suspend fun uploadSnapshotBytes(
        accessToken: String,
        existingFileId: String?,
        payloadBytes: ByteArray
    ): DriveFileMeta = withContext(Dispatchers.IO) {
        val request = if (existingFileId.isNullOrBlank()) {
            val url = uploadApiBase.toHttpUrl().newBuilder()
                .addQueryParameter("uploadType", "multipart")
                .addQueryParameter("fields", "id,name,modifiedTime,size")
                .build()

            val metadataJson = """{"name":"$SNAPSHOT_FILE_NAME","parents":["appDataFolder"]}"""
            val multipart = MultipartBody.Builder()
                .setType("multipart/related".toMediaType())
                .addPart(metadataJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .addPart(payloadBytes.toRequestBody("application/octet-stream".toMediaType()))
                .build()

            Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $accessToken")
                .post(multipart)
                .build()
        } else {
            val url = "$uploadApiBase/$existingFileId".toHttpUrl().newBuilder()
                .addQueryParameter("uploadType", "media")
                .addQueryParameter("fields", "id,name,modifiedTime,size")
                .build()

            Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $accessToken")
                .patch(payloadBytes.toRequestBody("application/octet-stream".toMediaType()))
                .build()
        }

        client.newCall(request).execute().use { response ->
            val bodyStr = response.body.string()
            if (!response.isSuccessful) {
                throw friendlyDriveError(response.code, bodyStr)
            }
            json.decodeFromString<DriveFileMeta>(bodyStr)
        }
    }

    private fun friendlyDriveError(code: Int, body: String): IOException {
        val lower = body.lowercase()
        return if (code == 403 && (lower.contains("drive api") || lower.contains("accessnotconfigured") || lower.contains("has not been used"))) {
            IOException("Enable Google Drive API in your Google Cloud Console project, then retry Cloud Sync.")
        } else {
            IOException("Google Drive API HTTP $code: ${body.take(180)}")
        }
    }

    companion object {
        const val SNAPSHOT_FILE_NAME = "finpa_sync_v1.dat"
    }
}
