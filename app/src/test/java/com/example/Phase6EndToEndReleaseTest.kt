package com.example

import com.example.audio.AiVoiceTtsGenerator
import com.example.audio.AudioControllerEvent
import com.example.audio.AudioPlaybackRuntimeState
import com.example.audio.AudioPlayerController
import com.example.audio.LocalStoryAudioRepository
import com.example.audio.SynthesizedAudioResult
import com.example.audio.TtsSynthesisRequest
import com.example.audio.VoiceCatalog
import com.example.data.AiStoryGenerator
import com.example.data.CloudPreferencesRecord
import com.example.data.CloudStoryRecord
import com.example.data.PagedStoriesResult
import com.example.data.StoryCloudRepository
import com.example.data.WriteRateLimiter
import com.example.firebase.CloudStorageService
import com.example.firebase.CloudStorageUploadResult
import com.example.firebase.StoryAssetFolder
import com.example.model.CloudAudioRef
import com.example.model.CloudSyncStatus
import com.example.model.CloudVisualMediaRef
import com.example.model.GeneratedStoryContent
import com.example.model.PlaybackResumeEntry
import com.example.model.Story
import com.example.model.StoryCategory
import com.example.model.StoryGenerationRequest
import com.example.model.StoryLanguage
import com.example.model.StoryLength
import com.example.model.StoryMood
import com.example.model.StoryScene
import com.example.model.UserProfileState
import com.example.ui.state.StoryWorldViewModel
import com.example.visuals.AiImageToVideoGenerator
import com.example.visuals.AiSceneImageGenerator
import com.example.visuals.AiSceneVisualAnalyzer
import com.example.visuals.CharacterVisualSheet
import com.example.visuals.GeneratedImageResult
import com.example.visuals.GeneratedVideoResult
import com.example.visuals.LocalStoryVisualRepository
import com.example.visuals.SceneImageRequest
import com.example.visuals.SceneVideoRequest
import com.example.visuals.StoryVisualPlan
import com.example.visuals.VisualSceneSpec
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class Phase6EndToEndReleaseTest {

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
    fun `network disconnect sets cloudSyncError and reconnection via syncNow clears error and syncs`() = runTest(testDispatcher) {
        val repo = ToggleableNetworkCloudRepository()
        val vm = StoryWorldViewModel(
            currentUserId = "uid_net",
            storyGenerator = E2EStoryGenerator(),
            cloudRepository = repo,
            ioDispatcher = testDispatcher
        )
        advanceUntilIdle()

        // Simulate offline failure during save & manual sync
        repo.isOffline = true
        vm.updateCreatorTopic("Lanterns over Varanasi")
        vm.generateStory()
        advanceUntilIdle()
        val generated = vm.uiState.value.creatorForm.generatedStory!!
        vm.toggleSaveStory(generated.id)
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.cloudSyncError)

        vm.syncNow()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.syncStatus is CloudSyncStatus.Error)
        assertNotNull(vm.uiState.value.cloudSyncError)

        // Dismiss error banner manually
        vm.dismissCloudSyncError()
        assertNull(vm.uiState.value.cloudSyncError)

        // Simulate reconnect and trigger syncNow
        repo.isOffline = false
        val clockSyncVm = StoryWorldViewModel(
            currentUserId = "uid_net",
            storyGenerator = E2EStoryGenerator(),
            cloudRepository = repo,
            syncRateLimiter = WriteRateLimiter(5, 1_000L, clock = { 50_000L }),
            ioDispatcher = testDispatcher
        )
        advanceUntilIdle()
        repo.isOffline = true
        clockSyncVm.syncNow()
        advanceUntilIdle()
        assertNotNull(clockSyncVm.uiState.value.cloudSyncError)
        assertTrue(clockSyncVm.uiState.value.syncStatus is CloudSyncStatus.Error)

        repo.isOffline = false
        clockSyncVm.syncNow()
        advanceUntilIdle()
        assertNull(clockSyncVm.uiState.value.cloudSyncError)
        assertTrue(clockSyncVm.uiState.value.syncStatus is CloudSyncStatus.Synced)
    }

    @Test
    fun `duplicate generate clicks are ignored while request is in flight and empty topic shows validation`() = runTest(testDispatcher) {
        val gate = CompletableDeferred<Unit>()
        val countingGen = GatedStoryGenerator(gate)
        val repo = ToggleableNetworkCloudRepository()
        val vm = StoryWorldViewModel(
            currentUserId = "uid_dup",
            storyGenerator = countingGen,
            cloudRepository = repo,
            ioDispatcher = testDispatcher
        )
        advanceUntilIdle()

        // Empty topic rejected before network call
        vm.generateStory()
        assertNotNull(vm.uiState.value.creatorForm.topicError)
        assertEquals(0, countingGen.invocations)

        // Valid topic with double-click while in flight
        vm.updateCreatorTopic("Sunken Venetian Observatory")
        vm.generateStory()
        runCurrent()
        vm.generateStory()
        runCurrent()
        assertEquals(1, countingGen.invocations)
        assertTrue(vm.uiState.value.creatorForm.isGenerating)

        gate.complete(Unit)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.creatorForm.isGenerating)
        assertNotNull(vm.uiState.value.creatorForm.generatedStory)
    }

    @Test
    fun `full end to end multilingual story creation audio playback visuals animation delete and session restore`() = runTest(testDispatcher) {
        val repo = ToggleableNetworkCloudRepository()
        val storage = E2EFakeCloudStorage()
        val audioDir = tempFolder.newFolder("e2e_audio")
        val visualDir = tempFolder.newFolder("e2e_visuals")
        val audioRepo = LocalStoryAudioRepository(audioDir, E2ETtsGenerator(), ioDispatcher = testDispatcher)
        val visualRepo = LocalStoryVisualRepository(
            visualRootDir = visualDir,
            sceneAnalyzer = E2ESceneAnalyzer(),
            imageGenerator = E2EImageGenerator(),
            videoGenerator = E2EVideoGenerator(),
            ioDispatcher = testDispatcher
        )
        val playerController = Phase6FakeAudioPlayerController()

        // Session 1: Create Hindi story, edit it, save & favorite, play chapter 2, seek, animate scene
        val vmSession1 = StoryWorldViewModel(
            currentUserId = "uid_e2e",
            storyGenerator = E2EStoryGenerator(),
            cloudRepository = repo,
            audioRepository = audioRepo,
            audioPlayer = playerController,
            visualRepository = visualRepo,
            cloudStorage = storage,
            ioDispatcher = testDispatcher
        )
        advanceUntilIdle()

        vmSession1.updatePreferredLanguage(StoryLanguage.HINDI)
        vmSession1.updateCreatorTopic("चाँदनी में चमकता रहस्यमयी पुस्तकालय")
        vmSession1.updateCreatorCharacter("आर्यन")
        vmSession1.updateCreatorCategory(StoryCategory.FANTASY_ADVENTURE)
        vmSession1.updateCreatorMood(StoryMood.SUSPENSEFUL)
        vmSession1.updateCreatorLength(StoryLength.MEDIUM)
        vmSession1.generateStory()
        advanceUntilIdle()

        val generatedDraft = vmSession1.uiState.value.creatorForm.generatedStory!!
        assertEquals(StoryLanguage.HINDI, generatedDraft.language)
        assertEquals(3, generatedDraft.scenes.size)

        vmSession1.saveGeneratedStoryToLibrary(markFavorite = true)
        advanceUntilIdle()

        val persistedStory = vmSession1.uiState.value.creatorForm.generatedStory!!
        assertFalse(persistedStory.id.startsWith("local_"))
        assertTrue(persistedStory.id in vmSession1.uiState.value.savedStoryIds)
        assertTrue(persistedStory.id in vmSession1.uiState.value.favoriteStoryIds)

        // Edit story and confirm persistence
        val editedScenes = persistedStory.scenes.mapIndexed { idx, s ->
            if (idx == 0) s.copy(title = "Edited Dawn Chapter") else s
        }
        vmSession1.editStory(
            storyId = persistedStory.id,
            title = "Edited Moonlit Archive",
            introduction = "Edited intro text.",
            plotSummary = "Edited plot summary.",
            scenes = editedScenes,
            ending = "Edited ending."
        )
        advanceUntilIdle()
        assertEquals("Edited Moonlit Archive", repo.findStory(persistedStory.id)?.story?.title)

        // Open in player, preview voice, start playback, verify speed/volume/seek/+10s/-10s
        vmSession1.openStoryInPlayer(persistedStory.id)
        advanceUntilIdle()
        vmSession1.previewVoice("Charon")
        advanceUntilIdle()
        assertEquals("Charon", playerController.lastPreviewVoiceId)
        vmSession1.stopVoicePreview()

        vmSession1.selectVoice("Charon")
        vmSession1.togglePlayPause()
        advanceUntilIdle()
        assertTrue(vmSession1.uiState.value.playerState.isPlaying)

        vmSession1.cyclePlaybackSpeed() // 1.0 -> 1.25
        assertEquals(1.25f, vmSession1.uiState.value.playerState.playbackSpeed)
        vmSession1.setVolume(0.65f)
        assertEquals(0.65f, vmSession1.uiState.value.playerState.volume)

        // Advance to Chapter 2 and seek to 25s, +10s (35s), -10s (25s), pause to persist resume
        vmSession1.nextScene()
        advanceUntilIdle()
        assertEquals(1, vmSession1.uiState.value.playerState.currentSceneIndex)
        vmSession1.seekToMs(25_000L)
        vmSession1.forward10Seconds()
        assertEquals(35_000L, vmSession1.uiState.value.playerState.elapsedMsInScene)
        vmSession1.rewind10Seconds()
        assertEquals(25_000L, vmSession1.uiState.value.playerState.elapsedMsInScene)
        vmSession1.pausePlayback()
        advanceUntilIdle()

        // Generate all scene illustrations + real MP4 animation on Scene 1 (with character reference)
        vmSession1.generateAllSceneImages(persistedStory.id)
        advanceUntilIdle()
        val visualAfterBatch = vmSession1.uiState.value.visualStateFor(persistedStory.id)!!
        assertEquals(3, visualAfterBatch.sceneMediaByIndex.size)
        assertTrue(visualAfterBatch.sceneMediaByIndex[1]?.usedCharacterReference == true)

        vmSession1.animateScene(persistedStory.id, sceneIndex = 1)
        advanceUntilIdle()
        val animatedMedia = vmSession1.uiState.value.visualStateFor(persistedStory.id)!!.sceneMediaByIndex[1]!!
        assertTrue(animatedMedia.hasVideo)
        assertTrue(File(animatedMedia.videoPath!!).exists())

        // Simulate App Restart & Session Restoration in fresh ViewModel instance
        val vmSession2 = StoryWorldViewModel(
            currentUserId = "uid_e2e",
            storyGenerator = E2EStoryGenerator(),
            cloudRepository = repo,
            audioRepository = audioRepo,
            audioPlayer = Phase6FakeAudioPlayerController(),
            visualRepository = visualRepo,
            cloudStorage = storage,
            ioDispatcher = testDispatcher
        )
        advanceUntilIdle()

        assertEquals(StoryLanguage.HINDI, vmSession2.uiState.value.profile.preferredLanguage)
        assertEquals("Charon", vmSession2.uiState.value.profile.preferredVoiceId)
        assertTrue(persistedStory.id in vmSession2.uiState.value.savedStoryIds)
        assertTrue(persistedStory.id in vmSession2.uiState.value.favoriteStoryIds)

        vmSession2.openStoryInPlayer(persistedStory.id)
        advanceUntilIdle()
        assertEquals(1, vmSession2.uiState.value.playerState.currentSceneIndex)
        assertEquals(25_000L, vmSession2.uiState.value.playerState.elapsedMsInScene)

        // Delete story and verify full cleanup
        vmSession2.deleteStory(persistedStory.id)
        advanceUntilIdle()
        assertFalse(vmSession2.uiState.value.stories.any { it.id == persistedStory.id })
        assertNull(repo.findStory(persistedStory.id))
    }
}

private class ToggleableNetworkCloudRepository : StoryCloudRepository {
    var isOffline: Boolean = false
    private val stories = mutableListOf<CloudStoryRecord>()
    private val storiesFlow = MutableStateFlow<List<CloudStoryRecord>>(emptyList())
    private val prefsFlow = MutableStateFlow<CloudPreferencesRecord?>(null)

    fun findStory(id: String): CloudStoryRecord? = stories.firstOrNull { it.story.id == id }

    private fun emit() {
        storiesFlow.value = stories.toList()
    }

    override fun observeUserStories(userId: String): Flow<List<CloudStoryRecord>> = storiesFlow.map { it }

    override fun observePreferences(userId: String): Flow<CloudPreferencesRecord?> = prefsFlow.map { it }

    override suspend fun saveStory(userId: String, story: Story, savedToLibrary: Boolean, favorite: Boolean): Result<String> {
        if (isOffline) return Result.failure(IllegalStateException("Network offline"))
        val id = if (story.id.startsWith("local_") || story.id.isBlank()) "cloud_${stories.size + 1}" else story.id
        val record = CloudStoryRecord(story.copy(id = id), savedToLibrary, favorite)
        stories.removeAll { it.story.id == id }
        stories.add(0, record)
        emit()
        return Result.success(id)
    }

    override suspend fun updateStoryContent(
        userId: String,
        storyId: String,
        title: String,
        introduction: String,
        plotSummary: String,
        scenes: List<StoryScene>,
        ending: String
    ): Result<Unit> {
        if (isOffline) return Result.failure(IllegalStateException("Network offline"))
        val idx = stories.indexOfFirst { it.story.id == storyId }
        if (idx >= 0) {
            val cur = stories[idx]
            stories[idx] = cur.copy(
                story = cur.story.copy(
                    title = title,
                    introduction = introduction,
                    plotSummary = plotSummary,
                    description = plotSummary,
                    scenes = scenes,
                    ending = ending
                )
            )
            emit()
        }
        return Result.success(Unit)
    }

    override suspend fun updateStoryFlags(userId: String, storyId: String, savedToLibrary: Boolean, favorite: Boolean): Result<Unit> {
        if (isOffline) return Result.failure(IllegalStateException("Network offline"))
        val idx = stories.indexOfFirst { it.story.id == storyId }
        if (idx >= 0) {
            stories[idx] = stories[idx].copy(savedToLibrary = savedToLibrary, favorite = favorite)
            emit()
        }
        return Result.success(Unit)
    }

    override suspend fun deleteStory(userId: String, storyId: String): Result<Unit> {
        if (isOffline) return Result.failure(IllegalStateException("Network offline"))
        stories.removeAll { it.story.id == storyId }
        emit()
        return Result.success(Unit)
    }

    override suspend fun savePreferences(
        userId: String,
        profile: UserProfileState,
        savedSampleIds: Set<String>,
        favoriteSampleIds: Set<String>,
        recentStoryIds: List<String>,
        listeningHistory: Map<String, PlaybackResumeEntry>
    ): Result<Unit> {
        if (isOffline) return Result.failure(IllegalStateException("Network offline"))
        prefsFlow.value = CloudPreferencesRecord(
            profile = profile,
            savedSampleIds = savedSampleIds,
            favoriteSampleIds = favoriteSampleIds,
            recentStoryIds = recentStoryIds,
            listeningHistory = listeningHistory
        )
        return Result.success(Unit)
    }

    override suspend fun syncStoryMediaRefs(
        userId: String,
        storyId: String,
        audioRefs: Map<Int, CloudAudioRef>?,
        mediaRefs: Map<Int, CloudVisualMediaRef>?
    ): Result<Unit> {
        if (isOffline) return Result.failure(IllegalStateException("Network offline"))
        val idx = stories.indexOfFirst { it.story.id == storyId }
        if (idx >= 0) {
            val cur = stories[idx]
            stories[idx] = cur.copy(
                story = cur.story.copy(
                    cloudAudioRefs = audioRefs ?: cur.story.cloudAudioRefs,
                    cloudMediaRefs = mediaRefs ?: cur.story.cloudMediaRefs
                )
            )
            emit()
        }
        return Result.success(Unit)
    }

    override suspend fun loadStoriesPage(userId: String, pageSize: Int, afterStoryId: String?): Result<PagedStoriesResult> =
        Result.success(PagedStoriesResult(emptyList(), hasMore = false, nextCursorStoryId = null))

    override suspend fun fetchAllStoriesForBackup(userId: String): Result<List<CloudStoryRecord>> =
        if (isOffline) Result.failure(IllegalStateException("Network offline")) else Result.success(stories.toList())

    override suspend fun restoreStoriesBatch(userId: String, records: List<CloudStoryRecord>): Result<Int> =
        if (isOffline) Result.failure(IllegalStateException("Network offline")) else Result.success(records.size)

    override suspend fun refreshFromServer(userId: String): Result<Long> =
        if (isOffline) Result.failure(IllegalStateException("Network offline")) else {
            emit()
            Result.success(System.currentTimeMillis())
        }
}

private class E2EStoryGenerator : AiStoryGenerator {
    override suspend fun generateStory(request: StoryGenerationRequest): GeneratedStoryContent {
        val isHindi = request.language == StoryLanguage.HINDI
        return GeneratedStoryContent(
            title = if (isHindi) "चाँदनी का पुस्तकालय" else "Moonlit Observatory",
            introduction = if (isHindi) "आर्यन चाँदनी जंगल में प्रवेश करता है।" else "Aryan enters the silver forest.",
            plotSummary = if (isHindi) "एक रहस्यमयी लालटेन समय के द्वार खोलती है।" else "A lantern unlocks a hidden sky vault.",
            scenes = (1..request.length.targetScenes).map { num ->
                StoryScene(
                    sceneNumber = num,
                    title = if (isHindi) "अध्याय $num" else "Chapter $num",
                    durationSeconds = 90,
                    narrativeText = "Scene $num narrative featuring ${request.mainCharacter.ifBlank { "Hero" }}."
                )
            },
            ending = if (isHindi) "प्रकाश लौट आता है।" else "Light returns."
        )
    }
}

private class GatedStoryGenerator(private val gate: CompletableDeferred<Unit>) : AiStoryGenerator {
    var invocations: Int = 0
    override suspend fun generateStory(request: StoryGenerationRequest): GeneratedStoryContent {
        invocations++
        gate.await()
        return E2EStoryGenerator().generateStory(request)
    }
}

private class E2ETtsGenerator : AiVoiceTtsGenerator {
    override suspend fun synthesizeSpeech(request: TtsSynthesisRequest): SynthesizedAudioResult =
        SynthesizedAudioResult(audioBytes = sampleWavBytes(), mimeType = "audio/wav")
}

private class E2ESceneAnalyzer : AiSceneVisualAnalyzer {
    override suspend fun analyzeStoryVisuals(story: Story): StoryVisualPlan = StoryVisualPlan(
        storyId = story.id,
        contentHash = StoryVisualPlan.computeStoryContentHash(story),
        characterSheet = CharacterVisualSheet(
            characterName = story.mainCharacter,
            physicalAppearance = "Tall astronomer in silver spectacles",
            wardrobeAndProps = "Midnight cloak and brass astrolabe",
            artStyle = "Cinematic golden realism",
            colorPalette = "Matte black and warm champagne gold"
        ),
        sceneSpecs = story.scenes.map { scene ->
            VisualSceneSpec(scene.sceneNumber, scene.title, "Visual summary ${scene.sceneNumber}", "Gold mist", "Hero enters", "Wide shot")
        }
    )
}

private class E2EImageGenerator : AiSceneImageGenerator {
    override suspend fun generateSceneImage(request: SceneImageRequest): GeneratedImageResult =
        GeneratedImageResult(
            pngBytes = samplePngBytes(),
            usedCharacterReference = !request.referenceImagePath.isNullOrBlank()
        )
}

private class E2EVideoGenerator : AiImageToVideoGenerator {
    override suspend fun animateSceneImage(request: SceneVideoRequest, onProgress: (String) -> Unit): GeneratedVideoResult {
        onProgress("Uploading reference image…")
        onProgress("Rendering motion frames…")
        return GeneratedVideoResult(mp4Bytes = sampleMp4Bytes(), providerName = "Kling")
    }
}

private class Phase6FakeAudioPlayerController : AudioPlayerController {
    private val _runtime = MutableStateFlow(AudioPlaybackRuntimeState())
    override val runtimeState: StateFlow<AudioPlaybackRuntimeState> = _runtime.asStateFlow()
    private val _events = MutableSharedFlow<AudioControllerEvent>()
    override val events: SharedFlow<AudioControllerEvent> = _events.asSharedFlow()
    var lastPreviewVoiceId: String? = null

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
    ) {
        _runtime.value = _runtime.value.copy(
            activeStoryId = storyId,
            activeSceneIndex = sceneIndex,
            isPrepared = true,
            isPlaying = autoPlay,
            positionMs = startPositionMs,
            durationMs = 90_000L,
            playbackSpeed = playbackSpeed,
            volume = volume
        )
    }

    override fun playPreview(filePath: String, voiceId: String, voiceDisplayName: String) {
        lastPreviewVoiceId = voiceId
        _runtime.value = _runtime.value.copy(isPreviewPlaying = true, previewVoiceId = voiceId)
    }

    override fun stopPreview() {
        _runtime.value = _runtime.value.copy(isPreviewPlaying = false, previewVoiceId = null)
    }

    override fun play() {
        _runtime.value = _runtime.value.copy(isPlaying = true)
    }

    override fun pause() {
        _runtime.value = _runtime.value.copy(isPlaying = false)
    }

    override fun seekTo(positionMs: Long) {
        _runtime.value = _runtime.value.copy(positionMs = positionMs)
    }

    override fun seekRelative(deltaMs: Long) {
        _runtime.value = _runtime.value.copy(positionMs = (_runtime.value.positionMs + deltaMs).coerceAtLeast(0L))
    }

    override fun setSpeed(speed: Float) {
        _runtime.value = _runtime.value.copy(playbackSpeed = speed)
    }

    override fun setVolume(volume: Float) {
        _runtime.value = _runtime.value.copy(volume = volume)
    }

    override fun stop() {
        _runtime.value = AudioPlaybackRuntimeState()
    }
}

private class E2EFakeCloudStorage : CloudStorageService {
    private val data = mutableMapOf<String, ByteArray>()
    override suspend fun uploadProfileImage(userId: String, bytes: ByteArray, mimeType: String): Result<CloudStorageUploadResult> =
        Result.success(CloudStorageUploadResult("users/$userId/profile/avatar.png", "https://example.com/avatar.png", mimeType, bytes.size.toLong()))

    override suspend fun uploadStoryAsset(userId: String, storyId: String, folder: StoryAssetFolder, fileName: String, bytes: ByteArray, mimeType: String): Result<CloudStorageUploadResult> {
        val path = "users/$userId/stories/$storyId/${folder.segment}/$fileName"
        data[path] = bytes
        return Result.success(CloudStorageUploadResult(path, "https://example.com/$path", mimeType, bytes.size.toLong()))
    }

    override suspend fun downloadBytes(userId: String, storagePathOrUrl: String): Result<ByteArray> =
        data[storagePathOrUrl]?.let { Result.success(it) } ?: Result.failure(NoSuchElementException(storagePathOrUrl))

    override suspend fun deleteObject(userId: String, storagePath: String): Result<Unit> {
        data.remove(storagePath)
        return Result.success(Unit)
    }

    override suspend fun deleteStoryAssets(userId: String, storagePaths: List<String>): Result<Unit> {
        storagePaths.forEach { data.remove(it) }
        return Result.success(Unit)
    }
}

private fun samplePngBytes(): ByteArray = byteArrayOf(
    0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
    0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
    0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
    0x08, 0x02, 0x00, 0x00, 0x00, 0x90.toByte(), 0x77, 0x53, 0xDE.toByte()
)

private fun sampleMp4Bytes(): ByteArray = byteArrayOf(
    0x00, 0x00, 0x00, 0x18,
    'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
    'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
    0x00, 0x00, 0x02, 0x00,
    0x00, 0x00, 0x00, 0x08
)

private fun sampleWavBytes(): ByteArray = ByteArray(44 + 48_000 * 35) { i ->
    when (i) {
        0 -> 'R'.code.toByte()
        1 -> 'I'.code.toByte()
        2 -> 'F'.code.toByte()
        3 -> 'F'.code.toByte()
        8 -> 'W'.code.toByte()
        9 -> 'A'.code.toByte()
        10 -> 'V'.code.toByte()
        11 -> 'E'.code.toByte()
        else -> 0x00
    }
}
