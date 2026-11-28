package com.example.visuals

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Zero-permission device gallery exporter compliant with Google Play storage policies:
 * - Uses scoped MediaStore on Android 10+ (API 29+) without any storage permissions.
 * - Uses Storage Access Framework (CreateDocument) on Android 7–9 (API 24–28).
 */
object GalleryImageExporter {

    suspend fun saveSceneImageToMediaStore(
        context: Context,
        sourceImageFile: File,
        suggestedFileName: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            if (!sourceImageFile.exists() || sourceImageFile.length() <= 0L) {
                throw IllegalStateException("Scene image file could not be found.")
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                throw IllegalStateException("Use document picker export on Android 9 and below.")
            }

            val safeName = suggestedFileName
                .replace(Regex("[^a-zA-Z0-9_\\- ]"), "_")
                .trim()
                .take(64)
                .ifEmpty { "ai_story_scene" }

            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "$safeName.png")
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_PICTURES}/AI Story World"
                )
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }

            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Unable to create image entry in Photos gallery.")

            try {
                resolver.openOutputStream(uri)?.use { out ->
                    sourceImageFile.inputStream().use { input ->
                        input.copyTo(out)
                    }
                } ?: throw IllegalStateException("Unable to write image to gallery stream.")

                val publishValues = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                resolver.update(uri, publishValues, null, null)
                "Saved to Pictures/AI Story World/$safeName.png"
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        }
    }

    suspend fun copyImageToDocumentUri(
        context: Context,
        sourceImageFile: File,
        destinationUri: Uri
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            if (!sourceImageFile.exists()) {
                throw IllegalStateException("Scene image file could not be found.")
            }
            context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                sourceImageFile.inputStream().use { input ->
                    input.copyTo(out)
                }
            } ?: throw IllegalStateException("Unable to open selected destination.")
            "Scene illustration exported"
        }
    }
}
