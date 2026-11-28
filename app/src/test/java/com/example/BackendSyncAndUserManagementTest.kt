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
import com.example.data.StoryBackupManager
import com.example.data.StoryCloudRepository
import com.example.data.WriteRateLimiter
import com.example.firebase.CloudStorageService
import com.example.firebase.CloudStorageUploadResult
import com.example.firebase.FirebaseRestCloudStorageService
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
import com.example.model.coverDrawableForCategory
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
class BackendSyncAndUserManagementTest {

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
    fun `WriteRateLimiter enforces sliding window limit and resets after window expires`() {
        var nowMs = 10_000L
        val limiter = WriteRateLimiter(
            maxActionsInWindow = 3,
            windowMillis = 5_000L,
            clock = { nowMs }
        )

        assertTrue(limiter.tryAcquire())
        nowMs += 1_000L
        assertTrue(limiter.tryAcquire())
        nowMs += 1_000L
        assertTrue(limiter.tryAcquire())

        // 4th attempt inside 5s window should fail
        assertFalse(limiter.tryAcquire())
        assertEquals(3_000L, limiter.remainingCooldownMillis())

        // Advance past oldest timestamp expiration (10_000 + 5_000 + 1)
        nowMs = 15_001L
        assertEquals(0L, limiter.remainingCooldownMillis())
        assertTrue(limiter.tryAcquire())
    }

    @Test
    fun `StoryBackupManager exports and validates roundtrip while rejecting malformed payloads`() {
        val story = createCloudStory("story_backup_1", "Moonlit Archivist", createdAtMillis = 1_700_000_000_000L).copy(
            cloudAudioRefs = mapOf(
                0 to CloudAudioRef(
                    sceneIndex = 0,
                    voiceId = "aria_cinema",
                    storagePath = "users/uid_1/stories/story_backup_1/audio/ch_1.wav",
                    downloadUrl = "https://firebasestorage.googleapis.com/v0/b/bucket/o/ch_1.wav?alt=media",
                    durationMs = 42_000L
                )
            ),
            cloudMediaRefs = mapOf(
                0 to CloudVisualMediaRef(
                    sceneIndex = 0,
                    imageStoragePath = "users/uid_1/stories/story_backup_1/images/scene_1.png",
                    imageDownloadUrl = "https://firebasestorage.googleapis.com/v0/b/bucket/o/scene_1.png?alt=media",
                    videoStoragePath = "users/uid_1/stories/story_backup_1/videos/scene_1.mp4",
                    videoDownloadUrl = "https://firebasestorage.googleapis.com/v0/b/bucket/o/scene_1.mp4?alt=media"
                )
            )
        )

        val json = StoryBackupManager.exportToJson(
            userId = "uid_1",
            profile = UserProfileState(
                uid = "uid_1",
                storytellerName = "Aanya",
                preferredLanguage = StoryLanguage.HINDI,
                preferredVoiceId = "Charon",
                autoPlayNextScene = false,
                highQualityAudio = true,
                profileImageUrl = "https://firebasestorage.googleapis.com/v0/b/bucket/o/avatar.jpg?alt=media",
                profileStoragePath = "users/uid_1/profile/avatar.jpg"
            ),
            savedSampleIds = setOf("story_obsidian_citadel"),
            favoriteSampleIds = setOf("story_velvet_balcony"),
            recentStoryIds = listOf("story_backup_1"),
            resumeHistory = mapOf(
                "story_backup_1" to PlaybackResumeEntry("story_backup_1", sceneIndex = 1, positionMs = 14_500L, durationMs = 60_000L)
            ),
            userStories = listOf(story),
            savedStoryIds = setOf("story_backup_1"),
            favoriteStoryIds = setOf("story_backup_1"),
            exportedAtMillis = 1_700_000_123_000L
        )

        val parsed = StoryBackupManager.parseAndValidate(json).getOrThrow()
        assertEquals(StoryBackupManager.CURRENT_SCHEMA_VERSION, parsed.schemaVersion)
        assertEquals("uid_1", parsed.sourceUserId)
        assertEquals("Aanya", parsed.preferences.profile.storytellerName)
        assertEquals(StoryLanguage.HINDI, parsed.preferences.profile.preferredLanguage)
        assertEquals("Charon", parsed.preferences.profile.preferredVoiceId)
        assertFalse(parsed.preferences.profile.autoPlayNextScene)
        assertEquals("users/uid_1/profile/avatar.jpg", parsed.preferences.profile.profileStoragePath)
        assertEquals(1, parsed.stories.size)
        val restored = parsed.stories.first()
        assertEquals("story_backup_1", restored.story.id)
        assertEquals("Moonlit Archivist", restored.story.title)
        assertTrue(restored.savedToLibrary)
        assertTrue(restored.favorite)
        assertEquals("users/uid_1/stories/story_backup_1/audio/ch_1.wav", restored.story.cloudAudioRefs[0]?.storagePath)
        assertEquals("users/uid_1/stories/story_backup_1/videos/scene_1.mp4", restored.story.cloudMediaRefs[0]?.videoStoragePath)
        assertEquals(14_500L, parsed.preferences.listeningHistory["story_backup_1"]?.positionMs)

        // Reject invalid payloads
        assertTrue(StoryBackupManager.parseAndValidate("").isFailure)
        assertTrue(StoryBackupManager.parseAndValidate("not-json").isFailure)
        assertTrue(StoryBackupManager.parseAndValidate("""{"format":"WRONG","schemaVersion":1,"preferences":{}}""").isFailure)
        assertTrue(StoryBackupManager.parseAndValidate("""{"format":"AI_STORY_WORLD_BACKUP_V1","schemaVersion":99,"preferences":{}}""").isFailure)
        val oversized = "x".repeat(StoryBackupManager.MAX_BACKUP_JSON_BYTES + 128)
        assertTrue(StoryBackupManager.parseAndValidate(oversized).isFailure)
    }

    @Test
    fun `CloudStorage path helpers sanitize segments and enforce per-user scope`() {
        val profilePath = FirebaseRestCloudStorageService.buildProfilePath("user/123", "../avatar final.png")
        assertEquals("users/user_123/profile/.._avatar_final.png", profilePath)

        val assetPath = FirebaseRestCloudStorageService.buildStoryAssetPath(
            userId = "uid_abc",
            storyId = "story 01/test",
            folder = StoryAssetFolder.VIDEOS,
            fileName = "clip 1.mp4"
        )
        assertEquals("users/uid_abc/stories/story_01_test/videos/clip_1.mp4", assetPath)
    }

    @Test
    fun `uploadProfilePhoto stores avatar in Cloud Storage and syncs profileImageUrl to Firestore preferences`() = runTest(testDispatcher) {
        val repo = Phase5InMemoryCloudRepository("uid_1")
        val storage = FakeCloudStorageService()
        val vm = createViewModel(userId = "uid_1", repo = repo, storage = storage)
        advanceUntilIdle()

        vm.uploadProfilePhoto(fakePngBytes(), "image/png")
        advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.isUploadingProfilePhoto)
        assertNull(state.backupErrorMessage)
        assertTrue(state.profile.profileStoragePath.startsWith("users/uid_1/profile/"))
        assertTrue(state.profile.profileImageUrl.contains("users%2Fuid_1%2Fprofile%2F"))
        assertEquals(state.profile.profileImageUrl, repo.lastSavedPrefs?.profile?.profileImageUrl)
        assertEquals(state.profile.profileStoragePath, repo.lastSavedPrefs?.profile?.profileStoragePath)
    }

    @Test
    fun `cloud pagination loads next page beyond live listener limit without duplicates`() = runTest(testDispatcher) {
        val repo = Phase5InMemoryCloudRepository("uid_page")
        // Seed 30 stories (> LIVE_LISTENER_LIMIT = 25)
        val seeded = (1..30).map { idx ->
            CloudStoryRecord(
                story = createCloudStory(
                    id = "cloud_$idx",
                    title = "Chronicle #$idx",
                    createdAtMillis = 1_700_000_000_000L + (31 - idx) * 1000L
                ),
                savedToLibrary = true,
                favorite = idx % 2 == 0
            )
        }
        repo.seedStories(seeded)

        val vm = createViewModel(userId = "uid_page", repo = repo, storage = FakeCloudStorageService())
        advanceUntilIdle()

        // First 25 live cloud stories + sample stories
        assertTrue(vm.uiState.value.hasMoreCloudStories)
        assertEquals(25, vm.uiState.value.stories.count { it.id.startsWith("cloud_") })

        vm.loadMoreCloudStories()
        advanceUntilIdle()

        val loadedCloudIds = vm.uiState.value.stories.filter { it.id.startsWith("cloud_") }.map { it.id }
        assertEquals(30, loadedCloudIds.size)
        assertEquals(30, loadedCloudIds.distinct().size)
        assertFalse(vm.uiState.value.hasMoreCloudStories)
    }

    @Test
    fun `deleteStory stops playback, deletes Cloud Storage assets, clears local audio and visuals, and updates Firestore`() = runTest(testDispatcher) {
        val storyId = "cloud_del_1"
        val story = createCloudStory(storyId, "Shattered Lantern").copy(
            cloudAudioRefs = mapOf(
                0 to CloudAudioRef(
                    sceneIndex = 0,
                    voiceId = VoiceCatalog.DEFAULT_VOICE_ID,
                    storagePath = "users/uid_del/stories/$storyId/audio/ch_1.wav",
                    downloadUrl = "https://example.com/ch_1.wav",
                    durationMs = 12_000L
                )
            ),
            cloudMediaRefs = mapOf(
                0 to CloudVisualMediaRef(
                    sceneIndex = 0,
                    imageStoragePath = "users/uid_del/stories/$storyId/images/scene_1.png",
                    videoStoragePath = "users/uid_del/stories/$storyId/videos/scene_1.mp4"
                )
            )
        )
        val repo = Phase5InMemoryCloudRepository("uid_del").apply {
            seedStories(listOf(CloudStoryRecord(story, savedToLibrary = true, favorite = true)))
        }
        val storage = FakeCloudStorageService()
        val audioDir = tempFolder.newFolder("audio_del")
        val visualDir = tempFolder.newFolder("visual_del")
        val audioRepo = LocalStoryAudioRepository(audioDir, FakeTtsGenerator(), ioDispatcher = testDispatcher)
        val visualRepo = LocalStoryVisualRepository(
            visualRootDir = visualDir,
            sceneAnalyzer = FakeAnalyzer(),
            imageGenerator = FakeImageGen(),
            videoGenerator = FakeVideoGen(),
            ioDispatcher = testDispatcher
        )

        val vm = StoryWorldViewModel(
            currentUserId = "uid_del",
            storyGenerator = NoOpStoryGen(),
            cloudRepository = repo,
            audioRepository = audioRepo,
            audioPlayer = NoOpAudioPlayer(),
            visualRepository = visualRepo,
            cloudStorage = storage
        )
        advanceUntilIdle()

        // Generate local cached media for this story and set it active in player
        audioRepo.getOrCreateChapterAudio(story, 0, VoiceCatalog.DEFAULT_VOICE_ID).getOrThrow()
        visualRepo.getOrCreateSceneImage(story, 0).getOrThrow()
        assertTrue(audioRepo.hasCachedChapterAudio(story, 0, VoiceCatalog.DEFAULT_VOICE_ID))
        assertTrue(visualRepo.loadCachedVisualState(story).sceneMediaByIndex[0]?.imagePath != null)

        vm.openStoryInPlayer(storyId)
        advanceUntilIdle()
        assertEquals(storyId, vm.uiState.value.playerState.activeStory?.id)

        // Delete story
        vm.deleteStory(storyId)
        advanceUntilIdle()

        assertFalse(vm.uiState.value.stories.any { it.id == storyId })
        assertFalse(storyId in repo.currentStoryIds())
        assertTrue(storage.deletedPaths.contains("users/uid_del/stories/$storyId/audio/ch_1.wav"))
        assertTrue(storage.deletedPaths.contains("users/uid_del/stories/$storyId/images/scene_1.png"))
        assertTrue(storage.deletedPaths.contains("users/uid_del/stories/$storyId/videos/scene_1.mp4"))
        assertFalse(audioRepo.hasCachedChapterAudio(story, 0, VoiceCatalog.DEFAULT_VOICE_ID))
        assertNull(visualRepo.loadCachedVisualState(story).sceneMediaByIndex[0]?.imagePath)
        assertFalse(storyId == vm.uiState.value.playerState.activeStory?.id)
    }

    @Test
    fun `multi-device sync uploads chapter audio & visual refs on device A and hydrates them on device B`() = runTest(testDispatcher) {
        val storyId = "cloud_sync_media"
        val story = createCloudStory(storyId, "Echoes of Solstice")
        val sharedRepo = Phase5InMemoryCloudRepository("uid_multi").apply {
            seedStories(listOf(CloudStoryRecord(story, savedToLibrary = true, favorite = false)))
        }
        val sharedStorage = FakeCloudStorageService()

        // Device A repositories & ViewModel
        val audioRepoA = LocalStoryAudioRepository(tempFolder.newFolder("audio_devA"), FakeTtsGenerator(), ioDispatcher = testDispatcher)
        val visualRepoA = LocalStoryVisualRepository(
            visualRootDir = tempFolder.newFolder("vis_devA"),
            sceneAnalyzer = FakeAnalyzer(),
            imageGenerator = FakeImageGen(),
            videoGenerator = FakeVideoGen(),
            ioDispatcher = testDispatcher
        )
        val deviceA = StoryWorldViewModel(
            currentUserId = "uid_multi",
            storyGenerator = NoOpStoryGen(),
            cloudRepository = sharedRepo,
            audioRepository = audioRepoA,
            audioPlayer = NoOpAudioPlayer(),
            visualRepository = visualRepoA,
            cloudStorage = sharedStorage,
            ioDispatcher = testDispatcher
        )
        advanceUntilIdle()

        // Generate illustration + chapter audio on Device A
        deviceA.generateSceneImage(storyId, sceneIndex = 0)
        deviceA.openStoryInPlayer(storyId)
        deviceA.togglePlayPause()
        advanceUntilIdle()

        val syncedRecord = sharedRepo.findStory(storyId)!!
        assertTrue(syncedRecord.story.cloudMediaRefs[0]?.imageStoragePath?.isNotBlank() == true)
        assertTrue(syncedRecord.story.cloudAudioRefs[0]?.storagePath?.isNotBlank() == true)

        // Device B has empty local cache and failing generators to prove hydration comes from Cloud Storage
        val audioRepoB = LocalStoryAudioRepository(tempFolder.newFolder("audio_devB"), FailingTtsGenerator(), ioDispatcher = testDispatcher)
        val visualRepoB = LocalStoryVisualRepository(
            visualRootDir = tempFolder.newFolder("vis_devB"),
            sceneAnalyzer = FakeAnalyzer(),
            imageGenerator = FailingImageGen(),
            videoGenerator = FakeVideoGen(),
            ioDispatcher = testDispatcher
        )
        val deviceB = StoryWorldViewModel(
            currentUserId = "uid_multi",
            storyGenerator = NoOpStoryGen(),
            cloudRepository = sharedRepo,
            audioRepository = audioRepoB,
            audioPlayer = NoOpAudioPlayer(),
            visualRepository = visualRepoB,
            cloudStorage = sharedStorage,
            ioDispatcher = testDispatcher
        )
        advanceUntilIdle()

        val storyOnB = deviceB.uiState.value.stories.first { it.id == storyId }
        deviceB.loadCachedVisuals(storyId)
        deviceB.openStoryInPlayer(storyOnB.id)
        deviceB.togglePlayPause()
        advanceUntilIdle()

        // Both visual illustration and chapter audio are now hydrated into Device B's local cache!
        assertNotNull(deviceB.uiState.value.visualStateFor(storyId)?.sceneMediaByIndex?.get(0)?.imagePath)
        assertTrue(audioRepoB.hasCachedChapterAudio(storyOnB, 0, VoiceCatalog.DEFAULT_VOICE_ID))
    }

    @Test
    fun `backup export and restore transfers stories, flags, language, voice, and playback resume into fresh session`() = runTest(testDispatcher) {
        val story = createCloudStory("cloud_bk_1", "Celestial Harbor")
        val sourceRepo = Phase5InMemoryCloudRepository("uid_src").apply {
            seedStories(listOf(CloudStoryRecord(story, savedToLibrary = true, favorite = true)))
        }
        val sourceVm = createViewModel("uid_src", sourceRepo, FakeCloudStorageService())
        advanceUntilIdle()

        sourceVm.updateStorytellerName("Rohan")
        sourceVm.updatePreferredLanguage(StoryLanguage.HINDI)
        sourceVm.selectVoice("Charon")
        sourceVm.openStoryInPlayer(story.id)
        sourceVm.seekToMs(21_000L)
        sourceVm.pausePlayback()
        advanceUntilIdle()

        val backupJson = sourceVm.buildBackupJsonPayload().getOrThrow()

        // Fresh empty repository for restore target
        val targetRepo = Phase5InMemoryCloudRepository("uid_dst")
        val targetVm = createViewModel("uid_dst", targetRepo, FakeCloudStorageService())
        advanceUntilIdle()

        targetVm.restoreFromBackupJson(backupJson)
        advanceUntilIdle()

        val dstState = targetVm.uiState.value
        assertEquals("Rohan", dstState.profile.storytellerName)
        assertEquals(StoryLanguage.HINDI, dstState.profile.preferredLanguage)
        assertEquals("Charon", dstState.profile.preferredVoiceId)
        assertTrue(dstState.stories.any { it.id == "cloud_bk_1" && it.title == "Celestial Harbor" })
        assertTrue("cloud_bk_1" in dstState.savedStoryIds)
        assertTrue("cloud_bk_1" in dstState.favoriteStoryIds)
        assertEquals(21_000L, dstState.resumePositions["cloud_bk_1"]?.positionMs)
        assertTrue(targetRepo.currentStoryIds().contains("cloud_bk_1"))
    }

    @Test
    fun `syncNow updates CloudSyncStatus to Synced and rate-limits rapid duplicate taps`() = runTest(testDispatcher) {
        var now = 1_000L
        val repo = Phase5InMemoryCloudRepository("uid_sync")
        val vm = StoryWorldViewModel(
            currentUserId = "uid_sync",
            storyGenerator = NoOpStoryGen(),
            cloudRepository = repo,
            syncRateLimiter = WriteRateLimiter(maxActionsInWindow = 1, windowMillis = 15_000L, clock = { now })
        )
        advanceUntilIdle()

        vm.syncNow()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.syncStatus is CloudSyncStatus.Synced)
        assertEquals(1, repo.refreshCalls)

        // Immediate second tap should be rate-limited
        vm.syncNow()
        advanceUntilIdle()
        assertEquals(1, repo.refreshCalls)
        assertTrue(vm.uiState.value.backupStatusMessage?.contains("Try again") == true)
    }

    // --- Helpers & Fakes ---

    private fun createViewModel(
        userId: String,
        repo: StoryCloudRepository,
        storage: CloudStorageService
    ): StoryWorldViewModel = StoryWorldViewModel(
        currentUserId = userId,
        storyGenerator = NoOpStoryGen(),
        cloudRepository = repo,
        cloudStorage = storage
    )

    private fun createCloudStory(
        id: String,
        title: String,
        createdAtMillis: Long = 1_700_000_000_000L
    ): Story = Story(
        id = id,
        title = title,
        subtitle = "AI Original • English",
        description = "An evocative journey through golden skies.",
        category = StoryCategory.FANTASY_ADVENTURE,
        mood = StoryMood.CINEMATIC,
        language = StoryLanguage.ENGLISH,
        narrator = "AI Story Studio",
        durationMinutes = 5,
        coverRes = coverDrawableForCategory(StoryCategory.FANTASY_ADVENTURE),
        scenes = listOf(
            StoryScene(1, "Chapter 1", 120, "Dawn settles softly over the obsidian harbor."),
            StoryScene(2, "Chapter 2", 120, "Lanterns spark to life along the winding pier.")
        ),
        introduction = "In a world of starlit tides.",
        plotSummary = "A traveler charts an unknown constellation.",
        ending = "Peace returns to the harbor.",
        createdAtMillis = createdAtMillis,
        lengthLabel = StoryLength.MEDIUM,
        topic = title,
        isCreatedByUser = true,
        isAiGenerated = true,
        mainCharacter = "Elena"
    )
}

private fun fakePngBytes(): ByteArray = byteArrayOf(
    0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
    0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
    0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
    0x08, 0x02, 0x00, 0x00, 0x00, 0x90.toByte(), 0x77, 0x53, 0xDE.toByte()
)

private fun fakeMp4Bytes(): ByteArray = byteArrayOf(
    0x00, 0x00, 0x00, 0x18,
    'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
    'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
    0x00, 0x00, 0x02, 0x00,
    0x00, 0x00, 0x00, 0x08
)

private fun fakeWavBytes(): ByteArray = ByteArray(120) { i ->
    when (i) {
        0 -> 'R'.code.toByte()
        1 -> 'I'.code.toByte()
        2 -> 'F'.code.toByte()
        3 -> 'F'.code.toByte()
        8 -> 'W'.code.toByte()
        9 -> 'A'.code.toByte()
        10 -> 'V'.code.toByte()
        11 -> 'E'.code.toByte()
        else -> 0x11
    }
}

private class FakeCloudStorageService : CloudStorageService {
    private val objects = mutableMapOf<String, ByteArray>()
    val deletedPaths = mutableListOf<String>()

    override suspend fun uploadProfileImage(userId: String, bytes: ByteArray, mimeType: String): Result<CloudStorageUploadResult> {
        val ext = if (mimeType == "image/png") "png" else "jpg"
        val path = "users/$userId/profile/avatar.$ext"
        objects[path] = bytes
        val encoded = path.replace("/", "%2F")
        return Result.success(
            CloudStorageUploadResult(
                storagePath = path,
                downloadUrl = "https://firebasestorage.googleapis.com/v0/b/test-bucket/o/$encoded?alt=media&token=t1",
                contentType = mimeType,
                sizeBytes = bytes.size.toLong()
            )
        )
    }

    override suspend fun uploadStoryAsset(
        userId: String,
        storyId: String,
        folder: StoryAssetFolder,
        fileName: String,
        bytes: ByteArray,
        mimeType: String
    ): Result<CloudStorageUploadResult> {
        val path = "users/$userId/stories/$storyId/${folder.segment}/$fileName"
        objects[path] = bytes
        val encoded = path.replace("/", "%2F")
        return Result.success(
            CloudStorageUploadResult(
                storagePath = path,
                downloadUrl = "https://firebasestorage.googleapis.com/v0/b/test-bucket/o/$encoded?alt=media&token=t2",
                contentType = mimeType,
                sizeBytes = bytes.size.toLong()
            )
        )
    }

    override suspend fun downloadBytes(userId: String, storagePathOrUrl: String): Result<ByteArray> {
        val data = objects[storagePathOrUrl]
        return if (data != null) Result.success(data) else Result.failure(NoSuchElementException(storagePathOrUrl))
    }

    override suspend fun deleteObject(userId: String, storagePath: String): Result<Unit> {
        deletedPaths.add(storagePath)
        objects.remove(storagePath)
        return Result.success(Unit)
    }

    override suspend fun deleteStoryAssets(userId: String, storagePaths: List<String>): Result<Unit> {
        storagePaths.forEach { deleteObject(userId, it) }
        return Result.success(Unit)
    }
}

private class Phase5InMemoryCloudRepository(private val ownerId: String) : StoryCloudRepository {
    private val allStories = mutableListOf<CloudStoryRecord>()
    private val storiesFlow = MutableStateFlow<List<CloudStoryRecord>>(emptyList())
    private val prefsFlow = MutableStateFlow<CloudPreferencesRecord?>(null)
    var lastSavedPrefs: CloudPreferencesRecord? = null
    var refreshCalls: Int = 0

    fun seedStories(records: List<CloudStoryRecord>) {
        allStories.clear()
        allStories.addAll(records.sortedByDescending { it.story.createdAtMillis })
        emitLiveWindow()
    }

    fun currentStoryIds(): List<String> = allStories.map { it.story.id }

    fun findStory(id: String): CloudStoryRecord? = allStories.firstOrNull { it.story.id == id }

    private fun emitLiveWindow() {
        storiesFlow.value = allStories.take(StoryCloudRepository.LIVE_LISTENER_LIMIT.toInt())
    }

    override fun observeUserStories(userId: String): Flow<List<CloudStoryRecord>> = storiesFlow.map { it }

    override fun observePreferences(userId: String): Flow<CloudPreferencesRecord?> = prefsFlow.map { it }

    override suspend fun saveStory(userId: String, story: Story, savedToLibrary: Boolean, favorite: Boolean): Result<String> {
        val id = story.id.ifBlank { "cloud_${allStories.size + 1}" }
        val saved = CloudStoryRecord(story.copy(id = id), savedToLibrary, favorite)
        allStories.removeAll { it.story.id == id }
        allStories.add(0, saved)
        emitLiveWindow()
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
    ): Result<Unit> = Result.success(Unit)

    override suspend fun updateStoryFlags(userId: String, storyId: String, savedToLibrary: Boolean, favorite: Boolean): Result<Unit> =
        Result.success(Unit)

    override suspend fun deleteStory(userId: String, storyId: String): Result<Unit> {
        allStories.removeAll { it.story.id == storyId }
        emitLiveWindow()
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
        val record = CloudPreferencesRecord(
            profile = profile,
            savedSampleIds = savedSampleIds,
            favoriteSampleIds = favoriteSampleIds,
            recentStoryIds = recentStoryIds,
            listeningHistory = listeningHistory
        )
        lastSavedPrefs = record
        prefsFlow.value = record
        return Result.success(Unit)
    }

    override suspend fun syncStoryMediaRefs(
        userId: String,
        storyId: String,
        audioRefs: Map<Int, CloudAudioRef>?,
        mediaRefs: Map<Int, CloudVisualMediaRef>?
    ): Result<Unit> {
        val idx = allStories.indexOfFirst { it.story.id == storyId }
        if (idx >= 0) {
            val existing = allStories[idx]
            allStories[idx] = existing.copy(
                story = existing.story.copy(
                    cloudAudioRefs = audioRefs ?: existing.story.cloudAudioRefs,
                    cloudMediaRefs = mediaRefs ?: existing.story.cloudMediaRefs
                )
            )
            emitLiveWindow()
        }
        return Result.success(Unit)
    }

    override suspend fun loadStoriesPage(
        userId: String,
        pageSize: Int,
        afterStoryId: String?
    ): Result<PagedStoriesResult> {
        val startIndex = if (afterStoryId == null) 0 else {
            val found = allStories.indexOfFirst { it.story.id == afterStoryId }
            if (found >= 0) found + 1 else allStories.size
        }
        val slice = allStories.drop(startIndex).take(pageSize + 1)
        val hasMore = slice.size > pageSize
        val pageRecords = if (hasMore) slice.take(pageSize) else slice
        return Result.success(
            PagedStoriesResult(
                records = pageRecords,
                hasMore = hasMore,
                nextCursorStoryId = pageRecords.lastOrNull()?.story?.id
            )
        )
    }

    override suspend fun fetchAllStoriesForBackup(userId: String): Result<List<CloudStoryRecord>> =
        Result.success(allStories.toList())

    override suspend fun restoreStoriesBatch(userId: String, records: List<CloudStoryRecord>): Result<Int> {
        records.forEach { rec ->
            allStories.removeAll { it.story.id == rec.story.id }
            allStories.add(rec)
        }
        allStories.sortByDescending { it.story.createdAtMillis }
        emitLiveWindow()
        return Result.success(records.size)
    }

    override suspend fun refreshFromServer(userId: String): Result<Long> {
        refreshCalls++
        emitLiveWindow()
        return Result.success(System.currentTimeMillis())
    }
}

private class NoOpStoryGen : AiStoryGenerator {
    override suspend fun generateStory(request: StoryGenerationRequest): GeneratedStoryContent =
        error("Not used")
}

private class FakeTtsGenerator : AiVoiceTtsGenerator {
    override suspend fun synthesizeSpeech(request: TtsSynthesisRequest): SynthesizedAudioResult =
        SynthesizedAudioResult(audioBytes = fakeWavBytes(), mimeType = "audio/wav")
}

private class FailingTtsGenerator : AiVoiceTtsGenerator {
    override suspend fun synthesizeSpeech(request: TtsSynthesisRequest): SynthesizedAudioResult =
        error("TTS should not be called when hydrating from Cloud Storage")
}

private class FakeAnalyzer : AiSceneVisualAnalyzer {
    override suspend fun analyzeStoryVisuals(story: Story): StoryVisualPlan = StoryVisualPlan(
        storyId = story.id,
        contentHash = StoryVisualPlan.computeStoryContentHash(story),
        characterSheet = CharacterVisualSheet(
            characterName = "Elena",
            physicalAppearance = "Young explorer with lantern",
            wardrobeAndProps = "Crimson coat",
            artStyle = "Cinematic concept art",
            colorPalette = "Warm gold lighting"
        ),
        sceneSpecs = story.scenes.map { scene ->
            VisualSceneSpec(scene.sceneNumber, scene.title, "Scene visual", "Gold", "Wide shot", "Wide")
        }
    )
}

private class FakeImageGen : AiSceneImageGenerator {
    override suspend fun generateSceneImage(request: SceneImageRequest): GeneratedImageResult =
        GeneratedImageResult(pngBytes = fakePngBytes(), usedCharacterReference = false)
}

private class FailingImageGen : AiSceneImageGenerator {
    override suspend fun generateSceneImage(request: SceneImageRequest): GeneratedImageResult =
        error("Image gen should not be called when hydrating from Cloud Storage")
}

private class FakeVideoGen : AiImageToVideoGenerator {
    override suspend fun animateSceneImage(
        request: SceneVideoRequest,
        onProgress: (String) -> Unit
    ): GeneratedVideoResult = GeneratedVideoResult(mp4Bytes = fakeMp4Bytes(), providerName = "Fake")
}

private class NoOpAudioPlayer : AudioPlayerController {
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
