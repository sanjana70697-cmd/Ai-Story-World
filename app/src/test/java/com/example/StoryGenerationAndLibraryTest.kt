package com.example

import com.example.data.AiStoryGenerator
import com.example.data.CloudPreferencesRecord
import com.example.data.CloudStoryRecord
import com.example.data.StoryCloudRepository
import com.example.model.GeneratedStoryContent
import com.example.model.Story
import com.example.model.StoryCategory
import com.example.model.StoryGenerationRequest
import com.example.model.StoryLanguage
import com.example.model.StoryLength
import com.example.model.StoryMood
import com.example.model.StoryScene
import com.example.model.UserProfileState
import com.example.ui.state.StoryWorldViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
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
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StoryGenerationAndLibraryTest {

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
    fun `english story generation includes structured sections and character continuity`() = runTest(testDispatcher) {
        val fakeAi = FakeAiStoryGenerator()
        val fakeRepo = InMemoryStoryCloudRepository()
        val vm = StoryWorldViewModel(
            currentUserId = "user_1",
            storyGenerator = fakeAi,
            cloudRepository = fakeRepo
        )
        advanceUntilIdle()

        vm.updateCreatorTopic("A forgotten clocktower guarding the passage of time")
        vm.updateCreatorCategory(StoryCategory.HORROR_MYSTERY)
        vm.updateCreatorLanguage(StoryLanguage.ENGLISH)
        vm.updateCreatorLength(StoryLength.MEDIUM)
        vm.updateCreatorCharacter("Inspector Elena Vance")
        vm.updateCreatorMood(StoryMood.SUSPENSEFUL)

        vm.generateStory()
        advanceUntilIdle()

        val generated = vm.uiState.value.creatorForm.generatedStory
        assertNotNull(generated)
        assertEquals("Echoes Beneath the Clocktower", generated!!.title)
        assertEquals(StoryLanguage.ENGLISH, generated.language)
        assertEquals(StoryCategory.HORROR_MYSTERY, generated.category)
        assertEquals("Inspector Elena Vance", generated.mainCharacter)
        assertTrue(generated.introduction.contains("Elena Vance"))
        assertTrue(generated.plotSummary.isNotBlank())
        assertEquals(3, generated.scenes.size)
        assertTrue(generated.ending.contains("Elena Vance"))
        assertFalse(vm.uiState.value.creatorForm.isGenerating)
        assertNull(vm.uiState.value.creatorForm.generationError)
    }

    @Test
    fun `hindi story generation preserves Devanagari content across structure`() = runTest(testDispatcher) {
        val fakeAi = FakeAiStoryGenerator()
        val fakeRepo = InMemoryStoryCloudRepository()
        val vm = StoryWorldViewModel(
            currentUserId = "user_1",
            storyGenerator = fakeAi,
            cloudRepository = fakeRepo
        )
        advanceUntilIdle()

        vm.updateCreatorTopic("हिमालय के पार एक रहस्यमयी सुनहरा शहर")
        vm.updateCreatorCategory(StoryCategory.FANTASY_ADVENTURE)
        vm.updateCreatorLanguage(StoryLanguage.HINDI)
        vm.updateCreatorLength(StoryLength.SHORT)
        vm.updateCreatorCharacter("आरव")
        vm.updateCreatorMood(StoryMood.CINEMATIC)

        vm.generateStory()
        advanceUntilIdle()

        val generated = vm.uiState.value.creatorForm.generatedStory
        assertNotNull(generated)
        assertEquals(StoryLanguage.HINDI, generated!!.language)
        assertEquals("स्वर्ण नगरी का रहस्य", generated.title)
        assertTrue(generated.introduction.contains("आरव"))
        assertTrue(generated.scenes.all { it.narrativeText.isNotBlank() })
        assertTrue(generated.ending.contains("आरव"))

        val copyText = generated.fullFormattedText()
        assertTrue(copyText.contains("स्वर्ण नगरी का रहस्य"))
        assertTrue(copyText.contains("Introduction"))
        assertTrue(copyText.contains("Ending"))
    }

    @Test
    fun `duplicate generation requests are ignored while generation is in progress`() = runTest(testDispatcher) {
        val gate = CompletableDeferred<Unit>()
        val fakeAi = FakeAiStoryGenerator(pendingGate = gate)
        val fakeRepo = InMemoryStoryCloudRepository()
        val vm = StoryWorldViewModel(
            currentUserId = "user_1",
            storyGenerator = fakeAi,
            cloudRepository = fakeRepo
        )
        advanceUntilIdle()

        vm.updateCreatorTopic("Lanterns floating above an ancient river")
        vm.generateStory()
        testDispatcher.scheduler.runCurrent()

        assertTrue(vm.uiState.value.creatorForm.isGenerating)

        // Attempt a second request while first is still running
        vm.generateStory()
        testDispatcher.scheduler.runCurrent()

        assertEquals(1, fakeAi.invocationCount)

        gate.complete(Unit)
        advanceUntilIdle()

        assertFalse(vm.uiState.value.creatorForm.isGenerating)
        assertNotNull(vm.uiState.value.creatorForm.generatedStory)
    }

    @Test
    fun `empty topic shows validation error and network error surfaces gracefully`() = runTest(testDispatcher) {
        val fakeAi = FakeAiStoryGenerator(shouldThrow = IllegalStateException("Network unavailable. Please check your internet connection and try again."))
        val fakeRepo = InMemoryStoryCloudRepository()
        val vm = StoryWorldViewModel(
            currentUserId = "user_1",
            storyGenerator = fakeAi,
            cloudRepository = fakeRepo
        )
        advanceUntilIdle()

        vm.generateStory()
        assertNotNull(vm.uiState.value.creatorForm.topicError)
        assertEquals(0, fakeAi.invocationCount)

        vm.updateCreatorTopic("A voyage to the sunken observatory")
        vm.generateStory()
        advanceUntilIdle()

        assertFalse(vm.uiState.value.creatorForm.isGenerating)
        assertEquals(
            "Network unavailable. Please check your internet connection and try again.",
            vm.uiState.value.creatorForm.generationError
        )
        assertNull(vm.uiState.value.creatorForm.generatedStory)
    }

    @Test
    fun `saving editing and regenerating story updates library and cloud persistence`() = runTest(testDispatcher) {
        val fakeAi = FakeAiStoryGenerator()
        val fakeRepo = InMemoryStoryCloudRepository()
        val vm = StoryWorldViewModel(
            currentUserId = "user_1",
            storyGenerator = fakeAi,
            cloudRepository = fakeRepo
        )
        advanceUntilIdle()

        // Generate first story
        vm.updateCreatorTopic("A desert caravan guided by twin moons")
        vm.updateCreatorCategory(StoryCategory.INSPIRATIONAL)
        vm.updateCreatorLanguage(StoryLanguage.ENGLISH)
        vm.updateCreatorCharacter("Tariq")
        vm.generateStory()
        advanceUntilIdle()

        val initialDraft = vm.uiState.value.creatorForm.generatedStory!!
        assertTrue(initialDraft.id.startsWith("local_"))

        // Save to Library and Favorites
        vm.saveGeneratedStoryToLibrary(markFavorite = true)
        advanceUntilIdle()

        val savedStory = vm.uiState.value.creatorForm.generatedStory!!
        assertFalse(savedStory.id.startsWith("local_"))
        assertTrue(savedStory.id in vm.uiState.value.savedStoryIds)
        assertTrue(savedStory.id in vm.uiState.value.favoriteStoryIds)
        assertTrue(vm.uiState.value.recentlyCreatedStories.any { it.id == savedStory.id })
        assertEquals(StoryCategory.INSPIRATIONAL, savedStory.category)
        assertEquals(StoryLanguage.ENGLISH, savedStory.language)
        assertTrue(savedStory.createdAtMillis > 0L)

        // Edit the saved story
        val editedScenes = savedStory.scenes.mapIndexed { idx, scene ->
            if (idx == 0) scene.copy(narrativeText = "Tariq adjusted his brass compass under the silver crescent.")
            else scene
        }
        vm.editStory(
            storyId = savedStory.id,
            title = "Chronicles of the Twin Moons",
            introduction = "Updated desert prologue with Tariq.",
            plotSummary = "Updated plot summary for Tariq's journey.",
            scenes = editedScenes,
            ending = "Tariq reached the oasis at dawn."
        )
        advanceUntilIdle()

        val afterEdit = vm.uiState.value.stories.first { it.id == savedStory.id }
        assertEquals("Chronicles of the Twin Moons", afterEdit.title)
        assertEquals("Updated desert prologue with Tariq.", afterEdit.introduction)
        assertEquals("Tariq adjusted his brass compass under the silver crescent.", afterEdit.scenes.first().narrativeText)
        assertEquals("Tariq reached the oasis at dawn.", afterEdit.ending)

        // Open edited story in Player
        vm.openStoryInPlayer(savedStory.id)
        advanceUntilIdle()
        assertEquals("Chronicles of the Twin Moons", vm.uiState.value.playerState.activeStory?.title)
        assertTrue(vm.uiState.value.recentlyPlayedIds.contains(savedStory.id))

        // Regenerate story creates a fresh draft
        vm.regenerateStory()
        advanceUntilIdle()
        assertEquals(2, fakeAi.invocationCount)
        val regenerated = vm.uiState.value.creatorForm.generatedStory!!
        assertTrue(regenerated.title.contains("Draft #2"))
    }

    @Test
    fun `bookmarking unsaved story from player saves it to library`() = runTest(testDispatcher) {
        val fakeAi = FakeAiStoryGenerator()
        val fakeRepo = InMemoryStoryCloudRepository()
        val vm = StoryWorldViewModel(
            currentUserId = "user_1",
            storyGenerator = fakeAi,
            cloudRepository = fakeRepo
        )
        advanceUntilIdle()

        vm.updateCreatorTopic("A midnight bakery on a floating island")
        vm.generateStory()
        advanceUntilIdle()

        val draftId = vm.uiState.value.creatorForm.generatedStory!!.id
        vm.openStoryInPlayer(draftId)
        vm.toggleSaveStory(draftId)
        advanceUntilIdle()

        val activeAfterSave = vm.uiState.value.playerState.activeStory!!
        assertFalse(activeAfterSave.id.startsWith("local_"))
        assertTrue(activeAfterSave.id in vm.uiState.value.savedStoryIds)
        assertTrue(vm.uiState.value.recentlyCreatedStories.any { it.id == activeAfterSave.id })
    }
}

private class FakeAiStoryGenerator(
    private val pendingGate: CompletableDeferred<Unit>? = null,
    private val shouldThrow: Throwable? = null
) : AiStoryGenerator {

    var invocationCount: Int = 0
        private set

    override suspend fun generateStory(request: StoryGenerationRequest): GeneratedStoryContent {
        invocationCount++
        pendingGate?.await()
        shouldThrow?.let { throw it }

        val character = request.mainCharacter.ifBlank { "Protagonist" }
        if (request.language == StoryLanguage.HINDI) {
            return GeneratedStoryContent(
                title = if (invocationCount == 1) "स्वर्ण नगरी का रहस्य" else "स्वर्ण नगरी का रहस्य #$invocationCount",
                introduction = "$character ने धुंध से ढके पहाड़ों के पार सुनहरी रोशनी देखी।",
                plotSummary = "$character प्राचीन मानचित्र की मदद से खोई हुई स्वर्ण नगरी तक पहुँचता है।",
                scenes = listOf(
                    StoryScene(
                        sceneNumber = 1,
                        title = "यात्रा की शुरुआत",
                        durationSeconds = 120,
                        narrativeText = "$character ने अपनी डायरी खोली और बर्फीले दर्रे की ओर कदम बढ़ाया।"
                    ),
                    StoryScene(
                        sceneNumber = 2,
                        title = "सुनहरा द्वार",
                        durationSeconds = 140,
                        narrativeText = "गुफा के भीतर $character को प्राचीन घंटी और स्वर्ण नगरी का प्रवेश द्वार मिला।"
                    )
                ),
                ending = "अंततः $character ने समझ लिया कि सच्चा खजाना साहस और मित्रता में है।"
            )
        }

        val title = if (request.category == StoryCategory.HORROR_MYSTERY && invocationCount == 1) {
            "Echoes Beneath the Clocktower"
        } else if (invocationCount > 1) {
            "Echoes of ${request.topic.take(20)} (Draft #$invocationCount)"
        } else {
            "The Golden Horizon of ${request.topic.take(20)}"
        }

        val scenes = (1..request.length.targetScenes).map { idx ->
            StoryScene(
                sceneNumber = idx,
                title = "Chapter $idx",
                durationSeconds = 150,
                narrativeText = "$character stepped forward in Chapter $idx while pursuing ${request.topic}."
            )
        }

        return GeneratedStoryContent(
            title = title,
            introduction = "$character stood at the threshold of ${request.topic}, bathed in amber dusk.",
            plotSummary = "$character uncovers hidden truths across ${request.length.targetScenes} vivid chapters.",
            scenes = scenes,
            ending = "As dawn broke, $character carried the memory of that world forward forever."
        )
    }
}

private class InMemoryStoryCloudRepository : StoryCloudRepository {
    private val storiesFlow = MutableStateFlow<List<CloudStoryRecord>>(emptyList())
    private val prefsFlow = MutableStateFlow<CloudPreferencesRecord?>(null)
    private var nextId = 1

    override fun observeUserStories(userId: String): Flow<List<CloudStoryRecord>> =
        storiesFlow.map { it }

    override fun observePreferences(userId: String): Flow<CloudPreferencesRecord?> =
        prefsFlow.map { it }

    override suspend fun saveStory(
        userId: String,
        story: Story,
        savedToLibrary: Boolean,
        favorite: Boolean
    ): Result<String> {
        val docId = if (story.id.isNotBlank() && !story.id.startsWith("local_")) {
            story.id
        } else {
            "cloud_story_${nextId++}"
        }
        val persisted = story.copy(
            id = docId,
            createdAtMillis = if (story.createdAtMillis > 0L) story.createdAtMillis else System.currentTimeMillis()
        )
        val record = CloudStoryRecord(
            story = persisted,
            savedToLibrary = savedToLibrary,
            favorite = favorite
        )
        storiesFlow.value = listOf(record) + storiesFlow.value.filterNot { it.story.id == docId }
        return Result.success(docId)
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
        storiesFlow.value = storiesFlow.value.map { record ->
            if (record.story.id == storyId) {
                record.copy(
                    story = record.story.copy(
                        title = title,
                        introduction = introduction,
                        plotSummary = plotSummary,
                        description = plotSummary,
                        scenes = scenes,
                        ending = ending
                    )
                )
            } else {
                record
            }
        }
        return Result.success(Unit)
    }

    override suspend fun updateStoryFlags(
        userId: String,
        storyId: String,
        savedToLibrary: Boolean,
        favorite: Boolean
    ): Result<Unit> {
        storiesFlow.value = storiesFlow.value.map { record ->
            if (record.story.id == storyId) {
                record.copy(savedToLibrary = savedToLibrary, favorite = favorite)
            } else {
                record
            }
        }
        return Result.success(Unit)
    }

    override suspend fun deleteStory(userId: String, storyId: String): Result<Unit> {
        storiesFlow.value = storiesFlow.value.filterNot { it.story.id == storyId }
        return Result.success(Unit)
    }

    override suspend fun savePreferences(
        userId: String,
        profile: UserProfileState,
        savedSampleIds: Set<String>,
        favoriteSampleIds: Set<String>,
        recentStoryIds: List<String>,
        listeningHistory: Map<String, com.example.model.PlaybackResumeEntry>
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
