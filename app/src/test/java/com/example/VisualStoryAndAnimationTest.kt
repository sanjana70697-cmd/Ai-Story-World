package com.example

import com.example.audio.AudioControllerEvent
import com.example.audio.AudioPlaybackRuntimeState
import com.example.audio.AudioPlayerController
import com.example.audio.ChapterAudioAsset
import com.example.audio.StoryAudioRepository
import com.example.data.AiStoryGenerator
import com.example.data.CloudPreferencesRecord
import com.example.data.CloudStoryRecord
import com.example.data.StoryCloudRepository
import com.example.model.GeneratedStoryContent
import com.example.model.PlaybackResumeEntry
import com.example.model.Story
import com.example.model.StoryCategory
import com.example.model.StoryGenerationRequest
import com.example.model.StoryLanguage
import com.example.model.StoryMood
import com.example.model.StoryScene
import com.example.model.UserProfileState
import com.example.ui.state.StoryWorldViewModel
import com.example.visuals.AiImageToVideoGenerator
import com.example.visuals.AiSceneImageGenerator
import com.example.visuals.AiSceneVisualAnalyzer
import com.example.visuals.CharacterVisualSheet
import com.example.visuals.FalImageToVideoGenerator
import com.example.visuals.GeneratedImageResult
import com.example.visuals.GeneratedVideoResult
import com.example.visuals.LocalStoryVisualRepository
import com.example.visuals.SceneImageRequest
import com.example.visuals.SceneVideoRequest
import com.example.visuals.StoryVisualPlan
import com.example.visuals.VisualMediaValidator
import com.example.visuals.VisualSceneSpec
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class VisualStoryAndAnimationTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `visual plan serializes cleanly and story edits invalidate stale content hash`() {
        val story = createSampleVisualStory("story_hash")
        val plan = buildVisualPlan(story)

        val roundTrip = StoryVisualPlan.fromJsonString(plan.toJsonString())
        assertNotNull(roundTrip)
        assertEquals(plan.storyId, roundTrip!!.storyId)
        assertEquals(plan.contentHash, roundTrip.contentHash)
        assertEquals(plan.characterSheet, roundTrip.characterSheet)
        assertEquals(3, roundTrip.sceneSpecs.size)

        val editedStory = story.copy(
            scenes = story.scenes.mapIndexed { idx, s ->
                if (idx == 1) s.copy(narrativeText = "A sudden storm shattered the brass astrolabe.") else s
            }
        )
        assertNotEquals(
            StoryVisualPlan.computeStoryContentHash(story),
            StoryVisualPlan.computeStoryContentHash(editedStory)
        )
    }

    @Test
    fun `scene image generation anchors scene 2 and 3 to scene 1 character reference and caches locally`() = runTest(testDispatcher) {
        val story = createSampleVisualStory("story_char_ref")
        val fakeAnalyzer = FakeSceneVisualAnalyzer()
        val fakeImgGen = FakeSceneImageGenerator()
        val fakeVidGen = FakeImageToVideoGenerator()
        val repo = LocalStoryVisualRepository(
            visualRootDir = tempFolder.newFolder("visual_cache_ref"),
            sceneAnalyzer = fakeAnalyzer,
            imageGenerator = fakeImgGen,
            videoGenerator = fakeVidGen,
            ioDispatcher = testDispatcher
        )

        val s0 = repo.getOrCreateSceneImage(story, sceneIndex = 0).getOrThrow()
        assertFalse(s0.imageFromCache)
        assertFalse(s0.usedCharacterReference)
        assertNull(fakeImgGen.requests[0].referenceImagePath)
        assertTrue(VisualMediaValidator.isValidPng(File(s0.imagePath!!).readBytes()))

        val s1 = repo.getOrCreateSceneImage(story, sceneIndex = 1).getOrThrow()
        assertTrue(s1.usedCharacterReference)
        assertEquals(s0.imagePath, fakeImgGen.requests[1].referenceImagePath)

        val s2 = repo.getOrCreateSceneImage(story, sceneIndex = 2).getOrThrow()
        assertTrue(s2.usedCharacterReference)
        assertEquals(s0.imagePath, fakeImgGen.requests[2].referenceImagePath)

        // Repeat call hits local cache without triggering another AI image call
        val s1Cached = repo.getOrCreateSceneImage(story, sceneIndex = 1).getOrThrow()
        assertTrue(s1Cached.imageFromCache)
        assertEquals(s1.imagePath, s1Cached.imagePath)
        assertEquals(3, fakeImgGen.requests.size)
        assertEquals(1, fakeAnalyzer.calls)
    }

    @Test
    fun `concurrent requests for identical scene deduplicate into single image call`() = runTest(testDispatcher) {
        val gate = CompletableDeferred<Unit>()
        val story = createSampleVisualStory("story_dedupe_vis")
        val fakeImgGen = FakeSceneImageGenerator(pendingGate = gate)
        val repo = LocalStoryVisualRepository(
            visualRootDir = tempFolder.newFolder("visual_dedupe"),
            sceneAnalyzer = FakeSceneVisualAnalyzer(),
            imageGenerator = fakeImgGen,
            videoGenerator = FakeImageToVideoGenerator(),
            ioDispatcher = testDispatcher
        )

        val d1 = async { repo.getOrCreateSceneImage(story, 0) }
        val d2 = async { repo.getOrCreateSceneImage(story, 0) }
        testDispatcher.scheduler.runCurrent()

        gate.complete(Unit)
        val results = awaitAll(d1, d2)
        assertTrue(results[0].isSuccess && results[1].isSuccess)
        assertEquals(1, fakeImgGen.requests.size)
        assertEquals(results[0].getOrThrow().imagePath, results[1].getOrThrow().imagePath)
    }

    @Test
    fun `mp4 container validator rejects fake placeholders and accepts real ftyp mp4 streams`() {
        val fakeHtml = "<html><body>Placeholder</body></html>".toByteArray()
        assertFalse(VisualMediaValidator.isValidMp4Container(fakeHtml))
        assertFalse(VisualMediaValidator.isValidMp4Container(ByteArray(8)))

        val realMp4 = fakeValidMp4Bytes()
        assertTrue(VisualMediaValidator.isValidMp4Container(realMp4))
    }

    @Test
    fun `fal image-to-video generator polls queue, streams progress, verifies MP4, and rejects missing key or non-MP4 payloads`() = runTest(testDispatcher) {
        val sourcePng = tempFolder.newFile("scene1.png").apply {
            writeBytes(fakeValidPngBytes())
        }
        val spec = VisualSceneSpec(
            sceneNumber = 1,
            title = "Lantern Courtyard",
            visualSummary = "Elara holds a golden lantern in twilight.",
            environmentDetails = "Stone courtyard",
            imagePrompt = "Elara in courtyard",
            cameraMotionPrompt = "Slow push-in as mist swirls around the golden lantern."
        )
        val story = createSampleVisualStory("story_fal")

        // 1. Placeholder / empty key fails honestly
        val unconfiguredGen = FalImageToVideoGenerator(
            apiKeyProvider = { "MY_FAL_API_KEY" },
            ioDispatcher = testDispatcher
        )
        val missingKeyResult = runCatching {
            unconfiguredGen.animateSceneImage(SceneVideoRequest(story, spec, sourcePng)) {}
        }
        assertTrue(missingKeyResult.isFailure)
        assertTrue(missingKeyResult.exceptionOrNull()!!.message!!.contains("FAL_API_KEY"))

        // 2. Full Queue flow: Submit -> IN_QUEUE -> IN_PROGRESS -> COMPLETED -> response_url -> MP4 download
        var statusPolls = 0
        val queueClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                val (code, contentType, bodyBytes) = when {
                    url.endsWith("submit") -> Triple(
                        200,
                        "application/json",
                        """
                        {
                          "status_url": "https://mock.fal/status",
                          "response_url": "https://mock.fal/result"
                        }
                        """.trimIndent().toByteArray()
                    )
                    url == "https://mock.fal/status" -> {
                        statusPolls++
                        val statusJson = when (statusPolls) {
                            1 -> """{"status":"IN_QUEUE","queue_position":2}"""
                            2 -> """{"status":"IN_PROGRESS"}"""
                            else -> """{"status":"COMPLETED"}"""
                        }
                        Triple(200, "application/json", statusJson.toByteArray())
                    }
                    url == "https://mock.fal/result" -> Triple(
                        200,
                        "application/json",
                        """{"video":{"url":"https://mock.cdn/clip.mp4"}}""".toByteArray()
                    )
                    url == "https://mock.cdn/clip.mp4" -> Triple(
                        200,
                        "video/mp4",
                        fakeValidMp4Bytes()
                    )
                    else -> Triple(404, "text/plain", "Not found".toByteArray())
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("OK")
                    .body(bodyBytes.toResponseBody(contentType.toMediaType()))
                    .build()
            })
            .build()

        val progressLog = mutableListOf<String>()
        val workingGen = FalImageToVideoGenerator(
            client = queueClient,
            apiKeyProvider = { "real_test_key_123" },
            ioDispatcher = testDispatcher,
            pollIntervalMs = 1L,
            maxPollAttempts = 10,
            queueSubmitUrl = "https://mock.fal/submit"
        )
        val generated = workingGen.animateSceneImage(SceneVideoRequest(story, spec, sourcePng)) { msg ->
            progressLog.add(msg)
        }
        assertTrue(VisualMediaValidator.isValidMp4Container(generated.mp4Bytes))
        assertTrue(progressLog.any { it.contains("queue", ignoreCase = true) })
        assertTrue(progressLog.any { it.contains("Rendering", ignoreCase = true) })
        assertTrue(progressLog.any { it.contains("MP4", ignoreCase = true) })

        // 3. Corrupted non-MP4 payload from CDN is rejected
        val corruptCdnClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                val (code, contentType, bodyBytes) = when {
                    url.endsWith("submit") -> Triple(
                        200,
                        "application/json",
                        """{"video":{"url":"https://mock.cdn/bad.mp4"}}""".toByteArray()
                    )
                    else -> Triple(200, "text/html", "<html>not video</html>".toByteArray())
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("OK")
                    .body(bodyBytes.toResponseBody(contentType.toMediaType()))
                    .build()
            })
            .build()
        val corruptGen = FalImageToVideoGenerator(
            client = corruptCdnClient,
            apiKeyProvider = { "real_test_key_123" },
            ioDispatcher = testDispatcher,
            pollIntervalMs = 1L,
            queueSubmitUrl = "https://mock.fal/submit"
        )
        val corruptErr = runCatching {
            corruptGen.animateSceneImage(SceneVideoRequest(story, spec, sourcePng)) {}
        }
        assertTrue(corruptErr.isFailure)
        assertTrue(corruptErr.exceptionOrNull()!!.message!!.contains("non-MP4"))
    }

    @Test
    fun `session caps enforce image and video generation limits for cost control`() = runTest(testDispatcher) {
        val story = createSampleVisualStory("story_caps")
        val repo = LocalStoryVisualRepository(
            visualRootDir = tempFolder.newFolder("visual_caps"),
            sceneAnalyzer = FakeSceneVisualAnalyzer(),
            imageGenerator = FakeSceneImageGenerator(),
            videoGenerator = FakeImageToVideoGenerator(),
            maxImagesPerSession = 2,
            maxVideosPerSession = 1,
            ioDispatcher = testDispatcher
        )

        assertTrue(repo.getOrCreateSceneImage(story, 0).isSuccess)
        assertTrue(repo.getOrCreateSceneImage(story, 1).isSuccess)
        val overImageCap = repo.getOrCreateSceneImage(story, 2)
        assertTrue(overImageCap.isFailure)
        assertTrue(overImageCap.exceptionOrNull()!!.message!!.contains("limit"))

        assertTrue(repo.animateScene(story, 0) {}.isSuccess)
        val overVideoCap = repo.animateScene(story, 1) {}
        assertTrue(overVideoCap.isFailure)
        assertTrue(overVideoCap.exceptionOrNull()!!.message!!.contains("limit"))
    }

    @Test
    fun `viewmodel batch illustrates scenes consistently, animates selected scene, and syncs visuals with audio chapter changes`() = runTest(testDispatcher) {
        val fakeAnalyzer = FakeSceneVisualAnalyzer()
        val fakeImgGen = FakeSceneImageGenerator()
        val fakeVidGen = FakeImageToVideoGenerator()
        val visualRepo = LocalStoryVisualRepository(
            visualRootDir = tempFolder.newFolder("vm_visuals"),
            sceneAnalyzer = fakeAnalyzer,
            imageGenerator = fakeImgGen,
            videoGenerator = fakeVidGen,
            ioDispatcher = testDispatcher
        )

        val vm = StoryWorldViewModel(
            currentUserId = "user_1",
            storyGenerator = VisualTestNoOpStoryGen(),
            cloudRepository = VisualTestInMemoryCloudRepo(),
            audioRepository = VisualTestNoOpAudioRepo(),
            audioPlayer = VisualTestFakeAudioPlayer(),
            visualRepository = visualRepo
        )
        advanceUntilIdle()

        val storyId = "story_starlight_compass"
        vm.openStoryInPlayer(storyId)
        vm.selectScene(0)
        advanceUntilIdle()

        // Batch generate illustrations for all chapters in the story
        vm.generateAllSceneImages(storyId)
        advanceUntilIdle()

        val visualStateAfterImgs = vm.uiState.value.activeVisualState
        assertNotNull(visualStateAfterImgs)
        assertFalse(visualStateAfterImgs!!.isBatchGeneratingImages)
        assertEquals(3, visualStateAfterImgs.sceneMediaByIndex.size)
        assertFalse(visualStateAfterImgs.sceneMediaByIndex[0]!!.usedCharacterReference)
        assertTrue(visualStateAfterImgs.sceneMediaByIndex[1]!!.usedCharacterReference)
        assertTrue(visualStateAfterImgs.sceneMediaByIndex[2]!!.usedCharacterReference)

        // Animate only Scene 1 (on-demand selection)
        vm.animateScene(storyId, sceneIndex = 1)
        advanceUntilIdle()

        val afterAnimate = vm.uiState.value.activeVisualState!!
        assertFalse(afterAnimate.sceneMediaByIndex[0]!!.hasVideo)
        assertTrue(afterAnimate.sceneMediaByIndex[1]!!.hasVideo)
        assertTrue(VisualMediaValidator.isValidMp4Container(File(afterAnimate.sceneMediaByIndex[1]!!.videoPath!!).readBytes()))

        // Navigate audio/visual stage to Scene 1 -> synced scene media matches chapter 1 MP4 clip
        vm.nextScene()
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.playerState.currentSceneIndex)
        val activeMediaAtCh2 = vm.uiState.value.activeVisualState?.sceneMediaByIndex?.get(
            vm.uiState.value.playerState.currentSceneIndex
        )
        assertTrue(activeMediaAtCh2?.hasVideo == true)

        // Navigate back to Scene 0 -> synced scene media switches to Scene 0 static illustration
        vm.previousScene()
        advanceUntilIdle()
        assertEquals(0, vm.uiState.value.playerState.currentSceneIndex)
        val activeMediaAtCh1 = vm.uiState.value.activeVisualState?.sceneMediaByIndex?.get(
            vm.uiState.value.playerState.currentSceneIndex
        )
        assertFalse(activeMediaAtCh1?.hasVideo == true)
        assertTrue(activeMediaAtCh1?.hasImage == true)

        // Editing the story clears stale cached visual state
        val story = vm.uiState.value.playerState.activeStory!!
        vm.editStory(
            storyId = story.id,
            title = "Edited Title",
            introduction = story.introduction,
            plotSummary = story.plotSummary,
            scenes = story.scenes,
            ending = story.ending
        )
        advanceUntilIdle()
        assertNull(vm.uiState.value.visualStates[storyId])
    }
}

private fun createSampleVisualStory(id: String): Story = Story(
    id = id,
    title = "The Clockwork Compass",
    subtitle = "Fantasy & Adventure",
    description = "Lyra follows a golden starlight compass through floating ruins.",
    category = StoryCategory.FANTASY_ADVENTURE,
    mood = StoryMood.CINEMATIC,
    language = StoryLanguage.ENGLISH,
    narrator = "AI Story Studio",
    durationMinutes = 8,
    coverRes = R.drawable.img_cover_fantasy,
    mainCharacter = "Lyra Vance",
    introduction = "Above the cloud sea, brass spires hummed softly.",
    plotSummary = "Lyra tracks the starlight needle across three floating islands.",
    ending = "The compass aligned with dawn and restored the sky bridges.",
    scenes = listOf(
        StoryScene(1, "The Obsidian Pier", 90, "Lyra raised her brass lantern beside the midnight pier."),
        StoryScene(2, "Bridge of Gears", 95, "Massive bronze gears turned beneath starry mist as Lyra crossed."),
        StoryScene(3, "Sanctuary of Dawn", 100, "Golden light flooded the ancient dome as the compass locked into place.")
    )
)

private fun buildVisualPlan(story: Story): StoryVisualPlan = StoryVisualPlan(
    storyId = story.id,
    contentHash = StoryVisualPlan.computeStoryContentHash(story),
    characterSheet = CharacterVisualSheet(
        characterName = "Lyra Vance",
        physicalAppearance = "Young explorer with auburn braided hair and determined amber eyes",
        wardrobeAndProps = "Midnight velvet cloak with brass buckles, leather satchel, glowing starlight compass",
        artStyle = "Cinematic painterly concept art, ultra-detailed film frame",
        colorPalette = "Obsidian blue twilight and luminous metallic gold"
    ),
    sceneSpecs = story.scenes.map { scene ->
        VisualSceneSpec(
            sceneNumber = scene.sceneNumber,
            title = scene.title,
            visualSummary = scene.narrativeText,
            environmentDetails = "Floating brass observatory and starry mist",
            imagePrompt = "Lyra Vance in ${scene.title}, ${scene.narrativeText}",
            cameraMotionPrompt = "Slow dolly push-in with drifting golden dust motes."
        )
    }
)

private fun fakeValidPngBytes(): ByteArray = byteArrayOf(
    0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
    0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
    0x00, 0x00, 0x00, 0x10, 0x00, 0x00, 0x00, 0x10,
    0x08, 0x02, 0x00, 0x00, 0x00, 0x00
)

private fun fakeValidMp4Bytes(): ByteArray = byteArrayOf(
    0x00, 0x00, 0x00, 0x18,
    'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
    'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
    0x00, 0x00, 0x02, 0x00,
    0x00, 0x00, 0x00, 0x08
)

private class FakeSceneVisualAnalyzer : AiSceneVisualAnalyzer {
    var calls = 0
    override suspend fun analyzeStoryVisuals(story: Story): StoryVisualPlan {
        calls++
        return buildVisualPlan(story)
    }
}

private class FakeSceneImageGenerator(
    private val pendingGate: CompletableDeferred<Unit>? = null
) : AiSceneImageGenerator {
    val requests = mutableListOf<SceneImageRequest>()
    override suspend fun generateSceneImage(request: SceneImageRequest): GeneratedImageResult {
        requests.add(request)
        pendingGate?.await()
        return GeneratedImageResult(
            pngBytes = fakeValidPngBytes(),
            usedCharacterReference = !request.referenceImagePath.isNullOrBlank()
        )
    }
}

private class FakeImageToVideoGenerator : AiImageToVideoGenerator {
    val requests = mutableListOf<SceneVideoRequest>()
    override suspend fun animateSceneImage(
        request: SceneVideoRequest,
        onProgress: (String) -> Unit
    ): GeneratedVideoResult {
        requests.add(request)
        onProgress("In animation queue (position 1)…")
        onProgress("Rendering AI video frames…")
        return GeneratedVideoResult(
            mp4Bytes = fakeValidMp4Bytes(),
            providerName = "fal.ai Kling v1.6 Image-to-Video"
        )
    }
}

private class VisualTestNoOpStoryGen : AiStoryGenerator {
    override suspend fun generateStory(request: StoryGenerationRequest): GeneratedStoryContent {
        error("Not used")
    }
}

private class VisualTestNoOpAudioRepo : StoryAudioRepository {
    override suspend fun getOrCreateChapterAudio(story: Story, sceneIndex: Int, voiceId: String): Result<ChapterAudioAsset> =
        Result.failure(IllegalStateException("Not used"))

    override suspend fun getOrCreateVoicePreview(storyLanguage: StoryLanguage, voiceId: String): Result<ChapterAudioAsset> =
        Result.failure(IllegalStateException("Not used"))

    override fun hasCachedChapterAudio(story: Story, sceneIndex: Int, voiceId: String): Boolean = false
    override suspend fun clearStoryAudio(storyId: String) = Unit
}

private class VisualTestFakeAudioPlayer : AudioPlayerController {
    private val _runtime = MutableStateFlow(AudioPlaybackRuntimeState())
    override val runtimeState: StateFlow<AudioPlaybackRuntimeState> = _runtime.asStateFlow()
    private val _events = MutableSharedFlow<AudioControllerEvent>()
    override val events: SharedFlow<AudioControllerEvent> = _events.asSharedFlow()

    override fun loadAndPlayChapter(
        storyId: String,
        storyTitle: String,
        chapterTitle: String,
        sceneIndex: Int,
        totalScenes: Int,
        narratorVoiceName: String,
        coverResId: Int,
        filePath: String,
        startPositionMs: Long,
        playbackSpeed: Float,
        volume: Float,
        autoPlay: Boolean
    ) = Unit

    override fun playPreview(filePath: String, voiceId: String, voiceDisplayName: String) = Unit
    override fun stopPreview() = Unit
    override fun play() = Unit
    override fun pause() = Unit
    override fun seekTo(positionMs: Long) = Unit
    override fun seekRelative(deltaMs: Long) = Unit
    override fun setSpeed(speed: Float) = Unit
    override fun setVolume(volume: Float) = Unit
    override fun stop() = Unit
}

private class VisualTestInMemoryCloudRepo : StoryCloudRepository {
    private val storiesFlow = MutableStateFlow<List<CloudStoryRecord>>(emptyList())
    private val prefsFlow = MutableStateFlow<CloudPreferencesRecord?>(null)

    override fun observeUserStories(userId: String): Flow<List<CloudStoryRecord>> = storiesFlow.map { it }
    override fun observePreferences(userId: String): Flow<CloudPreferencesRecord?> = prefsFlow.map { it }

    override suspend fun saveStory(userId: String, story: Story, savedToLibrary: Boolean, favorite: Boolean): Result<String> =
        Result.success("cloud_vis")

    override suspend fun updateStoryContent(
        userId: String,
        storyId: String,
        title: String,
        introduction: String,
        plotSummary: String,
        scenes: List<StoryScene>,
        ending: String
    ): Result<Unit> = Result.success(Unit)

    override suspend fun updateStoryFlags(userId: String, storyId: String, savedToLibrary: Boolean, favorite: Boolean): Result<Unit> =
        Result.success(Unit)

    override suspend fun deleteStory(userId: String, storyId: String): Result<Unit> = Result.success(Unit)

    override suspend fun savePreferences(
        userId: String,
        profile: UserProfileState,
        savedSampleIds: Set<String>,
        favoriteSampleIds: Set<String>,
        recentStoryIds: List<String>,
        listeningHistory: Map<String, PlaybackResumeEntry>
    ): Result<Unit> {
        prefsFlow.value = CloudPreferencesRecord(
            profile = profile,
            savedSampleIds = savedSampleIds,
            favoriteSampleIds = favoriteSampleIds,
            recentStoryIds = recentStoryIds,
            listeningHistory = listeningHistory
        )
        return Result.success(Unit)
    }
}
