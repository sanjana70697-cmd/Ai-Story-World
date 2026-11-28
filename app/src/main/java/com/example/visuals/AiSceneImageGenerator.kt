package com.example.visuals

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.example.model.Story
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.HarmBlockThreshold
import com.google.firebase.ai.type.HarmCategory
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.ImageSize
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.SafetySetting
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

data class SceneImageRequest(
    val story: Story,
    val characterSheet: CharacterVisualSheet,
    val sceneSpec: VisualSceneSpec,
    val referenceImagePath: String? = null
)

data class GeneratedImageResult(
    val pngBytes: ByteArray,
    val usedCharacterReference: Boolean
)

interface AiSceneImageGenerator {
    suspend fun generateSceneImage(request: SceneImageRequest): GeneratedImageResult
}

class GeminiNanoBananaImageGenerator : AiSceneImageGenerator {

    @OptIn(PublicPreviewAPI::class)
    private val imageModel by lazy {
        val config = generationConfig {
            responseModalities = listOf(ResponseModality.IMAGE)
            imageConfig = ImageConfig.builder()
                .setAspectRatio(AspectRatio.LANDSCAPE_16x9)
                .setImageSize(ImageSize.SIZE_1K)
                .build()
        }
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = IMAGE_MODEL_NAME,
            generationConfig = config,
            safetySettings = listOf(
                SafetySetting(HarmCategory.HARASSMENT, HarmBlockThreshold.LOW_AND_ABOVE),
                SafetySetting(HarmCategory.HATE_SPEECH, HarmBlockThreshold.LOW_AND_ABOVE),
                SafetySetting(HarmCategory.SEXUALLY_EXPLICIT, HarmBlockThreshold.LOW_AND_ABOVE),
                SafetySetting(HarmCategory.DANGEROUS_CONTENT, HarmBlockThreshold.LOW_AND_ABOVE)
            )
        )
    }

    override suspend fun generateSceneImage(request: SceneImageRequest): GeneratedImageResult {
        val referenceBitmap = request.referenceImagePath
            ?.takeIf { it.isNotBlank() }
            ?.let { loadScaledReferenceBitmap(File(it)) }

        val fullPrompt = buildConsistentImagePrompt(
            request = request,
            hasReferenceImage = referenceBitmap != null
        )

        try {
            val response = withTimeout(60_000L) {
                if (referenceBitmap != null) {
                    imageModel.generateContent(
                        content {
                            image(referenceBitmap)
                            text(fullPrompt)
                        }
                    )
                } else {
                    imageModel.generateContent(fullPrompt)
                }
            }

            val imagePart = response.candidates.firstOrNull()
                ?.content?.parts?.filterIsInstance<ImagePart>()
                ?.firstOrNull()

            val outputBitmap = imagePart?.image
                ?: throw IllegalStateException("Image model did not return an illustration for Scene ${request.sceneSpec.sceneNumber}. Please retry.")

            val pngBytes = bitmapToPngBytes(outputBitmap)
            if (pngBytes.isEmpty()) {
                throw IllegalStateException("Generated image could not be encoded.")
            }

            return GeneratedImageResult(
                pngBytes = pngBytes,
                usedCharacterReference = referenceBitmap != null
            )
        } catch (e: TimeoutCancellationException) {
            runCatching { Log.e(TAG, "Image generation timed out", e) }
            throw IllegalStateException(
                "Scene illustration timed out after 60 seconds. Please retry.",
                e
            )
        } catch (e: QuotaExceededException) {
            runCatching { Log.e(TAG, "Image generation quota exceeded", e) }
            throw IllegalStateException(
                "Image generation quota exceeded. Gemini Nano Banana requires a Firebase Blaze plan or higher tier.",
                e
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            runCatching { Log.e(TAG, "Image generation failed", e) }
            val msg = e.localizedMessage.orEmpty()
            val friendly = when {
                msg.contains("Unable to resolve host", ignoreCase = true) ||
                    msg.contains("network", ignoreCase = true) ||
                    msg.contains("UNAVAILABLE", ignoreCase = true) ->
                    "Network unavailable. Connect to the internet to generate scene illustrations."
                msg.contains("billing", ignoreCase = true) ||
                    msg.contains("Blaze", ignoreCase = true) ||
                    msg.contains("PERMISSION_DENIED", ignoreCase = true) ->
                    "Image generation requires Firebase Blaze billing or App Check verification (${msg.take(120)})."
                msg.contains("safety", ignoreCase = true) ||
                    msg.contains("blocked", ignoreCase = true) ->
                    "Illustration blocked by all-ages safety filters. Try adjusting the story scene."
                else -> e.localizedMessage ?: "Failed to generate scene illustration."
            }
            throw IllegalStateException(friendly, e)
        } finally {
            referenceBitmap?.recycle()
        }
    }

    private fun buildConsistentImagePrompt(
        request: SceneImageRequest,
        hasReferenceImage: Boolean
    ): String = buildString {
        appendLine("Generate a single high-quality 16:9 widescreen cinematic story illustration with NO text overlays, captions, borders, or watermarks.")
        appendLine("All-ages safety rule: keep imagery family-friendly and PG-rated (no nudity, gore, or graphic violence).")
        appendLine()
        if (hasReferenceImage) {
            appendLine("CHARACTER CONSISTENCY REQUIREMENT:")
            appendLine("Use the attached reference illustration to preserve the EXACT face, hair, clothing silhouette, signature props, and artistic rendering style of ${request.characterSheet.characterName}.")
            appendLine()
        }
        appendLine(request.characterSheet.toPromptBlock())
        appendLine()
        appendLine("Scene ${request.sceneSpec.sceneNumber} (${request.sceneSpec.title}):")
        appendLine("Environment: ${request.sceneSpec.environmentDetails}")
        appendLine("Illustration Direction: ${request.sceneSpec.imagePrompt}")
        appendLine("Story Mood: ${request.story.mood.displayName}")
    }

    private fun loadScaledReferenceBitmap(file: File): Bitmap? {
        if (!file.exists() || file.length() <= 0L) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
            val sampleSize = (maxDim / 768).coerceAtLeast(1)
            BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sampleSize }
            )
        }.getOrNull()
    }

    private fun bitmapToPngBytes(bitmap: Bitmap): ByteArray {
        val stream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 95, stream)
        return stream.toByteArray()
    }

    companion object {
        private const val TAG = "GeminiImageGen"
        const val IMAGE_MODEL_NAME = "gemini-nano-banana-2.1"
    }
}
