package com.example.visuals

import android.util.Base64
import com.example.BuildConfig
import com.example.model.Story
import com.example.visuals.SimpleJson.optInt
import com.example.visuals.SimpleJson.optObject
import com.example.visuals.SimpleJson.optString
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

data class SceneVideoRequest(
    val story: Story,
    val sceneSpec: VisualSceneSpec,
    val sourceImageFile: File,
    val durationSeconds: Int = 5
)

data class GeneratedVideoResult(
    val mp4Bytes: ByteArray,
    val providerName: String
)

interface AiImageToVideoGenerator {
    suspend fun animateSceneImage(
        request: SceneVideoRequest,
        onProgress: (String) -> Unit
    ): GeneratedVideoResult
}

/**
 * Real cloud Image-to-Video integration powered by fal.ai Kling v1.6 Image-to-Video Queue API.
 * Requires a valid `FAL_API_KEY` injected via AI Studio Secrets / BuildConfig and fal.ai credits.
 */
class FalImageToVideoGenerator(
    private val client: OkHttpClient = defaultOkHttpClient(),
    private val apiKeyProvider: () -> String = { BuildConfig.FAL_API_KEY },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val pollIntervalMs: Long = DEFAULT_POLL_INTERVAL_MS,
    private val maxPollAttempts: Int = DEFAULT_MAX_POLL_ATTEMPTS,
    private val queueSubmitUrl: String = KLING_QUEUE_SUBMIT_URL
) : AiImageToVideoGenerator {

    override suspend fun animateSceneImage(
        request: SceneVideoRequest,
        onProgress: (String) -> Unit
    ): GeneratedVideoResult = withContext(ioDispatcher) {
        val apiKey = apiKeyProvider().trim()
        if (apiKey.isEmpty() || apiKey == PLACEHOLDER_KEY) {
            throw IllegalStateException(
                "AI video animation requires a fal.ai API key (FAL_API_KEY) configured in AI Studio Secrets."
            )
        }

        if (!request.sourceImageFile.exists() || request.sourceImageFile.length() <= 0L) {
            throw IllegalStateException("Scene illustration must be generated before animating.")
        }

        val imageBytes = request.sourceImageFile.readBytes()
        val mimeType = when {
            VisualMediaValidator.isValidPng(imageBytes) -> "image/png"
            VisualMediaValidator.isValidJpeg(imageBytes) -> "image/jpeg"
            else -> throw IllegalStateException("Source illustration file is corrupted or unsupported.")
        }

        onProgress("Preparing scene frame for AI animation…")
        val base64Image = encodeBase64(imageBytes)
        val dataUri = "data:$mimeType;base64,$base64Image"
        val motionPrompt = buildSafeMotionPrompt(request)

        val submitPayload = linkedMapOf<String, Any?>(
            "prompt" to motionPrompt,
            "image_url" to dataUri,
            "duration" to if (request.durationSeconds >= 8) "10" else "5",
            "aspect_ratio" to "16:9"
        )

        onProgress("Submitting animation job to Kling AI…")
        val submitRequest = Request.Builder()
            .url(queueSubmitUrl)
            .addHeader("Authorization", "Key $apiKey")
            .addHeader("Content-Type", "application/json")
            .post(SimpleJson.encode(submitPayload).toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val queueBodyJson = executeJsonRequest(submitRequest, "Video job submission")
        val statusUrl = queueBodyJson.optString("status_url")
        val responseUrl = queueBodyJson.optString("response_url")

        val finalVideoUrl = if (statusUrl.isNotBlank() && responseUrl.isNotBlank()) {
            pollForCompletedVideoUrl(
                statusUrl = statusUrl,
                responseUrl = responseUrl,
                apiKey = apiKey,
                onProgress = onProgress
            )
        } else {
            extractVideoUrl(queueBodyJson)
                ?: throw IllegalStateException("Video provider did not return a queue status or video URL.")
        }

        onProgress("Downloading rendered MP4 clip…")
        val videoBytes = downloadVideoBytes(finalVideoUrl)
        if (!VisualMediaValidator.isValidMp4Container(videoBytes)) {
            throw IllegalStateException("Video provider returned an invalid or non-MP4 payload.")
        }

        GeneratedVideoResult(
            mp4Bytes = videoBytes,
            providerName = PROVIDER_DISPLAY_NAME
        )
    }

    private suspend fun pollForCompletedVideoUrl(
        statusUrl: String,
        responseUrl: String,
        apiKey: String,
        onProgress: (String) -> Unit
    ): String {
        for (attempt in 1..maxPollAttempts) {
            delay(pollIntervalMs)
            val statusRequest = Request.Builder()
                .url(statusUrl)
                .addHeader("Authorization", "Key $apiKey")
                .get()
                .build()

            val statusJson = executeJsonRequest(statusRequest, "Animation status check")
            val status = statusJson.optString("status").uppercase()
            when (status) {
                "IN_QUEUE" -> {
                    val pos = statusJson.optInt("queue_position", -1)
                    if (pos >= 0) {
                        onProgress("In animation queue (position $pos)…")
                    } else {
                        onProgress("Waiting in animation queue…")
                    }
                }

                "IN_PROGRESS" -> {
                    onProgress("Rendering AI video frames (${attempt * (pollIntervalMs / 1000L)}s)…")
                }

                "COMPLETED" -> {
                    onProgress("Finalizing MP4 video stream…")
                    val resultRequest = Request.Builder()
                        .url(responseUrl)
                        .addHeader("Authorization", "Key $apiKey")
                        .get()
                        .build()
                    val resultJson = executeJsonRequest(resultRequest, "Fetching rendered video")
                    return extractVideoUrl(resultJson)
                        ?: throw IllegalStateException("Completed animation response missing MP4 video URL.")
                }

                "FAILED", "ERROR", "CANCELLED" -> {
                    val detail = statusJson.optString("error").ifBlank {
                        statusJson.optString("detail")
                    }
                    throw IllegalStateException(
                        detail.ifBlank { "Video generation failed on provider ($status)." }
                    )
                }

                else -> {
                    onProgress("Processing AI animation ($status)…")
                }
            }
        }

        throw IllegalStateException(
            "AI animation timed out waiting for video render. Provider queue may be busy—please try again later."
        )
    }

    private fun executeJsonRequest(request: Request, phaseLabel: String): Map<String, Any?> {
        try {
            client.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val parsedMsg = SimpleJson.parseObject(rawBody)?.let { obj ->
                        obj.optString("detail").ifBlank { obj.optString("message") }
                    }.orEmpty()

                    val friendly = when (response.code) {
                        401, 403 -> "Invalid or unauthorized FAL_API_KEY. Verify your fal.ai secret in AI Studio."
                        402 -> "fal.ai account credits exhausted (HTTP 402). Top up credits to animate scenes."
                        422 -> "Scene rejected by video safety/validation filters${if (parsedMsg.isNotBlank()) ": $parsedMsg" else "."}"
                        429 -> "Animation rate limit reached (HTTP 429). Wait a moment and retry."
                        else -> "$phaseLabel failed (HTTP ${response.code})${if (parsedMsg.isNotBlank()) ": $parsedMsg" else "."}"
                    }
                    throw IllegalStateException(friendly)
                }
                if (rawBody.isBlank()) {
                    throw IllegalStateException("$phaseLabel returned an empty response.")
                }
                return SimpleJson.parseObject(rawBody)
                    ?: throw IllegalStateException("$phaseLabel returned malformed JSON.")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Exception) {
            val msg = e.localizedMessage.orEmpty()
            val friendly = if (
                msg.contains("Unable to resolve host", ignoreCase = true) ||
                msg.contains("Failed to connect", ignoreCase = true) ||
                msg.contains("timeout", ignoreCase = true)
            ) {
                "Network error during $phaseLabel. Check internet connectivity."
            } else {
                "$phaseLabel error: ${msg.ifBlank { "Unknown I/O error" }}"
            }
            throw IllegalStateException(friendly, e)
        }
    }

    private fun downloadVideoBytes(url: String): ByteArray {
        val req = Request.Builder().url(url).get().build()
        try {
            client.newCall(req).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Failed to download rendered MP4 clip (HTTP ${response.code}).")
                }
                return response.body?.bytes()
                    ?: throw IllegalStateException("Downloaded MP4 video body was empty.")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Exception) {
            throw IllegalStateException("Could not download MP4 clip: ${e.localizedMessage ?: "Network error"}", e)
        }
    }

    private fun extractVideoUrl(json: Map<String, Any?>): String? {
        val directVideo = json.optObject("video")?.optString("url")
        if (!directVideo.isNullOrBlank()) return directVideo
        val nestedData = json.optObject("data")?.optObject("video")?.optString("url")
        if (!nestedData.isNullOrBlank()) return nestedData
        val nestedOutput = json.optObject("output")?.optObject("video")?.optString("url")
        if (!nestedOutput.isNullOrBlank()) return nestedOutput
        return null
    }

    private fun buildSafeMotionPrompt(request: SceneVideoRequest): String {
        val base = request.sceneSpec.cameraMotionPrompt.trim()
            .ifEmpty { "Slow cinematic camera push-in with gentle atmospheric drift." }
        return ("All-ages family-safe gentle cinematic animation. $base " +
            "Maintain consistent character appearance and calm fluid motion, no text overlays.")
            .take(480)
    }

    private fun encodeBase64(bytes: ByteArray): String {
        return try {
            java.util.Base64.getEncoder().encodeToString(bytes)
        } catch (_: Throwable) {
            Base64.encodeToString(bytes, Base64.NO_WRAP)
        }
    }

    companion object {
        private const val KLING_QUEUE_SUBMIT_URL =
            "https://queue.fal.run/fal-ai/kling-video/v1.6/standard/image-to-video"
        private const val PLACEHOLDER_KEY = "MY_FAL_API_KEY"
        private const val PROVIDER_DISPLAY_NAME = "fal.ai Kling v1.6 Image-to-Video"
        private const val DEFAULT_POLL_INTERVAL_MS = 3_000L
        private const val DEFAULT_MAX_POLL_ATTEMPTS = 60 // 180s max
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(45, TimeUnit.SECONDS)
            .build()
    }
}
