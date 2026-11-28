package com.example.audio

import android.content.Context
import com.example.model.Story
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class ChapterAudioAsset(
    val storyId: String,
    val sceneIndex: Int,
    val voiceId: String,
    val filePath: String,
    val durationMs: Long,
    val fromCache: Boolean
)

interface StoryAudioRepository {
    suspend fun getOrCreateChapterAudio(
        story: Story,
        sceneIndex: Int,
        voiceId: String
    ): Result<ChapterAudioAsset>

    suspend fun getOrCreateVoicePreview(
        storyLanguage: com.example.model.StoryLanguage,
        voiceId: String
    ): Result<ChapterAudioAsset>

    fun hasCachedChapterAudio(story: Story, sceneIndex: Int, voiceId: String): Boolean
    suspend fun clearStoryAudio(storyId: String)

    suspend fun importCachedChapterAudioBytes(
        story: Story,
        sceneIndex: Int,
        voiceId: String,
        wavBytes: ByteArray
    ): Result<ChapterAudioAsset> =
        Result.failure(UnsupportedOperationException("Audio import not supported."))
}

object StoryChapterNarrationBuilder {
    /**
     * Builds the deterministic narration script for chapter [sceneIndex] in strict sequential order,
     * including the story Introduction once at the start of Chapter 1 (if not already present)
     * and the Ending once at the end of the final chapter (if not already present), preventing
     * missing or duplicated sections.
     */
    fun buildChapterScript(story: Story, sceneIndex: Int): String {
        val orderedScenes = story.scenes.sortedBy { it.sceneNumber }
        val scene = orderedScenes.getOrNull(sceneIndex) ?: return ""
        val sb = StringBuilder()

        if (sceneIndex == 0 && story.introduction.isNotBlank()) {
            val introTrimmed = story.introduction.trim()
            if (!scene.narrativeText.trim().startsWith(introTrimmed)) {
                sb.appendLine(introTrimmed)
                sb.appendLine()
            }
        }

        if (scene.title.isNotBlank()) {
            sb.appendLine("${scene.title}.")
        }
        sb.append(scene.narrativeText.trim())

        if (sceneIndex == orderedScenes.lastIndex && story.ending.isNotBlank()) {
            val endingTrimmed = story.ending.trim()
            if (!scene.narrativeText.trim().endsWith(endingTrimmed)) {
                sb.appendLine()
                sb.appendLine()
                sb.append(endingTrimmed)
            }
        }
        return sb.toString().trim()
    }
}

class LocalStoryAudioRepository(
    private val audioRootDir: File,
    private val ttsGenerator: AiVoiceTtsGenerator,
    private val maxCacheBytes: Long = DEFAULT_MAX_CACHE_BYTES,
    private val maxSynthesesPerSession: Int = DEFAULT_MAX_SYNTHESES_PER_SESSION,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : StoryAudioRepository {

    constructor(context: Context, ttsGenerator: AiVoiceTtsGenerator) : this(
        audioRootDir = File(context.filesDir, "story_audio"),
        ttsGenerator = ttsGenerator
    )

    private val requestMutex = Mutex()
    private val inFlightRequests = mutableMapOf<String, CompletableDeferred<Result<ChapterAudioAsset>>>()
    private var sessionSynthesesCount = 0

    override suspend fun getOrCreateChapterAudio(
        story: Story,
        sceneIndex: Int,
        voiceId: String
    ): Result<ChapterAudioAsset> {
        val orderedScenes = story.scenes.sortedBy { it.sceneNumber }
        val scene = orderedScenes.getOrNull(sceneIndex)
            ?: return Result.failure(IllegalArgumentException("Invalid chapter index $sceneIndex."))

        val resolvedVoice = VoiceCatalog.findVoice(voiceId)
        val script = StoryChapterNarrationBuilder.buildChapterScript(story, sceneIndex)
        if (script.isBlank()) {
            return Result.failure(IllegalArgumentException("Chapter text is empty."))
        }

        val contentHash = sha256Short("${story.language.name}|${resolvedVoice.id}|$script")
        val targetFile = chapterAudioFile(
            storyId = story.id,
            sceneNumber = scene.sceneNumber,
            voiceId = resolvedVoice.id,
            contentHash = contentHash
        )
        val dedupeKey = "${story.id}|${scene.sceneNumber}|${resolvedVoice.id}|$contentHash"

        return executeDeduplicated(dedupeKey) {
            withContext(ioDispatcher) {
                if (targetFile.exists() && targetFile.length() > 44L) {
                    targetFile.setLastModified(System.currentTimeMillis())
                    val durationMs = WavAudioWriter.estimateWavDurationMs(targetFile.length().toInt())
                    return@withContext Result.success(
                        ChapterAudioAsset(
                            storyId = story.id,
                            sceneIndex = sceneIndex,
                            voiceId = resolvedVoice.id,
                            filePath = targetFile.absolutePath,
                            durationMs = durationMs,
                            fromCache = true
                        )
                    )
                }

                if (!VoiceCatalog.isLanguageSupported(story.language)) {
                    return@withContext Result.failure(
                        UnsupportedTtsLanguageException(
                            "Voice narration is not supported for ${story.language.displayName}."
                        )
                    )
                }

                if (sessionSynthesesCount >= maxSynthesesPerSession) {
                    return@withContext Result.failure(
                        IllegalStateException("Session voice generation limit reached ($maxSynthesesPerSession). Saved audio remains playable offline.")
                    )
                }

                runCatching {
                    val synthesized = ttsGenerator.synthesizeSpeech(
                        TtsSynthesisRequest(
                            text = script,
                            language = story.language,
                            voiceId = resolvedVoice.id,
                            mood = story.mood,
                            isPreview = false
                        )
                    )
                    sessionSynthesesCount++
                    val durationMs = WavAudioWriter.writeAudioToFile(
                        audioBytes = synthesized.audioBytes,
                        mimeType = synthesized.mimeType,
                        targetFile = targetFile
                    )
                    enforceStorageQuotaLocked()
                    ChapterAudioAsset(
                        storyId = story.id,
                        sceneIndex = sceneIndex,
                        voiceId = resolvedVoice.id,
                        filePath = targetFile.absolutePath,
                        durationMs = durationMs,
                        fromCache = false
                    )
                }
            }
        }
    }

    override suspend fun getOrCreateVoicePreview(
        storyLanguage: com.example.model.StoryLanguage,
        voiceId: String
    ): Result<ChapterAudioAsset> {
        val resolvedVoice = VoiceCatalog.findVoice(voiceId)
        val previewText = VoiceCatalog.previewSentence(storyLanguage, resolvedVoice)
        val contentHash = sha256Short("preview|${storyLanguage.name}|${resolvedVoice.id}|$previewText")
        val previewFile = File(File(audioRootDir, "_previews"), "preview_${resolvedVoice.id}_${storyLanguage.name}_$contentHash.wav")
        val dedupeKey = "preview|${storyLanguage.name}|${resolvedVoice.id}"

        return executeDeduplicated(dedupeKey) {
            withContext(ioDispatcher) {
                if (previewFile.exists() && previewFile.length() > 44L) {
                    previewFile.setLastModified(System.currentTimeMillis())
                    val durationMs = WavAudioWriter.estimateWavDurationMs(previewFile.length().toInt())
                    return@withContext Result.success(
                        ChapterAudioAsset(
                            storyId = "_preview",
                            sceneIndex = 0,
                            voiceId = resolvedVoice.id,
                            filePath = previewFile.absolutePath,
                            durationMs = durationMs,
                            fromCache = true
                        )
                    )
                }

                if (sessionSynthesesCount >= maxSynthesesPerSession) {
                    return@withContext Result.failure(
                        IllegalStateException("Session voice preview limit reached.")
                    )
                }

                runCatching {
                    val synthesized = ttsGenerator.synthesizeSpeech(
                        TtsSynthesisRequest(
                            text = previewText,
                            language = storyLanguage,
                            voiceId = resolvedVoice.id,
                            mood = com.example.model.StoryMood.HEARTWARMING,
                            isPreview = true
                        )
                    )
                    sessionSynthesesCount++
                    val durationMs = WavAudioWriter.writeAudioToFile(
                        audioBytes = synthesized.audioBytes,
                        mimeType = synthesized.mimeType,
                        targetFile = previewFile
                    )
                    enforceStorageQuotaLocked()
                    ChapterAudioAsset(
                        storyId = "_preview",
                        sceneIndex = 0,
                        voiceId = resolvedVoice.id,
                        filePath = previewFile.absolutePath,
                        durationMs = durationMs,
                        fromCache = false
                    )
                }
            }
        }
    }

    override fun hasCachedChapterAudio(story: Story, sceneIndex: Int, voiceId: String): Boolean {
        val orderedScenes = story.scenes.sortedBy { it.sceneNumber }
        val scene = orderedScenes.getOrNull(sceneIndex) ?: return false
        val resolvedVoice = VoiceCatalog.findVoice(voiceId)
        val script = StoryChapterNarrationBuilder.buildChapterScript(story, sceneIndex)
        if (script.isBlank()) return false
        val contentHash = sha256Short("${story.language.name}|${resolvedVoice.id}|$script")
        val targetFile = chapterAudioFile(story.id, scene.sceneNumber, resolvedVoice.id, contentHash)
        return targetFile.exists() && targetFile.length() > 44L
    }

    override suspend fun clearStoryAudio(storyId: String) {
        withContext(ioDispatcher) {
            val dir = File(audioRootDir, sanitizeSegment(storyId))
            if (dir.exists()) {
                dir.deleteRecursively()
            }
        }
    }

    override suspend fun importCachedChapterAudioBytes(
        story: Story,
        sceneIndex: Int,
        voiceId: String,
        wavBytes: ByteArray
    ): Result<ChapterAudioAsset> = withContext(ioDispatcher) {
        val orderedScenes = story.scenes.sortedBy { it.sceneNumber }
        val scene = orderedScenes.getOrNull(sceneIndex)
            ?: return@withContext Result.failure(IllegalArgumentException("Invalid chapter index $sceneIndex."))
        val resolvedVoice = VoiceCatalog.findVoice(voiceId)
        val script = StoryChapterNarrationBuilder.buildChapterScript(story, sceneIndex)
        if (script.isBlank() || wavBytes.size <= 44) {
            return@withContext Result.failure(IllegalArgumentException("Invalid audio payload."))
        }
        val contentHash = sha256Short("${story.language.name}|${resolvedVoice.id}|$script")
        val targetFile = chapterAudioFile(story.id, scene.sceneNumber, resolvedVoice.id, contentHash)
        runCatching {
            val durationMs = WavAudioWriter.writeAudioToFile(
                audioBytes = wavBytes,
                mimeType = "audio/wav",
                targetFile = targetFile
            )
            enforceStorageQuotaLocked()
            ChapterAudioAsset(
                storyId = story.id,
                sceneIndex = sceneIndex,
                voiceId = resolvedVoice.id,
                filePath = targetFile.absolutePath,
                durationMs = durationMs,
                fromCache = true
            )
        }
    }

    private suspend fun executeDeduplicated(
        key: String,
        block: suspend () -> Result<ChapterAudioAsset>
    ): Result<ChapterAudioAsset> {
        val existingOrCreated: Pair<CompletableDeferred<Result<ChapterAudioAsset>>, Boolean> =
            requestMutex.withLock {
                val active = inFlightRequests[key]
                if (active != null) {
                    active to false
                } else {
                    val created = CompletableDeferred<Result<ChapterAudioAsset>>()
                    inFlightRequests[key] = created
                    created to true
                }
            }

        val deferred = existingOrCreated.first
        val isOwner = existingOrCreated.second
        if (!isOwner) {
            return deferred.await()
        }

        return try {
            val result = block()
            deferred.complete(result)
            result
        } catch (t: Throwable) {
            deferred.cancel()
            throw t
        } finally {
            requestMutex.withLock {
                inFlightRequests.remove(key, deferred)
            }
        }
    }

    private fun chapterAudioFile(
        storyId: String,
        sceneNumber: Int,
        voiceId: String,
        contentHash: String
    ): File {
        val storyDir = File(audioRootDir, sanitizeSegment(storyId))
        return File(storyDir, "ch_${sceneNumber}_${voiceId}_$contentHash.wav")
    }

    private fun enforceStorageQuotaLocked() {
        if (!audioRootDir.exists()) return
        val allWavFiles = audioRootDir.walkTopDown()
            .filter { it.isFile && it.extension == "wav" }
            .toList()
        var totalSize = allWavFiles.sumOf { it.length() }
        if (totalSize <= maxCacheBytes) return

        val oldestFirst = allWavFiles.sortedBy { it.lastModified() }
        for (file in oldestFirst) {
            if (totalSize <= maxCacheBytes) break
            val len = file.length()
            if (file.delete()) {
                totalSize -= len
            }
        }
    }

    private fun sanitizeSegment(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(80).ifEmpty { "story" }

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val DEFAULT_MAX_CACHE_BYTES = 120L * 1024L * 1024L // 120 MB private storage cap
        const val DEFAULT_MAX_SYNTHESES_PER_SESSION = 60
    }
}
