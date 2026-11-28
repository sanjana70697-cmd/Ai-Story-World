package com.example.firebase

import android.util.Log
import com.example.visuals.SimpleJson
import com.example.visuals.SimpleJson.optString
import com.google.firebase.auth.FirebaseAuth
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

data class CloudStorageUploadResult(
    val storagePath: String,
    val downloadUrl: String,
    val contentType: String,
    val sizeBytes: Long
)

class CloudStorageException(
    message: String,
    val httpCode: Int? = null,
    val requiresConsoleSetup: Boolean = false
) : IllegalStateException(message)

interface CloudStorageService {
    suspend fun uploadProfileImage(userId: String, bytes: ByteArray, mimeType: String): Result<CloudStorageUploadResult>
    suspend fun uploadStoryAsset(
        userId: String,
        storyId: String,
        folder: StoryAssetFolder,
        fileName: String,
        bytes: ByteArray,
        mimeType: String
    ): Result<CloudStorageUploadResult>

    suspend fun downloadBytes(userId: String, storagePathOrUrl: String): Result<ByteArray>
    suspend fun deleteObject(userId: String, storagePath: String): Result<Unit>
    suspend fun deleteStoryAssets(userId: String, storagePaths: List<String>): Result<Unit>
}

enum class StoryAssetFolder(val segment: String, val maxBytes: Long) {
    IMAGES("images", 5L * 1024L * 1024L),
    AUDIO("audio", 25L * 1024L * 1024L),
    VIDEOS("videos", 50L * 1024L * 1024L)
}

class NoOpCloudStorageService : CloudStorageService {
    override suspend fun uploadProfileImage(userId: String, bytes: ByteArray, mimeType: String) =
        Result.failure<CloudStorageUploadResult>(IllegalStateException("Cloud Storage is not configured."))

    override suspend fun uploadStoryAsset(
        userId: String,
        storyId: String,
        folder: StoryAssetFolder,
        fileName: String,
        bytes: ByteArray,
        mimeType: String
    ) = Result.failure<CloudStorageUploadResult>(IllegalStateException("Cloud Storage is not configured."))

    override suspend fun downloadBytes(userId: String, storagePathOrUrl: String) =
        Result.failure<ByteArray>(IllegalStateException("Cloud Storage is not configured."))

    override suspend fun deleteObject(userId: String, storagePath: String): Result<Unit> =
        Result.success(Unit)

    override suspend fun deleteStoryAssets(userId: String, storagePaths: List<String>): Result<Unit> =
        Result.success(Unit)
}

/**
 * Firebase Cloud Storage REST v0 client authenticated with the signed-in user's Firebase Auth
 * ID token (`Authorization: Bearer <token>`), enforcing per-user access-controlled storage paths:
 * - `users/{uid}/profile/{fileName}`
 * - `users/{uid}/stories/{storyId}/images/{fileName}`
 * - `users/{uid}/stories/{storyId}/audio/{fileName}`
 * - `users/{uid}/stories/{storyId}/videos/{fileName}`
 */
class FirebaseRestCloudStorageService(
    private val auth: FirebaseAuth,
    private val storageBucket: String = DEFAULT_STORAGE_BUCKET,
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : CloudStorageService {

    override suspend fun uploadProfileImage(
        userId: String,
        bytes: ByteArray,
        mimeType: String
    ): Result<CloudStorageUploadResult> {
        val safeMime = mimeType.lowercase().trim()
        if (safeMime !in ALLOWED_IMAGE_MIMES) {
            return Result.failure(CloudStorageException("Profile image must be JPEG, PNG, or WebP."))
        }
        if (bytes.isEmpty() || bytes.size > MAX_PROFILE_BYTES) {
            return Result.failure(CloudStorageException("Profile image exceeds the 5 MB limit."))
        }
        val ext = when (safeMime) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "jpg"
        }
        val path = buildProfilePath(userId, "avatar.$ext")
        return uploadInternal(userId = userId, storagePath = path, bytes = bytes, mimeType = safeMime)
    }

    override suspend fun uploadStoryAsset(
        userId: String,
        storyId: String,
        folder: StoryAssetFolder,
        fileName: String,
        bytes: ByteArray,
        mimeType: String
    ): Result<CloudStorageUploadResult> {
        if (bytes.isEmpty() || bytes.size > folder.maxBytes) {
            return Result.failure(
                CloudStorageException("Asset size exceeds the ${folder.maxBytes / (1024 * 1024)} MB security limit.")
            )
        }
        val safeStoryId = sanitizeSegment(storyId)
        val safeFile = sanitizeFileName(fileName)
        val path = buildStoryAssetPath(userId, safeStoryId, folder, safeFile)
        return uploadInternal(userId = userId, storagePath = path, bytes = bytes, mimeType = mimeType)
    }

    override suspend fun downloadBytes(userId: String, storagePathOrUrl: String): Result<ByteArray> =
        withContext(ioDispatcher) {
            try {
                val activeUid = requireUserUid(userId)
                val token = fetchIdToken()
                val downloadUrl = if (storagePathOrUrl.startsWith("https://firebasestorage.googleapis.com/")) {
                    storagePathOrUrl
                } else {
                    val normalizedPath = storagePathOrUrl.trimStart('/')
                    require(normalizedPath.startsWith("users/$activeUid/")) {
                        "Refusing cross-user storage read."
                    }
                    val encoded = urlEncode(normalizedPath)
                    "https://firebasestorage.googleapis.com/v0/b/$storageBucket/o/$encoded?alt=media"
                }

                val request = Request.Builder()
                    .url(downloadUrl)
                    .header("Authorization", "Bearer $token")
                    .get()
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        val body = response.body?.string().orEmpty()
                        throw mapHttpException(response.code, body)
                    }
                    val data = response.body?.bytes()
                        ?: throw CloudStorageException("Empty response from Cloud Storage.")
                    Result.success(data)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    override suspend fun deleteObject(userId: String, storagePath: String): Result<Unit> =
        withContext(ioDispatcher) {
            try {
                val activeUid = requireUserUid(userId)
                val normalized = storagePath.trimStart('/')
                if (!normalized.startsWith("users/$activeUid/")) {
                    return@withContext Result.failure(
                        CloudStorageException("Refusing cross-user Cloud Storage delete.")
                    )
                }
                val token = fetchIdToken()
                val encoded = urlEncode(normalized)
                val url = "https://firebasestorage.googleapis.com/v0/b/$storageBucket/o/$encoded"
                val request = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $token")
                    .delete()
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    when {
                        response.isSuccessful || response.code == 404 -> Result.success(Unit)
                        else -> {
                            val body = response.body?.string().orEmpty()
                            Result.failure(mapHttpException(response.code, body))
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    override suspend fun deleteStoryAssets(userId: String, storagePaths: List<String>): Result<Unit> {
        var firstError: Throwable? = null
        storagePaths.distinct().forEach { path ->
            if (path.isNotBlank()) {
                val res = deleteObject(userId, path)
                if (res.isFailure && firstError == null) {
                    firstError = res.exceptionOrNull()
                }
            }
        }
        val err = firstError
        return if (err != null) Result.failure(err) else Result.success(Unit)
    }

    private suspend fun uploadInternal(
        userId: String,
        storagePath: String,
        bytes: ByteArray,
        mimeType: String
    ): Result<CloudStorageUploadResult> = withContext(ioDispatcher) {
        try {
            val activeUid = requireUserUid(userId)
            require(storagePath.startsWith("users/$activeUid/")) {
                "Storage path must remain scoped to authenticated user."
            }
            val token = fetchIdToken()
            val encodedPath = urlEncode(storagePath)
            val url = "https://firebasestorage.googleapis.com/v0/b/$storageBucket/o?uploadType=media&name=$encodedPath"
            val mediaType = mimeType.toMediaTypeOrNull()

            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .post(bytes.toRequestBody(mediaType))
                .build()

            httpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw mapHttpException(response.code, rawBody)
                }
                val parsed = SimpleJson.parseObject(rawBody)
                val downloadTokens = parsed?.optString("downloadTokens", "").orEmpty()
                val firstToken = downloadTokens.split(',').firstOrNull()?.trim().orEmpty()
                val downloadUrl = if (firstToken.isNotBlank()) {
                    "https://firebasestorage.googleapis.com/v0/b/$storageBucket/o/$encodedPath?alt=media&token=$firstToken"
                } else {
                    "https://firebasestorage.googleapis.com/v0/b/$storageBucket/o/$encodedPath?alt=media"
                }
                Result.success(
                    CloudStorageUploadResult(
                        storagePath = storagePath,
                        downloadUrl = downloadUrl,
                        contentType = mimeType,
                        sizeBytes = bytes.size.toLong()
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            runCatching { Log.w(TAG, "Cloud Storage upload failed for $storagePath: ${e.message}") }
            Result.failure(e)
        }
    }

    private fun requireUserUid(expectedUid: String): String {
        val current = auth.currentUser?.uid
            ?: throw CloudStorageException("Sign in with Google to access Cloud Storage.")
        if (current != expectedUid) {
            throw CloudStorageException("Signed-in account changed; refusing cross-user storage request.")
        }
        return current
    }

    private suspend fun fetchIdToken(): String {
        val user = auth.currentUser
            ?: throw CloudStorageException("User session expired. Please sign in again.")
        val result = user.getIdToken(false).await()
        return result.token?.takeIf { it.isNotBlank() }
            ?: throw CloudStorageException("Unable to obtain Firebase ID token for Cloud Storage.")
    }

    private fun mapHttpException(code: Int, body: String): CloudStorageException {
        return when (code) {
            404 -> CloudStorageException(
                message = "Firebase Cloud Storage bucket is not initialized yet. Enable Storage in Firebase Console and deploy storage.rules.",
                httpCode = code,
                requiresConsoleSetup = true
            )
            401, 403 -> CloudStorageException(
                message = "Cloud Storage permission denied ($code). Verify storage.rules are deployed and your session is active.",
                httpCode = code,
                requiresConsoleSetup = body.contains("Permission denied", ignoreCase = true)
            )
            else -> CloudStorageException(
                message = "Cloud Storage request failed (HTTP $code).",
                httpCode = code
            )
        }
    }

    companion object {
        private const val TAG = "CloudStorageService"
        const val DEFAULT_STORAGE_BUCKET = "gen-lang-client-0738027073.firebasestorage.app"
        const val MAX_PROFILE_BYTES = 5L * 1024L * 1024L
        private val ALLOWED_IMAGE_MIMES = setOf("image/jpeg", "image/jpg", "image/png", "image/webp")

        fun buildProfilePath(userId: String, fileName: String): String =
            "users/${sanitizeSegment(userId)}/profile/${sanitizeFileName(fileName)}"

        fun buildStoryAssetPath(
            userId: String,
            storyId: String,
            folder: StoryAssetFolder,
            fileName: String
        ): String = "users/${sanitizeSegment(userId)}/stories/${sanitizeSegment(storyId)}/${folder.segment}/${sanitizeFileName(fileName)}"

        fun sanitizeSegment(raw: String): String =
            raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(80).ifEmpty { "item" }

        fun sanitizeFileName(raw: String): String =
            raw.replace(Regex("[^a-zA-Z0-9._\\-]"), "_").take(100).ifEmpty { "asset.bin" }

        private fun urlEncode(value: String): String =
            URLEncoder.encode(value, "UTF-8").replace("+", "%20")

        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(45, TimeUnit.SECONDS)
            .build()
    }
}
