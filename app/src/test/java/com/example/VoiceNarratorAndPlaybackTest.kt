package com.example

import com.example.audio.AiVoiceTtsGenerator
import com.example.audio.AudioControllerEvent
import com.example.audio.AudioPlaybackRuntimeState
import com.example.audio.AudioPlayerController
import com.example.audio.LocalStoryAudioRepository
import com.example.audio.StoryChapterNarrationBuilder
import com.example.audio.SynthesizedAudioResult
import com.example.audio.TtsSynthesisRequest
import com.example.audio.VoiceCatalog
import com.example.audio.WavAudioWriter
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
import com.example.model.StoryLength
import com.example.model.StoryMood
import com.example.model.StoryScene
import com.example.model.UserProfileState
import com.example.ui.state.StoryWorldViewModel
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
class VoiceNarratorAndPlaybackTest {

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
    fun `hindi and english synthesis writes valid wav audio and caches without duplicate requests`() = runTest(testDispatcher) {
        val fakeTts = FakeAiVoiceTtsGenerator()
        val audioRepo = LocalStoryAudioRepository(
            audioRootDir = tempFolder.newFolder("audio_cache"),
            ttsGenerator = fakeTts,
            ioDispatcher = testDispatcher
        )

        val englishStory = sampleTestStory(id = "story_en", language = StoryLanguage.ENGLISH)
        val hindiStory = sampleTestStory(
            id = "story_hi",
            language = StoryLanguage.HINDI,
            intro = "चाँदनी रात में आरव ने रहस्यमयी द्वार खोला।",
            chapterTexts = listOf("पहले अध्याय में ठंडी हवा महल के भीतर गूँज रही थी।", "दूसरे अध्याय में सुनहरा दीपक जल उठा।"),
            ending = "अंत में आरव ने अपने डर पर विजय पाई।"
        )

        // First synthesis for English Chapter 1
        val enRes1 = audioRepo.getOrCreateChapterAudio(englishStory, sceneIndex = 0, voiceId = "Sulafat").getOrThrow()
        assertFalse(enRes1.fromCache)
        assertTrue(File(enRes1.filePath).exists())
        assertTrue(WavAudioWriter.isWavContainer(File(enRes1.filePath).readBytes()))
        assertTrue(enRes1.durationMs >= 2000L)
        assertEquals(1, fakeTts.requests.size)
        assertEquals(StoryLanguage.ENGLISH, fakeTts.requests[0].language)

        // Second request for identical chapter + voice hits local cache
        val enRes2 = audioRepo.getOrCreateChapterAudio(englishStory, sceneIndex = 0, voiceId = "Sulafat").getOrThrow()
        assertTrue(enRes2.fromCache)
        assertEquals(enRes1.filePath, enRes2.filePath)
        assertEquals(1, fakeTts.requests.size)

        // Hindi Chapter 1 uses hi-IN mapping and generates separate WAV file
        assertEquals("hi-IN", VoiceCatalog.languageCodeOrThrow(StoryLanguage.HINDI))
        val hiRes = audioRepo.getOrCreateChapterAudio(hindiStory, sceneIndex = 0, voiceId = "Sulafat").getOrThrow()
        assertFalse(hiRes.fromCache)
        assertEquals(2, fakeTts.requests.size)
        assertEquals(StoryLanguage.HINDI, fakeTts.requests[1].language)
        assertTrue(fakeTts.requests[1].text.contains("चाँदनी रात में आरव"))

        // Switching voice produces a separate file without overwriting original voice file
        val charonRes = audioRepo.getOrCreateChapterAudio(englishStory, sceneIndex = 0, voiceId = "Charon").getOrThrow()
        assertFalse(charonRes.fromCache)
        assertNotEquals(enRes1.filePath, charonRes.filePath)
        assertEquals(3, fakeTts.requests.size)

        // Editing story text invalidates content hash and generates updated narration
        val editedEnglish = englishStory.copy(
            scenes = englishStory.scenes.mapIndexed { idx, s ->
                if (idx == 0) s.copy(narrativeText = "Updated chapter one text with new twists.") else s
            }
        )
        val editedRes = audioRepo.getOrCreateChapterAudio(editedEnglish, sceneIndex = 0, voiceId = "Sulafat").getOrThrow()
        assertFalse(editedRes.fromCache)
        assertNotEquals(enRes1.filePath, editedRes.filePath)
    }

    @Test
    fun `concurrent requests for same chapter deduplicate into single TTS synthesis`() = runTest(testDispatcher) {
        val gate = CompletableDeferred<Unit>()
        val fakeTts = FakeAiVoiceTtsGenerator(pendingGate = gate)
        val audioRepo = LocalStoryAudioRepository(
            audioRootDir = tempFolder.newFolder("dedupe_cache"),
            ttsGenerator = fakeTts,
            ioDispatcher = testDispatcher
        )
        val story = sampleTestStory(id = "story_concurrent", language = StoryLanguage.ENGLISH)

        val d1 = async { audioRepo.getOrCreateChapterAudio(story, 0, "Sulafat") }
        val d2 = async { audioRepo.getOrCreateChapterAudio(story, 0, "Sulafat") }
        testDispatcher.scheduler.runCurrent()

        gate.complete(Unit)
        val results = awaitAll(d1, d2)
        assertTrue(results[0].isSuccess && results[1].isSuccess)
        assertEquals(1, fakeTts.requests.size)
        assertEquals(results[0].getOrThrow().filePath, results[1].getOrThrow().filePath)
    }

    @Test
    fun `chapter script builder preserves sequential order without duplicating intro or ending`() {
        val story = sampleTestStory(
            id = "story_seq",
            language = StoryLanguage.ENGLISH,
            intro = "Prologue in the silver mist.",
            chapterTexts = listOf("Chapter one body text.", "Chapter two finale body."),
            ending = "The journey ended beneath calm stars."
        )

        val ch1 = StoryChapterNarrationBuilder.buildChapterScript(story, 0)
        val ch2 = StoryChapterNarrationBuilder.buildChapterScript(story, 1)

        assertTrue(ch1.startsWith("Prologue in the silver mist."))
        assertTrue(ch1.contains("Chapter one body text."))
        assertFalse(ch1.contains("The journey ended beneath calm stars."))

        assertFalse(ch2.contains("Prologue in the silver mist."))
        assertTrue(ch2.contains("Chapter two finale body."))
        assertTrue(ch2.endsWith("The journey ended beneath calm stars."))
    }

    @Test
    fun `voice selection preview controls transport seek speed volume and chapter progression work end to end`() = runTest(testDispatcher) {
        val fakeTts = FakeAiVoiceTtsGenerator(durationSeconds = 60)
        val audioRepo = LocalStoryAudioRepository(
            audioRootDir = tempFolder.newFolder("vm_audio"),
            ttsGenerator = fakeTts,
            ioDispatcher = testDispatcher
        )
        val fakePlayer = FakeAudioPlayerController()
        val fakeCloud = InMemoryAudioCloudRepository()
        val storyId = "story_starlight_compass"

        val vm = StoryWorldViewModel(
            currentUserId = "user_1",
            storyGenerator = NoOpAiStoryGenerator(),
            cloudRepository = fakeCloud,
            audioRepository = audioRepo,
            audioPlayer = fakePlayer
        )
        advanceUntilIdle()

        // Preview a voice before selecting
        vm.previewVoice("Charon")
        advanceUntilIdle()
        assertEquals("Charon", fakePlayer.lastPreviewVoiceId)
        assertEquals("Charon", vm.uiState.value.playerState.previewingVoiceId)

        fakePlayer.emitPreviewCompleted()
        advanceUntilIdle()
        assertNull(vm.uiState.value.playerState.previewingVoiceId)

        // Select Charon voice
        vm.selectVoice("Charon")
        advanceUntilIdle()
        assertEquals("Charon", vm.uiState.value.profile.preferredVoiceId)
        assertEquals("Charon", vm.uiState.value.playerState.selectedVoiceId)

        // Open story, select Chapter 1, & toggle play
        vm.openStoryInPlayer(storyId)
        vm.selectScene(0)
        advanceUntilIdle()
        vm.togglePlayPause()
        advanceUntilIdle()

        assertTrue(vm.uiState.value.playerState.isPlaying)
        assertEquals(0, vm.uiState.value.playerState.currentSceneIndex)
        assertTrue(fakePlayer.loadedChapters.any { it.storyId == storyId && it.sceneIndex == 0 && it.voiceName == "Charon" })
        // Prefetched chapter 1
        assertTrue(audioRepo.hasCachedChapterAudio(vm.uiState.value.playerState.activeStory!!, 1, "Charon"))

        // Seek +10s, rewind -10s, speed & volume
        vm.forward10Seconds()
        advanceUntilIdle()
        assertEquals(10_000L, vm.uiState.value.playerState.elapsedMsInScene)
        assertTrue(vm.uiState.value.playerState.remainingMsInScene < vm.uiState.value.playerState.effectiveDurationMs)

        vm.rewind10Seconds()
        advanceUntilIdle()
        assertEquals(0L, vm.uiState.value.playerState.elapsedMsInScene)

        vm.setVolume(0.45f)
        assertEquals(0.45f, vm.uiState.value.playerState.volume, 0.01f)
        assertEquals(0.45f, fakePlayer.currentVolume, 0.01f)

        vm.cyclePlaybackSpeed()
        assertEquals(1.25f, vm.uiState.value.playerState.playbackSpeed, 0.01f)
        assertEquals(1.25f, fakePlayer.currentSpeed, 0.01f)

        // Chapter completion automatically advances to Chapter 2
        fakePlayer.emitChapterCompleted(storyId, 0)
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.playerState.currentSceneIndex)
        assertTrue(vm.uiState.value.playerState.isPlaying)

        // Notification SkipPrevious jumps back to Chapter 1
        fakePlayer.emitSkipChapter(-1)
        advanceUntilIdle()
        assertEquals(0, vm.uiState.value.playerState.currentSceneIndex)
    }

    @Test
    fun `tts error surfaces cleanly and recovers on retry`() = runTest(testDispatcher) {
        val fakeTts = FakeAiVoiceTtsGenerator(
            shouldThrow = IllegalStateException("Network unavailable. Connect to the internet to synthesize voice narration.")
        )
        val audioRepo = LocalStoryAudioRepository(
            audioRootDir = tempFolder.newFolder("retry_cache"),
            ttsGenerator = fakeTts,
            ioDispatcher = testDispatcher
        )
        val fakePlayer = FakeAudioPlayerController()
        val fakeCloud = InMemoryAudioCloudRepository()

        val vm = StoryWorldViewModel(
            currentUserId = "user_1",
            storyGenerator = NoOpAiStoryGenerator(),
            cloudRepository = fakeCloud,
            audioRepository = audioRepo,
            audioPlayer = fakePlayer
        )
        advanceUntilIdle()

        vm.openStoryInPlayer("story_obsidian_citadel")
        vm.togglePlayPause()
        advanceUntilIdle()

        assertFalse(vm.uiState.value.playerState.isLoadingAudio)
        assertFalse(vm.uiState.value.playerState.isPlaying)
        assertTrue(vm.uiState.value.playerState.audioError!!.contains("Network unavailable"))

        // Clear failure and retry
        fakeTts.shouldThrow = null
        vm.retryAudioLoad()
        advanceUntilIdle()

        assertNull(vm.uiState.value.playerState.audioError)
        assertTrue(vm.uiState.value.playerState.isPlaying)
    }

    @Test
    fun `resume listening saves chapter and millisecond position across sessions`() = runTest(testDispatcher) {
        val fakeTts = FakeAiVoiceTtsGenerator(durationSeconds = 80)
        val cacheDir = tempFolder.newFolder("resume_cache")
        val audioRepo = LocalStoryAudioRepository(
            audioRootDir = cacheDir,
            ttsGenerator = fakeTts,
            ioDispatcher = testDispatcher
        )
        val fakePlayer1 = FakeAudioPlayerController()
        val sharedCloud = InMemoryAudioCloudRepository()

        val vmSession1 = StoryWorldViewModel(
            currentUserId = "user_1",
            storyGenerator = NoOpAiStoryGenerator(),
            cloudRepository = sharedCloud,
            audioRepository = audioRepo,
            audioPlayer = fakePlayer1
        )
        advanceUntilIdle()

        vmSession1.openStoryInPlayer("story_obsidian_citadel")
        vmSession1.selectScene(1)
        advanceUntilIdle()
        vmSession1.togglePlayPause()
        advanceUntilIdle()
        vmSession1.seekToMs(24_500L)
        vmSession1.pausePlayback()
        advanceUntilIdle()

        val persisted = sharedCloud.latestPrefs?.listeningHistory?.get("story_obsidian_citadel")
        assertNotNull(persisted)
        assertEquals(1, persisted!!.sceneIndex)
        assertEquals(24_500L, persisted.positionMs)

        // Fresh ViewModel session restores the exact chapter & position
        val fakePlayer2 = FakeAudioPlayerController()
        val vmSession2 = StoryWorldViewModel(
            currentUserId = "user_1",
            storyGenerator = NoOpAiStoryGenerator(),
            cloudRepository = sharedCloud,
            audioRepository = audioRepo,
            audioPlayer = fakePlayer2
        )
        advanceUntilIdle()

        vmSession2.openStoryInPlayer("story_obsidian_citadel")
        advanceUntilIdle()

        assertEquals(1, vmSession2.uiState.value.playerState.currentSceneIndex)
        assertEquals(24_500L, vmSession2.uiState.value.playerState.elapsedMsInScene)
    }

    @Test
    fun `session synthesis cap prevents runaway TTS cost`() = runTest(testDispatcher) {
        val fakeTts = FakeAiVoiceTtsGenerator()
        val limitedRepo = LocalStoryAudioRepository(
            audioRootDir = tempFolder.newFolder("quota_cache"),
            ttsGenerator = fakeTts,
            maxSynthesesPerSession = 1,
            ioDispatcher = testDispatcher
        )
        val story = sampleTestStory(id = "story_quota", language = StoryLanguage.ENGLISH)

        val first = limitedRepo.getOrCreateChapterAudio(story, 0, "Sulafat")
        assertTrue(first.isSuccess)

        val second = limitedRepo.getOrCreateChapterAudio(story, 1, "Sulafat")
        assertTrue(second.isFailure)
        assertTrue(second.exceptionOrNull()!!.message!!.contains("limit"))
    }
}

private fun sampleTestStory(
    id: String,
    language: StoryLanguage,
    intro: String = "Opening introduction.",
    chapterTexts: List<String> = listOf("Chapter one content.", "Chapter two content."),
    ending: String = "Closing ending."
): Story {
    val scenes = chapterTexts.mapIndexed { idx, txt ->
        StoryScene(
            sceneNumber = idx + 1,
            title = "Chapter ${idx + 1}",
            durationSeconds = 90,
            narrativeText = txt
        )
    }
    return Story(
        id = id,
        title = "Test Story",
        subtitle = "Test Subtitle",
        description = "Test Description",
        category = StoryCategory.FANTASY_ADVENTURE,
        mood = StoryMood.CINEMATIC,
        language = language,
        narrator = "AI Story Studio",
        durationMinutes = 5,
        coverRes = R.drawable.img_cover_fantasy,
        scenes = scenes,
        introduction = intro,
        plotSummary = "Plot",
        ending = ending
    )
}

private class FakeAiVoiceTtsGenerator(
    private val pendingGate: CompletableDeferred<Unit>? = null,
    var shouldThrow: Throwable? = null,
    private val durationSeconds: Int = 2
) : AiVoiceTtsGenerator {

    val requests = mutableListOf<TtsSynthesisRequest>()

    override suspend fun synthesizeSpeech(request: TtsSynthesisRequest): SynthesizedAudioResult {
        requests.add(request)
        pendingGate?.await()
        shouldThrow?.let { throw it }

        // 24,000 Hz * 2 bytes/sample * durationSeconds
        val pcmBytes = ByteArray(24_000 * 2 * durationSeconds) { 0x12 }
        return SynthesizedAudioResult(audioBytes = pcmBytes, mimeType = "audio/pcm")
    }
}

private data class FakeLoadedChapter(
    val storyId: String,
    val sceneIndex: Int,
    val voiceName: String,
    val startPositionMs: Long
)

private class FakeAudioPlayerController : AudioPlayerController {
    private val _runtimeState = MutableStateFlow(AudioPlaybackRuntimeState())
    override val runtimeState: StateFlow<AudioPlaybackRuntimeState> = _runtimeState.asStateFlow()

    private val _events = MutableSharedFlow<AudioControllerEvent>(extraBufferCapacity = 16)
    override val events: SharedFlow<AudioControllerEvent> = _events.asSharedFlow()

    val loadedChapters = mutableListOf<FakeLoadedChapter>()
    var lastPreviewVoiceId: String? = null
    var currentSpeed: Float = 1.0f
    var currentVolume: Float = 1.0f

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
        loadedChapters.add(FakeLoadedChapter(storyId, sceneIndex, narratorVoiceName, startPositionMs))
        val dur = WavAudioWriter.estimateWavDurationMs(File(filePath).length().toInt()).coerceAtLeast(1000L)
        currentSpeed = playbackSpeed
        currentVolume = volume
        _runtimeState.value = _runtimeState.value.copy(
            activeStoryId = storyId,
            activeSceneIndex = sceneIndex,
            isPrepared = true,
            isPlaying = autoPlay,
            positionMs = startPositionMs,
            durationMs = dur,
            playbackSpeed = playbackSpeed,
            volume = volume,
            errorMessage = null
        )
    }

    override fun playPreview(filePath: String, voiceId: String, voiceDisplayName: String) {
        lastPreviewVoiceId = voiceId
        _runtimeState.value = _runtimeState.value.copy(
            isPreviewPlaying = true,
            previewVoiceId = voiceId
        )
    }

    override fun stopPreview() {
        _runtimeState.value = _runtimeState.value.copy(
            isPreviewPlaying = false,
            previewVoiceId = null
        )
    }

    override fun play() {
        _runtimeState.value = _runtimeState.value.copy(isPlaying = true)
    }

    override fun pause() {
        _runtimeState.value = _runtimeState.value.copy(isPlaying = false)
    }

    override fun seekTo(positionMs: Long) {
        _runtimeState.value = _runtimeState.value.copy(positionMs = positionMs.coerceAtLeast(0L))
    }

    override fun seekRelative(deltaMs: Long) {
        val next = (_runtimeState.value.positionMs + deltaMs).coerceAtLeast(0L)
        _runtimeState.value = _runtimeState.value.copy(positionMs = next)
    }

    override fun setSpeed(speed: Float) {
        currentSpeed = speed
        _runtimeState.value = _runtimeState.value.copy(playbackSpeed = speed)
    }

    override fun setVolume(volume: Float) {
        currentVolume = volume
        _runtimeState.value = _runtimeState.value.copy(volume = volume)
    }

    override fun stop() {
        _runtimeState.value = AudioPlaybackRuntimeState()
    }

    fun emitChapterCompleted(storyId: String, sceneIndex: Int) {
        _events.tryEmit(AudioControllerEvent.ChapterCompleted(storyId, sceneIndex))
    }

    fun emitSkipChapter(delta: Int) {
        _events.tryEmit(AudioControllerEvent.SkipChapterRequested(delta))
    }

    fun emitPreviewCompleted() {
        _runtimeState.value = _runtimeState.value.copy(isPreviewPlaying = false, previewVoiceId = null)
        _events.tryEmit(AudioControllerEvent.PreviewCompleted)
    }
}

private class NoOpAiStoryGenerator : AiStoryGenerator {
    override suspend fun generateStory(request: StoryGenerationRequest): GeneratedStoryContent {
        error("Not used in voice tests")
    }
}

private class InMemoryAudioCloudRepository : StoryCloudRepository {
    private val storiesFlow = MutableStateFlow<List<CloudStoryRecord>>(emptyList())
    private val prefsFlow = MutableStateFlow<CloudPreferencesRecord?>(null)
    val latestPrefs: CloudPreferencesRecord? get() = prefsFlow.value

    override fun observeUserStories(userId: String): Flow<List<CloudStoryRecord>> = storiesFlow.map { it }
    override fun observePreferences(userId: String): Flow<CloudPreferencesRecord?> = prefsFlow.map { it }

    override suspend fun saveStory(
        userId: String,
        story: Story,
        savedToLibrary: Boolean,
        favorite: Boolean
    ): Result<String> = Result.success("cloud_1")

    override suspend fun updateStoryContent(
        userId: String,
        storyId: String,
        title: String,
        introduction: String,
        plotSummary: String,
        scenes: List<StoryScene>,
        ending: String
    ): Result<Unit> = Result.success(Unit)

    override suspend fun updateStoryFlags(
        userId: String,
        storyId: String,
        savedToLibrary: Boolean,
        favorite: Boolean
    ): Result<Unit> = Result.success(Unit)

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
