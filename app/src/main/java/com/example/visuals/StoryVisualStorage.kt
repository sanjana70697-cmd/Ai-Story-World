package com.example.visuals

import android.content.Context
import com.example.model.Story
import com.example.visuals.SimpleJson.optBoolean
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

interface StoryVisualRepository {
    suspend fun loadCachedVisualState(story: Story): StoryVisualState
    suspend fun getOrCreateVisualPlan(story: Story): Result<StoryVisualPlan>
    suspend fun getOrCreateSceneImage(
        story: Story,
        sceneIndex: Int,
        forceRegenerate: Boolean = false
    ): Result<SceneVisualMedia>

    suspend fun animateScene(
        story: Story,
        sceneIndex: Int,
        onProgress: (String) -> Unit
    ): Result<SceneVisualMedia>

    suspend fun clearStoryVisuals(storyId: String)

    suspend fun importCachedSceneImageBytes(
        story: Story,
        sceneIndex: Int,
        imageBytes: ByteArray
    ): Result<SceneVisualMedia> =
        Result.failure(UnsupportedOperationException("Visual import not supported."))

    suspend fun importCachedSceneVideoBytes(
        story: Story,
        sceneIndex: Int,
        mp4Bytes: ByteArray
    ): Result<SceneVisualMedia> =
        Result.failure(UnsupportedOperationException("Video import not supported."))
}

class NoOpStoryVisualRepository : StoryVisualRepository {
    override suspend fun loadCachedVisualState(story: Story): StoryVisualState =
        StoryVisualState(storyId = story.id)

    override suspend fun getOrCreateVisualPlan(story: Story): Result<StoryVisualPlan> =
        Result.failure(IllegalStateException("Visual scene analyzer is not configured."))

    override suspend fun getOrCreateSceneImage(
        story: Story,
        sceneIndex: Int,
        forceRegenerate: Boolean
    ): Result<SceneVisualMedia> =
        Result.failure(IllegalStateException("Scene image generator is not configured."))

    override suspend fun animateScene(
        story: Story,
        sceneIndex: Int,
        onProgress: (String) -> Unit
    ): Result<SceneVisualMedia> =
        Result.failure(IllegalStateException("Scene animation service is not configured."))

    override suspend fun clearStoryVisuals(storyId: String) = Unit
}

class LocalStoryVisualRepository(
    private val visualRootDir: File,
    private val sceneAnalyzer: AiSceneVisualAnalyzer,
    private val imageGenerator: AiSceneImageGenerator,
    private val videoGenerator: AiImageToVideoGenerator,
    private val maxCacheBytes: Long = DEFAULT_MAX_CACHE_BYTES,
    private val maxImagesPerSession: Int = DEFAULT_MAX_IMAGES_PER_SESSION,
    private val maxVideosPerSession: Int = DEFAULT_MAX_VIDEOS_PER_SESSION,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : StoryVisualRepository {

    constructor(
        context: Context,
        sceneAnalyzer: AiSceneVisualAnalyzer,
        imageGenerator: AiSceneImageGenerator,
        videoGenerator: AiImageToVideoGenerator
    ) : this(
        visualRootDir = File(context.filesDir, "story_visuals"),
        sceneAnalyzer = sceneAnalyzer,
        imageGenerator = imageGenerator,
        videoGenerator = videoGenerator
    )

    private val planMutex = Mutex()
    private val inFlightPlans = mutableMapOf<String, CompletableDeferred<Result<StoryVisualPlan>>>()

    private val mediaMutex = Mutex()
    private val inFlightMedia = mutableMapOf<String, CompletableDeferred<Result<SceneVisualMedia>>>()

    private var sessionImagesGenerated = 0
    private var sessionVideosGenerated = 0

    override suspend fun loadCachedVisualState(story: Story): StoryVisualState = withContext(ioDispatcher) {
        val storyDir = storyDirectory(story.id)
        val planFile = File(storyDir, PLAN_FILENAME)
        if (!planFile.exists()) {
            return@withContext StoryVisualState(storyId = story.id)
        }
        val cachedPlan = StoryVisualPlan.fromJsonString(planFile.readText())
        val expectedHash = StoryVisualPlan.computeStoryContentHash(story)
        if (cachedPlan == null || cachedPlan.contentHash != expectedHash) {
            return@withContext StoryVisualState(storyId = story.id)
        }

        val mediaMap = cachedPlan.sceneSpecs.mapIndexed { idx, spec ->
            idx to readCachedMediaForScene(storyDir, spec.sceneNumber, idx, cachedPlan.contentHash)
        }.toMap()

        StoryVisualState(
            storyId = story.id,
            plan = cachedPlan,
            sceneMediaByIndex = mediaMap
        )
    }

    override suspend fun getOrCreateVisualPlan(story: Story): Result<StoryVisualPlan> {
        val expectedHash = StoryVisualPlan.computeStoryContentHash(story)
        val dedupeKey = "plan|${story.id}|$expectedHash"

        return executePlanDeduplicated(dedupeKey) {
            withContext(ioDispatcher) {
                val storyDir = storyDirectory(story.id)
                val planFile = File(storyDir, PLAN_FILENAME)

                if (planFile.exists()) {
                    val existing = StoryVisualPlan.fromJsonString(planFile.readText())
                    if (existing != null && existing.contentHash == expectedHash) {
                        return@withContext Result.success(existing)
                    }
                    // Story content changed: clear obsolete visual files cleanly
                    clearStaleContentFiles(storyDir, expectedHash)
                }

                runCatching {
                    val analyzed = sceneAnalyzer.analyzeStoryVisuals(story)
                    if (!storyDir.exists()) storyDir.mkdirs()
                    planFile.writeText(analyzed.toJsonString())
                    analyzed
                }
            }
        }
    }

    override suspend fun getOrCreateSceneImage(
        story: Story,
        sceneIndex: Int,
        forceRegenerate: Boolean
    ): Result<SceneVisualMedia> {
        val plan = getOrCreateVisualPlan(story).getOrElse { err ->
            return Result.failure(err)
        }
        val spec = plan.sceneSpecs.getOrNull(sceneIndex)
            ?: return Result.failure(IllegalArgumentException("Invalid visual scene index $sceneIndex."))

        val dedupeKey = "img|${story.id}|${spec.sceneNumber}|${plan.contentHash}|$forceRegenerate"

        return executeMediaDeduplicated(dedupeKey) {
            withContext(ioDispatcher) {
                val storyDir = storyDirectory(story.id)
                if (!storyDir.exists()) storyDir.mkdirs()

                val pngFile = scenePngFile(storyDir, spec.sceneNumber, plan.contentHash)
                val videoFile = sceneMp4File(storyDir, spec.sceneNumber, plan.contentHash)
                val validExistingVideo = if (videoFile.exists() && VisualMediaValidator.isValidMp4Container(videoFile.readBytes())) {
                    videoFile.absolutePath
                } else {
                    null
                }

                if (!forceRegenerate && pngFile.exists() && isValidImageFile(pngFile)) {
                    pngFile.setLastModified(System.currentTimeMillis())
                    return@withContext Result.success(
                        SceneVisualMedia(
                            sceneNumber = spec.sceneNumber,
                            sceneIndex = sceneIndex,
                            imagePath = pngFile.absolutePath,
                            imageFromCache = true,
                            usedCharacterReference = readUsedRefFlag(storyDir, spec.sceneNumber, plan.contentHash),
                            videoPath = validExistingVideo,
                            videoFromCache = validExistingVideo != null
                        )
                    )
                }

                if (sessionImagesGenerated >= maxImagesPerSession) {
                    return@withContext Result.failure(
                        IllegalStateException(
                            "Session image generation limit reached ($maxImagesPerSession). Existing scene illustrations remain cached."
                        )
                    )
                }

                // Anchor visual identity to Scene 1 (index 0) or earliest generated scene for character consistency
                val anchorFile = findBestCharacterReferenceFile(
                    storyDir = storyDir,
                    specs = plan.sceneSpecs,
                    excludeIndex = sceneIndex,
                    contentHash = plan.contentHash
                )

                runCatching {
                    val generated = imageGenerator.generateSceneImage(
                        SceneImageRequest(
                            story = story,
                            characterSheet = plan.characterSheet,
                            sceneSpec = spec,
                            referenceImagePath = anchorFile?.absolutePath
                        )
                    )
                    if (!VisualMediaValidator.isValidPng(generated.pngBytes) &&
                        !VisualMediaValidator.isValidJpeg(generated.pngBytes)
                    ) {
                        throw IllegalStateException("Generated illustration was empty or unreadable.")
                    }

                    writeBytesAtomically(pngFile, generated.pngBytes)
                    writeUsedRefFlag(
                        storyDir = storyDir,
                        sceneNumber = spec.sceneNumber,
                        contentHash = plan.contentHash,
                        usedReference = generated.usedCharacterReference
                    )

                    // If image was explicitly regenerated, any older video derived from the previous still is now stale
                    if (forceRegenerate && videoFile.exists()) {
                        videoFile.delete()
                    }

                    sessionImagesGenerated++
                    enforceStorageQuota()

                    SceneVisualMedia(
                        sceneNumber = spec.sceneNumber,
                        sceneIndex = sceneIndex,
                        imagePath = pngFile.absolutePath,
                        imageFromCache = false,
                        usedCharacterReference = generated.usedCharacterReference,
                        videoPath = if (forceRegenerate) null else validExistingVideo,
                        videoFromCache = !forceRegenerate && validExistingVideo != null
                    )
                }
            }
        }
    }

    override suspend fun animateScene(
        story: Story,
        sceneIndex: Int,
        onProgress: (String) -> Unit
    ): Result<SceneVisualMedia> {
        val plan = getOrCreateVisualPlan(story).getOrElse { err ->
            return Result.failure(err)
        }
        val spec = plan.sceneSpecs.getOrNull(sceneIndex)
            ?: return Result.failure(IllegalArgumentException("Invalid scene index $sceneIndex for animation."))

        val dedupeKey = "vid|${story.id}|${spec.sceneNumber}|${plan.contentHash}"

        return executeMediaDeduplicated(dedupeKey) {
            val storyDir = storyDirectory(story.id)
            val pngFile = scenePngFile(storyDir, spec.sceneNumber, plan.contentHash)
            val videoFile = sceneMp4File(storyDir, spec.sceneNumber, plan.contentHash)

            // Ensure base scene illustration exists before animating
            if (!pngFile.exists() || !isValidImageFile(pngFile)) {
                onProgress("Generating Scene ${spec.sceneNumber} illustration first…")
                val imgRes = getOrCreateSceneImage(story, sceneIndex, forceRegenerate = false)
                if (imgRes.isFailure) {
                    return@executeMediaDeduplicated Result.failure(
                        imgRes.exceptionOrNull() ?: IllegalStateException("Could not prepare scene image for animation.")
                    )
                }
            }

            withContext(ioDispatcher) {
                if (!storyDir.exists()) storyDir.mkdirs()

                if (videoFile.exists() && isValidVideoFile(videoFile)) {
                    videoFile.setLastModified(System.currentTimeMillis())
                    return@withContext Result.success(
                        SceneVisualMedia(
                            sceneNumber = spec.sceneNumber,
                            sceneIndex = sceneIndex,
                            imagePath = pngFile.absolutePath,
                            imageFromCache = true,
                            usedCharacterReference = readUsedRefFlag(storyDir, spec.sceneNumber, plan.contentHash),
                            videoPath = videoFile.absolutePath,
                            videoFromCache = true
                        )
                    )
                }

                if (sessionVideosGenerated >= maxVideosPerSession) {
                    return@withContext Result.failure(
                        IllegalStateException(
                            "Session AI video limit reached ($maxVideosPerSession clips) to manage generation costs."
                        )
                    )
                }

                runCatching {
                    val generatedVideo = videoGenerator.animateSceneImage(
                        request = SceneVideoRequest(
                            story = story,
                            sceneSpec = spec,
                            sourceImageFile = pngFile,
                            durationSeconds = 5
                        ),
                        onProgress = onProgress
                    )
                    if (!VisualMediaValidator.isValidMp4Container(generatedVideo.mp4Bytes)) {
                        throw IllegalStateException("Provider output did not pass MP4 container verification.")
                    }

                    writeBytesAtomically(videoFile, generatedVideo.mp4Bytes)
                    sessionVideosGenerated++
                    enforceStorageQuota()

                    SceneVisualMedia(
                        sceneNumber = spec.sceneNumber,
                        sceneIndex = sceneIndex,
                        imagePath = pngFile.absolutePath,
                        imageFromCache = true,
                        usedCharacterReference = readUsedRefFlag(storyDir, spec.sceneNumber, plan.contentHash),
                        videoPath = videoFile.absolutePath,
                        videoFromCache = false
                    )
                }
            }
        }
    }

    override suspend fun clearStoryVisuals(storyId: String) {
        withContext(ioDispatcher) {
            val dir = storyDirectory(storyId)
            if (dir.exists()) {
                dir.deleteRecursively()
            }
        }
    }

    override suspend fun importCachedSceneImageBytes(
        story: Story,
        sceneIndex: Int,
        imageBytes: ByteArray
    ): Result<SceneVisualMedia> = withContext(ioDispatcher) {
        val ordered = story.scenes.sortedBy { it.sceneNumber }
        val scene = ordered.getOrNull(sceneIndex)
            ?: return@withContext Result.failure(IllegalArgumentException("Invalid visual scene index $sceneIndex."))
        if (!VisualMediaValidator.isValidPng(imageBytes) && !VisualMediaValidator.isValidJpeg(imageBytes)) {
            return@withContext Result.failure(IllegalArgumentException("Downloaded scene image is invalid."))
        }
        val expectedHash = StoryVisualPlan.computeStoryContentHash(story)
        val storyDir = storyDirectory(story.id)
        if (!storyDir.exists()) storyDir.mkdirs()
        val pngFile = scenePngFile(storyDir, scene.sceneNumber, expectedHash)
        writeBytesAtomically(pngFile, imageBytes)
        enforceStorageQuota()
        Result.success(
            SceneVisualMedia(
                sceneNumber = scene.sceneNumber,
                sceneIndex = sceneIndex,
                imagePath = pngFile.absolutePath,
                imageFromCache = true,
                usedCharacterReference = sceneIndex > 0,
                videoPath = null,
                videoFromCache = false
            )
        )
    }

    override suspend fun importCachedSceneVideoBytes(
        story: Story,
        sceneIndex: Int,
        mp4Bytes: ByteArray
    ): Result<SceneVisualMedia> = withContext(ioDispatcher) {
        val ordered = story.scenes.sortedBy { it.sceneNumber }
        val scene = ordered.getOrNull(sceneIndex)
            ?: return@withContext Result.failure(IllegalArgumentException("Invalid visual scene index $sceneIndex."))
        if (!VisualMediaValidator.isValidMp4Container(mp4Bytes)) {
            return@withContext Result.failure(IllegalArgumentException("Downloaded scene video is invalid."))
        }
        val expectedHash = StoryVisualPlan.computeStoryContentHash(story)
        val storyDir = storyDirectory(story.id)
        if (!storyDir.exists()) storyDir.mkdirs()
        val pngFile = scenePngFile(storyDir, scene.sceneNumber, expectedHash)
        val videoFile = sceneMp4File(storyDir, scene.sceneNumber, expectedHash)
        writeBytesAtomically(videoFile, mp4Bytes)
        enforceStorageQuota()
        Result.success(
            SceneVisualMedia(
                sceneNumber = scene.sceneNumber,
                sceneIndex = sceneIndex,
                imagePath = if (pngFile.exists() && isValidImageFile(pngFile)) pngFile.absolutePath else null,
                imageFromCache = pngFile.exists(),
                usedCharacterReference = sceneIndex > 0,
                videoPath = videoFile.absolutePath,
                videoFromCache = true
            )
        )
    }

    private fun readCachedMediaForScene(
        storyDir: File,
        sceneNumber: Int,
        sceneIndex: Int,
        contentHash: String
    ): SceneVisualMedia {
        val pngFile = scenePngFile(storyDir, sceneNumber, contentHash)
        val mp4File = sceneMp4File(storyDir, sceneNumber, contentHash)
        val validPng = pngFile.exists() && isValidImageFile(pngFile)
        val validMp4 = mp4File.exists() && isValidVideoFile(mp4File)
        return SceneVisualMedia(
            sceneNumber = sceneNumber,
            sceneIndex = sceneIndex,
            imagePath = if (validPng) pngFile.absolutePath else null,
            imageFromCache = validPng,
            usedCharacterReference = validPng && readUsedRefFlag(storyDir, sceneNumber, contentHash),
            videoPath = if (validMp4) mp4File.absolutePath else null,
            videoFromCache = validMp4
        )
    }

    private fun findBestCharacterReferenceFile(
        storyDir: File,
        specs: List<VisualSceneSpec>,
        excludeIndex: Int,
        contentHash: String
    ): File? {
        for (idx in specs.indices) {
            if (idx == excludeIndex) continue
            val candidate = scenePngFile(storyDir, specs[idx].sceneNumber, contentHash)
            if (candidate.exists() && isValidImageFile(candidate)) {
                return candidate
            }
        }
        return null
    }

    private fun isValidImageFile(file: File): Boolean {
        if (!file.exists() || file.length() < 24L) return false
        val header = ByteArray(24)
        file.inputStream().use { input ->
            val read = input.read(header)
            if (read < 24) return false
        }
        return VisualMediaValidator.isValidPng(header) || VisualMediaValidator.isValidJpeg(header)
    }

    private fun isValidVideoFile(file: File): Boolean {
        if (!file.exists() || file.length() < 16L) return false
        val header = ByteArray(16)
        file.inputStream().use { input ->
            val read = input.read(header)
            if (read < 16) return false
        }
        return VisualMediaValidator.isValidMp4Container(header)
    }

    private fun writeBytesAtomically(target: File, bytes: ByteArray) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeBytes(bytes)
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            target.writeBytes(bytes)
            tmp.delete()
        }
    }

    private fun metaFile(storyDir: File, sceneNumber: Int, contentHash: String): File =
        File(storyDir, "scene_${sceneNumber}_${contentHash}.meta.json")

    private fun writeUsedRefFlag(
        storyDir: File,
        sceneNumber: Int,
        contentHash: String,
        usedReference: Boolean
    ) {
        runCatching {
            val payload = linkedMapOf<String, Any?>("usedReference" to usedReference)
            metaFile(storyDir, sceneNumber, contentHash).writeText(SimpleJson.encode(payload))
        }
    }

    private fun readUsedRefFlag(storyDir: File, sceneNumber: Int, contentHash: String): Boolean {
        val f = metaFile(storyDir, sceneNumber, contentHash)
        if (!f.exists()) return false
        return SimpleJson.parseObject(f.readText())?.optBoolean("usedReference", false) ?: false
    }

    private fun clearStaleContentFiles(storyDir: File, keepHash: String) {
        if (!storyDir.exists()) return
        storyDir.listFiles()?.forEach { file ->
            if (!file.name.contains(keepHash)) {
                file.delete()
            }
        }
    }

    private fun enforceStorageQuota() {
        if (!visualRootDir.exists()) return
        val mediaFiles = visualRootDir.walkTopDown()
            .filter { it.isFile && (it.extension == "png" || it.extension == "jpg" || it.extension == "mp4") }
            .toList()
        var totalSize = mediaFiles.sumOf { it.length() }
        if (totalSize <= maxCacheBytes) return

        val oldestFirst = mediaFiles.sortedBy { it.lastModified() }
        for (file in oldestFirst) {
            if (totalSize <= maxCacheBytes) break
            val len = file.length()
            if (file.delete()) {
                totalSize -= len
            }
        }
    }

    private suspend fun executePlanDeduplicated(
        key: String,
        block: suspend () -> Result<StoryVisualPlan>
    ): Result<StoryVisualPlan> {
        val (deferred, isOwner) = planMutex.withLock {
            val existing = inFlightPlans[key]
            if (existing != null) {
                existing to false
            } else {
                val created = CompletableDeferred<Result<StoryVisualPlan>>()
                inFlightPlans[key] = created
                created to true
            }
        }
        if (!isOwner) return deferred.await()

        return try {
            val res = block()
            deferred.complete(res)
            res
        } catch (t: Throwable) {
            deferred.cancel()
            throw t
        } finally {
            planMutex.withLock { inFlightPlans.remove(key, deferred) }
        }
    }

    private suspend fun executeMediaDeduplicated(
        key: String,
        block: suspend () -> Result<SceneVisualMedia>
    ): Result<SceneVisualMedia> {
        val (deferred, isOwner) = mediaMutex.withLock {
            val existing = inFlightMedia[key]
            if (existing != null) {
                existing to false
            } else {
                val created = CompletableDeferred<Result<SceneVisualMedia>>()
                inFlightMedia[key] = created
                created to true
            }
        }
        if (!isOwner) return deferred.await()

        return try {
            val res = block()
            deferred.complete(res)
            res
        } catch (t: Throwable) {
            deferred.cancel()
            throw t
        } finally {
            mediaMutex.withLock { inFlightMedia.remove(key, deferred) }
        }
    }

    private fun storyDirectory(storyId: String): File =
        File(visualRootDir, sanitizeSegment(storyId))

    private fun scenePngFile(storyDir: File, sceneNumber: Int, contentHash: String): File =
        File(storyDir, "scene_${sceneNumber}_${contentHash}.png")

    private fun sceneMp4File(storyDir: File, sceneNumber: Int, contentHash: String): File =
        File(storyDir, "scene_${sceneNumber}_${contentHash}.mp4")

    private fun sanitizeSegment(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(80).ifEmpty { "story" }

    companion object {
        private const val PLAN_FILENAME = "visual_plan.json"
        const val DEFAULT_MAX_CACHE_BYTES = 250L * 1024L * 1024L // 250 MB private media cap
        const val DEFAULT_MAX_IMAGES_PER_SESSION = 24
        const val DEFAULT_MAX_VIDEOS_PER_SESSION = 6
    }
}
