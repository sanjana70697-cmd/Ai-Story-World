package com.example.ui.state

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.AudioControllerEvent
import com.example.audio.AudioPlaybackRuntimeState
import com.example.audio.AudioPlayerController
import com.example.audio.ChapterAudioAsset
import com.example.audio.StoryAudioRepository
import com.example.audio.VoiceCatalog
import com.example.data.AiStoryGenerator
import com.example.data.CloudStoryRecord
import com.example.data.SampleStoryRepository
import com.example.data.StoryBackupManager
import com.example.data.StoryCloudRepository
import com.example.data.WriteRateLimiter
import com.example.firebase.CloudStorageException
import com.example.firebase.CloudStorageService
import com.example.firebase.NoOpCloudStorageService
import com.example.firebase.StoryAssetFolder
import com.example.model.CloudAudioRef
import com.example.model.CloudSyncStatus
import com.example.model.CloudVisualMediaRef
import com.example.model.LibraryFilter
import com.example.model.PlaybackResumeEntry
import com.example.model.Story
import com.example.model.StoryCategory
import com.example.model.StoryCreatorFormState
import com.example.model.StoryGenerationRequest
import com.example.model.StoryLanguage
import com.example.model.StoryLength
import com.example.model.StoryMood
import com.example.model.StoryPlayerState
import com.example.model.StoryScene
import com.example.model.UserProfileState
import com.example.model.coverDrawableForCategory
import com.example.visuals.NoOpStoryVisualRepository
import com.example.visuals.SceneVisualMedia
import com.example.visuals.StoryVisualPlan
import com.example.visuals.StoryVisualRepository
import com.example.visuals.StoryVisualState
import com.google.firebase.firestore.FirebaseFirestoreException
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class StoryWorldUiState(
    val stories: List<Story> = emptyList(),
    val searchQuery: String = "",
    val savedStoryIds: Set<String> = emptySet(),
    val favoriteStoryIds: Set<String> = emptySet(),
    val recentlyPlayedIds: List<String> = emptyList(),
    val selectedLibraryFilter: LibraryFilter = LibraryFilter.ALL,
    val creatorForm: StoryCreatorFormState = StoryCreatorFormState(),
    val playerState: StoryPlayerState = StoryPlayerState(),
    val profile: UserProfileState = UserProfileState(),
    val resumePositions: Map<String, PlaybackResumeEntry> = emptyMap(),
    val cloudSyncError: String? = null,
    val visualStates: Map<String, StoryVisualState> = emptyMap(),
    val syncStatus: CloudSyncStatus = CloudSyncStatus.Idle,
    val hasMoreCloudStories: Boolean = false,
    val isLoadingMoreStories: Boolean = false,
    val isUploadingProfilePhoto: Boolean = false,
    val isBackupBusy: Boolean = false,
    val backupStatusMessage: String? = null,
    val backupErrorMessage: String? = null
) {
    fun visualStateFor(storyId: String?): StoryVisualState? =
        storyId?.let { visualStates[it] }

    val activeVisualState: StoryVisualState?
        get() = visualStateFor(playerState.activeStory?.id)
    val featuredStory: Story?
        get() = stories.firstOrNull { it.isFeatured } ?: stories.firstOrNull()

    val trendingStories: List<Story>
        get() = stories.filter { it.isTrending }

    val continueListeningStories: List<Story>
        get() = stories.filter { it.listeningProgress > 0f }

    val recentlyCreatedStories: List<Story>
        get() = stories.filter { it.isCreatedByUser }

    fun storiesByCategory(category: StoryCategory): List<Story> =
        stories.filter { it.category == category }

    val filteredSearchResults: List<Story>
        get() {
            val q = searchQuery.trim().lowercase()
            if (q.isEmpty()) return emptyList()
            return stories.filter {
                it.title.lowercase().contains(q) ||
                    it.subtitle.lowercase().contains(q) ||
                    it.description.lowercase().contains(q) ||
                    it.category.displayName.lowercase().contains(q) ||
                    it.mood.displayName.lowercase().contains(q) ||
                    it.narrator.lowercase().contains(q)
            }
        }
}

private class NoOpStoryAudioRepository : StoryAudioRepository {
    override suspend fun getOrCreateChapterAudio(
        story: Story,
        sceneIndex: Int,
        voiceId: String
    ): Result<ChapterAudioAsset> =
        Result.failure(IllegalStateException("Audio synthesis service is not configured."))

    override suspend fun getOrCreateVoicePreview(
        storyLanguage: StoryLanguage,
        voiceId: String
    ): Result<ChapterAudioAsset> =
        Result.failure(IllegalStateException("Voice preview service is not configured."))

    override fun hasCachedChapterAudio(story: Story, sceneIndex: Int, voiceId: String): Boolean = false
    override suspend fun clearStoryAudio(storyId: String) = Unit
}

private class NoOpAudioPlayerController : AudioPlayerController {
    private val _runtimeState = MutableStateFlow(AudioPlaybackRuntimeState())
    override val runtimeState: StateFlow<AudioPlaybackRuntimeState> = _runtimeState.asStateFlow()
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

class StoryWorldViewModel(
    private val currentUserId: String,
    private val storyGenerator: AiStoryGenerator,
    private val cloudRepository: StoryCloudRepository,
    private val audioRepository: StoryAudioRepository = NoOpStoryAudioRepository(),
    private val audioPlayer: AudioPlayerController = NoOpAudioPlayerController(),
    private val visualRepository: StoryVisualRepository = NoOpStoryVisualRepository(),
    initialDisplayName: String = "Storyteller",
    initialEmail: String = "",
    private val cloudStorage: CloudStorageService = NoOpCloudStorageService(),
    initialPhotoUrl: String = "",
    initialAccountCreatedAtMillis: Long = 0L,
    initialAuthProvider: String = "Google Sign-In",
    private val mutationRateLimiter: WriteRateLimiter = WriteRateLimiter(30, 60_000L),
    private val syncRateLimiter: WriteRateLimiter = WriteRateLimiter(5, 15_000L),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {

    private val sampleStories = SampleStoryRepository.getInitialStories()
    private val sampleStoryIds = sampleStories.map { it.id }.toSet()

    private var cloudRecords: List<CloudStoryRecord> = emptyList()
    private var pagedCloudRecords: List<CloudStoryRecord> = emptyList()
    private var nextPageCursorId: String? = null
    private var pagingExhausted: Boolean = false
    private var cloudSavedSampleIds: Set<String> = setOf("story_obsidian_citadel", "story_clocktower_eclipse")
    private var cloudFavoriteSampleIds: Set<String> = setOf("story_obsidian_citadel", "story_velvet_balcony")
    private var cloudRecentIds: List<String> = listOf(
        "story_obsidian_citadel",
        "story_clocktower_eclipse",
        "story_starlight_compass"
    )
    private var cloudResumeHistory: Map<String, PlaybackResumeEntry> = emptyMap()

    private val _uiState = MutableStateFlow(
        StoryWorldUiState(
            stories = sampleStories,
            savedStoryIds = cloudSavedSampleIds,
            favoriteStoryIds = cloudFavoriteSampleIds,
            recentlyPlayedIds = cloudRecentIds,
            profile = UserProfileState(
                uid = currentUserId,
                storytellerName = initialDisplayName.ifBlank { "Storyteller" },
                email = initialEmail,
                profileImageUrl = initialPhotoUrl,
                authProvider = initialAuthProvider.ifBlank { "Google Sign-In" },
                accountCreatedAtMillis = initialAccountCreatedAtMillis
            ),
            playerState = StoryPlayerState(
                activeStory = sampleStories.firstOrNull(),
                currentSceneIndex = 0,
                elapsedSecondsInScene = 0,
                selectedVoiceId = VoiceCatalog.DEFAULT_VOICE_ID
            )
        )
    )
    val uiState: StateFlow<StoryWorldUiState> = _uiState.asStateFlow()

    private var audioLoadJob: Job? = null
    private var prefetchJob: Job? = null
    private var previewJob: Job? = null
    private var loadedChapterKey: String? = null
    private var lastPersistedResumeMillis: Long = 0L
    private val visualJobs = mutableMapOf<String, Job>()

    init {
        observeAudioRuntime()
        observeAudioEvents()
        if (currentUserId.isNotBlank()) {
            observeCloudLibrary()
            observeCloudPreferences()
        }
    }

    private fun observeAudioRuntime() {
        viewModelScope.launch {
            audioPlayer.runtimeState.collect { runtime ->
                val activeStory = _uiState.value.playerState.activeStory
                val matchesActive = activeStory != null &&
                    runtime.activeStoryId == activeStory.id &&
                    runtime.activeSceneIndex == _uiState.value.playerState.currentSceneIndex

                if (matchesActive && runtime.isPrepared) {
                    val posMs = runtime.positionMs.coerceAtLeast(0L)
                    val durMs = runtime.durationMs.coerceAtLeast(1000L)
                    val posSec = (posMs / 1000L).toInt()

                    updateLocalResumeEntry(
                        storyId = activeStory.id,
                        sceneIndex = runtime.activeSceneIndex,
                        positionMs = posMs,
                        durationMs = durMs
                    )

                    _uiState.update { state ->
                        val updatedStories = applyResumeProgressToStories(state.stories, cloudResumeHistory)
                        val updatedActive = updatedStories.firstOrNull { it.id == activeStory.id } ?: state.playerState.activeStory
                        state.copy(
                            stories = updatedStories,
                            resumePositions = cloudResumeHistory,
                            playerState = state.playerState.copy(
                                activeStory = updatedActive,
                                isPlaying = runtime.isPlaying,
                                elapsedMsInScene = posMs,
                                elapsedSecondsInScene = posSec,
                                totalDurationMsInScene = durMs,
                                playbackSpeed = runtime.playbackSpeed,
                                volume = runtime.volume,
                                audioError = runtime.errorMessage ?: state.playerState.audioError,
                                previewingVoiceId = if (runtime.isPreviewPlaying) runtime.previewVoiceId else state.playerState.previewingVoiceId
                            )
                        )
                    }

                    if (runtime.isPlaying) {
                        val now = System.currentTimeMillis()
                        if (now - lastPersistedResumeMillis >= RESUME_SYNC_INTERVAL_MS) {
                            lastPersistedResumeMillis = now
                            persistPreferences()
                        }
                    }
                } else {
                    _uiState.update { state ->
                        state.copy(
                            playerState = state.playerState.copy(
                                isPlaying = if (matchesActive) runtime.isPlaying else false,
                                previewingVoiceId = if (runtime.isPreviewPlaying) runtime.previewVoiceId else null
                            )
                        )
                    }
                }
            }
        }
    }

    private fun observeAudioEvents() {
        viewModelScope.launch {
            audioPlayer.events.collect { event ->
                when (event) {
                    is AudioControllerEvent.ChapterCompleted -> {
                        val state = _uiState.value
                        val active = state.playerState.activeStory
                        if (active != null && active.id == event.storyId) {
                            val totalScenes = active.scenes.size
                            val nextIndex = event.sceneIndex + 1
                            if (nextIndex < totalScenes && state.profile.autoPlayNextScene) {
                                updateLocalResumeEntry(
                                    storyId = active.id,
                                    sceneIndex = nextIndex,
                                    positionMs = 0L,
                                    durationMs = (active.scenes[nextIndex].durationSeconds * 1000L)
                                )
                                persistPreferences()
                                _uiState.update {
                                    it.copy(
                                        playerState = it.playerState.copy(
                                            currentSceneIndex = nextIndex,
                                            elapsedMsInScene = 0L,
                                            elapsedSecondsInScene = 0,
                                            totalDurationMsInScene = (active.scenes[nextIndex].durationSeconds * 1000L),
                                            isPlaying = false
                                        )
                                    )
                                }
                                loadAndPlayChapter(
                                    story = active,
                                    sceneIndex = nextIndex,
                                    startPositionMs = 0L,
                                    autoPlay = true
                                )
                            } else {
                                updateLocalResumeEntry(
                                    storyId = active.id,
                                    sceneIndex = event.sceneIndex,
                                    positionMs = state.playerState.effectiveDurationMs,
                                    durationMs = state.playerState.effectiveDurationMs
                                )
                                persistPreferences()
                                _uiState.update {
                                    it.copy(
                                        playerState = it.playerState.copy(
                                            isPlaying = false,
                                            audioStatusText = "Story narration complete"
                                        )
                                    )
                                }
                            }
                        }
                    }

                    is AudioControllerEvent.SkipChapterRequested -> {
                        val active = _uiState.value.playerState.activeStory ?: return@collect
                        val cur = _uiState.value.playerState.currentSceneIndex
                        val target = (cur + event.delta).coerceIn(0, (active.scenes.size - 1).coerceAtLeast(0))
                        if (target != cur) {
                            selectSceneInternal(target, forceAutoPlay = true)
                        }
                    }

                    is AudioControllerEvent.PlaybackError -> {
                        _uiState.update {
                            it.copy(
                                playerState = it.playerState.copy(
                                    isPlaying = false,
                                    isLoadingAudio = false,
                                    audioError = event.message
                                )
                            )
                        }
                    }

                    AudioControllerEvent.PreviewCompleted -> {
                        _uiState.update {
                            it.copy(playerState = it.playerState.copy(previewingVoiceId = null))
                        }
                    }
                }
            }
        }
    }

    private fun observeCloudLibrary() {
        viewModelScope.launch {
            _uiState.update { it.copy(syncStatus = CloudSyncStatus.Syncing) }
            cloudRepository.observeUserStories(currentUserId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val root = firestoreError ?: error
                    safeLogWarn("Error observing user stories", root)
                    val msg = root.message ?: "Unable to sync your cloud library."
                    _uiState.update {
                        it.copy(
                            cloudSyncError = msg,
                            syncStatus = CloudSyncStatus.Error(msg)
                        )
                    }
                }
                .collect { records ->
                    cloudRecords = records
                    if (pagedCloudRecords.isEmpty() && !pagingExhausted) {
                        val hitLimit = records.size >= StoryCloudRepository.LIVE_LISTENER_LIMIT.toInt()
                        nextPageCursorId = records.lastOrNull()?.story?.id
                        _uiState.update { it.copy(hasMoreCloudStories = hitLimit) }
                    }
                    reconcileMergedState(syncedNowMillis = System.currentTimeMillis())
                }
        }
    }

    private fun observeCloudPreferences() {
        viewModelScope.launch {
            cloudRepository.observePreferences(currentUserId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val root = firestoreError ?: error
                    safeLogWarn("Error observing preferences", root)
                }
                .collect { prefs ->
                    if (prefs != null) {
                        cloudSavedSampleIds = prefs.savedSampleIds
                        cloudFavoriteSampleIds = prefs.favoriteSampleIds
                        cloudRecentIds = prefs.recentStoryIds
                        if (prefs.listeningHistory.isNotEmpty()) {
                            cloudResumeHistory = cloudResumeHistory + prefs.listeningHistory
                        }
                        val resolvedVoice = VoiceCatalog.findVoice(prefs.profile.preferredVoiceId).id
                        _uiState.update { state ->
                            state.copy(
                                profile = prefs.profile.copy(
                                    uid = currentUserId,
                                    email = state.profile.email.ifBlank { prefs.profile.email },
                                    profileImageUrl = prefs.profile.profileImageUrl.ifBlank { state.profile.profileImageUrl },
                                    profileStoragePath = prefs.profile.profileStoragePath.ifBlank { state.profile.profileStoragePath },
                                    accountCreatedAtMillis = state.profile.accountCreatedAtMillis,
                                    preferredVoiceId = resolvedVoice
                                ),
                                resumePositions = cloudResumeHistory,
                                creatorForm = state.creatorForm.copy(
                                    selectedLanguage = prefs.profile.preferredLanguage
                                ),
                                playerState = state.playerState.copy(
                                    selectedVoiceId = resolvedVoice
                                )
                            )
                        }
                        reconcileMergedState(syncedNowMillis = System.currentTimeMillis())
                    }
                }
        }
    }

    private fun reconcileMergedState(syncedNowMillis: Long? = null) {
        val seenIds = HashSet<String>()
        val combinedCloudRecords = buildList {
            cloudRecords.forEach { rec ->
                if (seenIds.add(rec.story.id)) add(rec)
            }
            pagedCloudRecords.forEach { rec ->
                if (seenIds.add(rec.story.id)) add(rec)
            }
        }
        val cloudStories = combinedCloudRecords.map { it.story }
        val mergedStories = applyResumeProgressToStories(cloudStories + sampleStories, cloudResumeHistory)
        val cloudSavedIds = combinedCloudRecords.filter { it.savedToLibrary }.map { it.story.id }.toSet()
        val cloudFavIds = combinedCloudRecords.filter { it.favorite }.map { it.story.id }.toSet()

        _uiState.update { state ->
            val currentActiveId = state.playerState.activeStory?.id
            val updatedActive = currentActiveId?.let { id ->
                mergedStories.firstOrNull { it.id == id }
            } ?: state.playerState.activeStory

            val currentGenId = state.creatorForm.generatedStory?.id
            val updatedGen = if (!currentGenId.isNullOrBlank()) {
                mergedStories.firstOrNull { it.id == currentGenId } ?: state.creatorForm.generatedStory
            } else {
                state.creatorForm.generatedStory
            }

            state.copy(
                stories = mergedStories,
                savedStoryIds = cloudSavedSampleIds + cloudSavedIds,
                favoriteStoryIds = cloudFavoriteSampleIds + cloudFavIds,
                recentlyPlayedIds = cloudRecentIds,
                resumePositions = cloudResumeHistory,
                profile = if (syncedNowMillis != null) {
                    state.profile.copy(lastSyncedAtMillis = syncedNowMillis)
                } else {
                    state.profile
                },
                syncStatus = if (syncedNowMillis != null) {
                    CloudSyncStatus.Synced(syncedNowMillis)
                } else {
                    state.syncStatus
                },
                playerState = state.playerState.copy(activeStory = updatedActive),
                creatorForm = state.creatorForm.copy(generatedStory = updatedGen),
                cloudSyncError = null
            )
        }
    }

    private fun applyResumeProgressToStories(
        stories: List<Story>,
        history: Map<String, PlaybackResumeEntry>
    ): List<Story> {
        if (history.isEmpty()) return stories
        return stories.map { story ->
            val resume = history[story.id] ?: return@map story
            val totalScenes = story.scenes.size.coerceAtLeast(1)
            val boundedIdx = resume.sceneIndex.coerceIn(0, totalScenes - 1)
            val overallProgress = ((boundedIdx + resume.progressFraction) / totalScenes.toFloat()).coerceIn(0f, 1f)
            story.copy(
                lastSceneIndex = boundedIdx,
                listeningProgress = overallProgress
            )
        }
    }

    private fun updateLocalResumeEntry(
        storyId: String,
        sceneIndex: Int,
        positionMs: Long,
        durationMs: Long
    ) {
        if (storyId.isBlank() || storyId.startsWith("local_")) return
        val entry = PlaybackResumeEntry(
            storyId = storyId,
            sceneIndex = sceneIndex.coerceAtLeast(0),
            positionMs = positionMs.coerceAtLeast(0L),
            durationMs = durationMs.coerceAtLeast(0L)
        )
        cloudResumeHistory = (cloudResumeHistory + (storyId to entry))
            .entries
            .take(50)
            .associate { it.key to it.value }
    }

    fun dismissCloudSyncError() {
        _uiState.update { it.copy(cloudSyncError = null) }
    }

    fun clearBackupMessages() {
        _uiState.update { it.copy(backupStatusMessage = null, backupErrorMessage = null) }
    }

    fun loadMoreCloudStories() {
        val state = _uiState.value
        if (currentUserId.isBlank() || state.isLoadingMoreStories || !state.hasMoreCloudStories) return

        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMoreStories = true) }
            val result = cloudRepository.loadStoriesPage(
                userId = currentUserId,
                pageSize = StoryCloudRepository.DEFAULT_PAGE_SIZE,
                afterStoryId = nextPageCursorId
            )
            result.onSuccess { page ->
                val existingIds = pagedCloudRecords.map { it.story.id }.toSet()
                val newItems = page.records.filterNot { it.story.id in existingIds }
                pagedCloudRecords = pagedCloudRecords + newItems
                nextPageCursorId = page.nextCursorStoryId ?: nextPageCursorId
                pagingExhausted = !page.hasMore
                _uiState.update {
                    it.copy(
                        isLoadingMoreStories = false,
                        hasMoreCloudStories = page.hasMore
                    )
                }
                reconcileMergedState()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingMoreStories = false,
                        cloudSyncError = err.localizedMessage ?: "Unable to load more stories."
                    )
                }
            }
        }
    }

    fun syncNow() {
        if (currentUserId.isBlank()) return
        if (!syncRateLimiter.tryAcquire("sync_now")) {
            val waitSec = ((syncRateLimiter.remainingCooldownMillis() + 999L) / 1000L).coerceAtLeast(1L)
            _uiState.update {
                it.copy(backupStatusMessage = "Sync recently completed. Try again in ${waitSec}s.")
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(syncStatus = CloudSyncStatus.Syncing, cloudSyncError = null) }
            val refreshRes = cloudRepository.refreshFromServer(currentUserId)
            val state = _uiState.value
            val prefRes = cloudRepository.savePreferences(
                userId = currentUserId,
                profile = state.profile,
                savedSampleIds = cloudSavedSampleIds,
                favoriteSampleIds = cloudFavoriteSampleIds,
                recentStoryIds = cloudRecentIds,
                listeningHistory = cloudResumeHistory
            )
            val err = refreshRes.exceptionOrNull() ?: prefRes.exceptionOrNull()
            if (err != null) {
                val msg = err.localizedMessage ?: "Cloud sync failed."
                _uiState.update {
                    it.copy(
                        syncStatus = CloudSyncStatus.Error(msg),
                        cloudSyncError = msg
                    )
                }
            } else {
                val now = System.currentTimeMillis()
                _uiState.update {
                    it.copy(
                        profile = it.profile.copy(lastSyncedAtMillis = now),
                        syncStatus = CloudSyncStatus.Synced(now),
                        backupStatusMessage = "Cloud library & progress synced"
                    )
                }
            }
        }
    }

    fun deleteStory(storyId: String) {
        if (storyId.isBlank() || storyId in sampleStoryIds) return
        if (!mutationRateLimiter.tryAcquire("delete_$storyId")) {
            _uiState.update {
                it.copy(cloudSyncError = "Too many cloud updates in a short window. Please wait a moment.")
            }
            return
        }

        val targetStory = findStoryById(storyId)
        val cloudPaths = targetStory?.allCloudStoragePaths().orEmpty()

        // Stop playback immediately if deleting currently active story
        if (_uiState.value.playerState.activeStory?.id == storyId) {
            audioLoadJob?.cancel()
            audioPlayer.stop()
            loadedChapterKey = null
        }

        cloudRecords = cloudRecords.filterNot { it.story.id == storyId }
        pagedCloudRecords = pagedCloudRecords.filterNot { it.story.id == storyId }
        cloudRecentIds = cloudRecentIds.filterNot { it == storyId }
        cloudResumeHistory = cloudResumeHistory - storyId

        _uiState.update { state ->
            val updatedStories = state.stories.filterNot { it.id == storyId }
            val fallbackActive = if (state.playerState.activeStory?.id == storyId) {
                updatedStories.firstOrNull()
            } else {
                state.playerState.activeStory
            }
            val updatedGen = if (state.creatorForm.generatedStory?.id == storyId) {
                null
            } else {
                state.creatorForm.generatedStory
            }
            state.copy(
                stories = updatedStories,
                savedStoryIds = state.savedStoryIds - storyId,
                favoriteStoryIds = state.favoriteStoryIds - storyId,
                recentlyPlayedIds = cloudRecentIds,
                resumePositions = cloudResumeHistory,
                visualStates = state.visualStates - storyId,
                playerState = state.playerState.copy(
                    activeStory = fallbackActive,
                    isPlaying = if (state.playerState.activeStory?.id == storyId) false else state.playerState.isPlaying
                ),
                creatorForm = state.creatorForm.copy(generatedStory = updatedGen),
                backupStatusMessage = "Story deleted from library and cloud"
            )
        }

        viewModelScope.launch {
            audioRepository.clearStoryAudio(storyId)
            visualRepository.clearStoryVisuals(storyId)
            if (currentUserId.isNotBlank() && !storyId.startsWith("local_")) {
                cloudRepository.deleteStory(currentUserId, storyId).onFailure { err ->
                    _uiState.update {
                        it.copy(cloudSyncError = err.localizedMessage ?: "Failed to delete story from cloud.")
                    }
                }
                if (cloudPaths.isNotEmpty()) {
                    cloudStorage.deleteStoryAssets(currentUserId, cloudPaths)
                }
                persistPreferences()
            }
        }
    }

    fun uploadProfilePhoto(bytes: ByteArray, mimeType: String) {
        if (currentUserId.isBlank()) return
        if (!mutationRateLimiter.tryAcquire("avatar_upload")) {
            _uiState.update {
                it.copy(backupErrorMessage = "Please wait a moment before updating your photo again.")
            }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isUploadingProfilePhoto = true,
                    backupErrorMessage = null,
                    backupStatusMessage = null
                )
            }
            val res = cloudStorage.uploadProfileImage(
                userId = currentUserId,
                bytes = bytes,
                mimeType = mimeType
            )
            res.onSuccess { uploaded ->
                _uiState.update { state ->
                    state.copy(
                        isUploadingProfilePhoto = false,
                        profile = state.profile.copy(
                            profileImageUrl = uploaded.downloadUrl,
                            profileStoragePath = uploaded.storagePath
                        ),
                        backupStatusMessage = "Profile photo updated & synced"
                    )
                }
                persistPreferences()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isUploadingProfilePhoto = false,
                        backupErrorMessage = err.localizedMessage ?: "Could not upload profile photo."
                    )
                }
            }
        }
    }

    fun exportBackupJson(onReady: (Result<String>) -> Unit) {
        if (!syncRateLimiter.tryAcquire("backup_export")) {
            onReady(Result.failure(IllegalStateException("Backup export rate limit reached. Try again in a few seconds.")))
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBackupBusy = true, backupErrorMessage = null, backupStatusMessage = null) }
            val result = buildBackupJsonPayload()
            _uiState.update {
                it.copy(
                    isBackupBusy = false,
                    backupStatusMessage = if (result.isSuccess) "Backup file prepared" else null,
                    backupErrorMessage = result.exceptionOrNull()?.localizedMessage
                )
            }
            onReady(result)
        }
    }

    suspend fun buildBackupJsonPayload(): Result<String> {
        val state = _uiState.value
        val fetched = if (currentUserId.isNotBlank()) {
            cloudRepository.fetchAllStoriesForBackup(currentUserId).getOrElse { emptyList() }
        } else {
            emptyList()
        }
        val storiesForBackup = if (fetched.isNotEmpty()) {
            fetched.map { it.story }
        } else {
            state.stories.filter { it.isCreatedByUser && !it.id.startsWith("local_") }
        }
        val savedIds = if (fetched.isNotEmpty()) {
            fetched.filter { it.savedToLibrary }.map { it.story.id }.toSet() + state.savedStoryIds
        } else {
            state.savedStoryIds
        }
        val favIds = if (fetched.isNotEmpty()) {
            fetched.filter { it.favorite }.map { it.story.id }.toSet() + state.favoriteStoryIds
        } else {
            state.favoriteStoryIds
        }
        return runCatching {
            StoryBackupManager.exportToJson(
                userId = currentUserId,
                profile = state.profile,
                savedSampleIds = cloudSavedSampleIds,
                favoriteSampleIds = cloudFavoriteSampleIds,
                recentStoryIds = cloudRecentIds,
                resumeHistory = cloudResumeHistory,
                userStories = storiesForBackup,
                savedStoryIds = savedIds,
                favoriteStoryIds = favIds
            )
        }
    }

    fun restoreFromBackupJson(rawJson: String) {
        if (!mutationRateLimiter.tryAcquire("backup_restore")) {
            _uiState.update {
                it.copy(backupErrorMessage = "Please wait briefly before running another restore.")
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBackupBusy = true, backupErrorMessage = null, backupStatusMessage = null) }
            val parsed = StoryBackupManager.parseAndValidate(rawJson)
            if (parsed.isFailure) {
                _uiState.update {
                    it.copy(
                        isBackupBusy = false,
                        backupErrorMessage = parsed.exceptionOrNull()?.localizedMessage ?: "Invalid backup file."
                    )
                }
                return@launch
            }

            val bundle = parsed.getOrThrow()
            var restoredStoriesCount = 0
            if (currentUserId.isNotBlank() && bundle.stories.isNotEmpty()) {
                val batchRes = cloudRepository.restoreStoriesBatch(currentUserId, bundle.stories)
                if (batchRes.isFailure) {
                    _uiState.update {
                        it.copy(
                            isBackupBusy = false,
                            backupErrorMessage = batchRes.exceptionOrNull()?.localizedMessage ?: "Failed to restore stories to cloud."
                        )
                    }
                    return@launch
                }
                restoredStoriesCount = batchRes.getOrDefault(bundle.stories.size)
            } else {
                restoredStoriesCount = bundle.stories.size
            }

            cloudSavedSampleIds = cloudSavedSampleIds + bundle.preferences.savedSampleIds
            cloudFavoriteSampleIds = cloudFavoriteSampleIds + bundle.preferences.favoriteSampleIds
            if (bundle.preferences.recentStoryIds.isNotEmpty()) {
                cloudRecentIds = (bundle.preferences.recentStoryIds + cloudRecentIds).distinct().take(50)
            }
            if (bundle.preferences.listeningHistory.isNotEmpty()) {
                cloudResumeHistory = cloudResumeHistory + bundle.preferences.listeningHistory
            }

            // Merge immediately into memory so UI updates cleanly even before snapshot echo
            val existingIds = cloudRecords.map { it.story.id }.toSet()
            val addedLocally = bundle.stories.filterNot { it.story.id in existingIds }
            if (addedLocally.isNotEmpty()) {
                cloudRecords = addedLocally + cloudRecords
            }

            val restoredProfile = bundle.preferences.profile
            _uiState.update { state ->
                state.copy(
                    isBackupBusy = false,
                    profile = state.profile.copy(
                        storytellerName = restoredProfile.storytellerName,
                        preferredLanguage = restoredProfile.preferredLanguage,
                        preferredVoiceId = restoredProfile.preferredVoiceId,
                        autoPlayNextScene = restoredProfile.autoPlayNextScene,
                        highQualityAudio = restoredProfile.highQualityAudio,
                        ambientSoundscape = restoredProfile.ambientSoundscape,
                        cinemaLockMode = restoredProfile.cinemaLockMode,
                        profileImageUrl = restoredProfile.profileImageUrl.ifBlank { state.profile.profileImageUrl },
                        profileStoragePath = restoredProfile.profileStoragePath.ifBlank { state.profile.profileStoragePath }
                    ),
                    backupStatusMessage = "Restored $restoredStoriesCount stories and profile preferences"
                )
            }
            reconcileMergedState(syncedNowMillis = System.currentTimeMillis())
            persistPreferences()
        }
    }

    fun onSearchQueryChanged(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun toggleSaveStory(storyId: String) {
        val currentState = _uiState.value
        val newSaved = storyId !in currentState.savedStoryIds

        if (storyId in sampleStoryIds) {
            cloudSavedSampleIds = if (newSaved) {
                cloudSavedSampleIds + storyId
            } else {
                cloudSavedSampleIds - storyId
            }
            _uiState.update { state ->
                state.copy(
                    savedStoryIds = if (newSaved) state.savedStoryIds + storyId else state.savedStoryIds - storyId
                )
            }
            persistPreferences()
            return
        }

        val targetStory = currentState.stories.firstOrNull { it.id == storyId }
            ?: currentState.creatorForm.generatedStory?.takeIf { it.id == storyId }

        if (targetStory != null && targetStory.id.startsWith("local_")) {
            persistLocalStoryFromAction(targetStory, savedToLibrary = true, favorite = false)
            return
        }

        if (targetStory != null && !targetStory.id.startsWith("local_")) {
            val isFav = storyId in currentState.favoriteStoryIds
            _uiState.update { state ->
                state.copy(
                    savedStoryIds = if (newSaved) state.savedStoryIds + storyId else state.savedStoryIds - storyId
                )
            }
            viewModelScope.launch {
                val res = cloudRepository.updateStoryFlags(
                    userId = currentUserId,
                    storyId = storyId,
                    savedToLibrary = newSaved,
                    favorite = isFav
                )
                res.onFailure { err ->
                    _uiState.update {
                        it.copy(cloudSyncError = err.localizedMessage ?: "Failed to update saved state.")
                    }
                }
            }
        }
    }

    fun toggleFavoriteStory(storyId: String) {
        val currentState = _uiState.value
        val newFavorite = storyId !in currentState.favoriteStoryIds

        if (storyId in sampleStoryIds) {
            cloudFavoriteSampleIds = if (newFavorite) {
                cloudFavoriteSampleIds + storyId
            } else {
                cloudFavoriteSampleIds - storyId
            }
            _uiState.update { state ->
                state.copy(
                    favoriteStoryIds = if (newFavorite) state.favoriteStoryIds + storyId else state.favoriteStoryIds - storyId
                )
            }
            persistPreferences()
            return
        }

        val targetStory = currentState.stories.firstOrNull { it.id == storyId }
            ?: currentState.creatorForm.generatedStory?.takeIf { it.id == storyId }

        if (targetStory != null && targetStory.id.startsWith("local_")) {
            persistLocalStoryFromAction(targetStory, savedToLibrary = true, favorite = true)
            return
        }

        if (!storyId.startsWith("local_")) {
            val isSaved = storyId in currentState.savedStoryIds
            _uiState.update { state ->
                state.copy(
                    favoriteStoryIds = if (newFavorite) state.favoriteStoryIds + storyId else state.favoriteStoryIds - storyId
                )
            }
            viewModelScope.launch {
                val res = cloudRepository.updateStoryFlags(
                    userId = currentUserId,
                    storyId = storyId,
                    savedToLibrary = isSaved,
                    favorite = newFavorite
                )
                res.onFailure { err ->
                    _uiState.update {
                        it.copy(cloudSyncError = err.localizedMessage ?: "Failed to update favorite.")
                    }
                }
            }
        }
    }

    private fun persistLocalStoryFromAction(
        story: Story,
        savedToLibrary: Boolean,
        favorite: Boolean
    ) {
        viewModelScope.launch {
            val result = cloudRepository.saveStory(
                userId = currentUserId,
                story = story,
                savedToLibrary = savedToLibrary,
                favorite = favorite
            )
            result.onSuccess { newDocId ->
                val persistedStory = story.copy(id = newDocId)
                _uiState.update { state ->
                    val updatedList = listOf(persistedStory) + state.stories.filterNot { it.id == newDocId }
                    val updatedActive = if (state.playerState.activeStory?.id == story.id) {
                        persistedStory
                    } else {
                        state.playerState.activeStory
                    }
                    val updatedGen = if (state.creatorForm.generatedStory?.id == story.id) {
                        persistedStory
                    } else {
                        state.creatorForm.generatedStory
                    }
                    state.copy(
                        stories = updatedList,
                        savedStoryIds = if (savedToLibrary) state.savedStoryIds + newDocId else state.savedStoryIds,
                        favoriteStoryIds = if (favorite) state.favoriteStoryIds + newDocId else state.favoriteStoryIds,
                        playerState = state.playerState.copy(activeStory = updatedActive),
                        creatorForm = state.creatorForm.copy(
                            generatedStory = updatedGen,
                            statusMessage = if (favorite) "Saved & Added to Favorites" else "Saved to your Library"
                        )
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(cloudSyncError = err.localizedMessage ?: "Could not save story to cloud library.")
                }
            }
        }
    }

    fun selectLibraryFilter(filter: LibraryFilter) {
        _uiState.update { it.copy(selectedLibraryFilter = filter) }
    }

    // --- Story Creator & Gemini AI Generation ---

    fun updateCreatorTopic(topic: String) {
        _uiState.update {
            it.copy(
                creatorForm = it.creatorForm.copy(
                    topic = topic,
                    topicError = null,
                    generationError = null
                )
            )
        }
    }

    fun updateCreatorCategory(category: StoryCategory) {
        _uiState.update {
            it.copy(creatorForm = it.creatorForm.copy(selectedCategory = category))
        }
    }

    fun updateCreatorLanguage(language: StoryLanguage) {
        _uiState.update {
            it.copy(creatorForm = it.creatorForm.copy(selectedLanguage = language))
        }
    }

    fun updateCreatorLength(length: StoryLength) {
        _uiState.update {
            it.copy(creatorForm = it.creatorForm.copy(selectedLength = length))
        }
    }

    fun updateCreatorCharacter(character: String) {
        _uiState.update {
            it.copy(creatorForm = it.creatorForm.copy(mainCharacter = character))
        }
    }

    fun updateCreatorMood(mood: StoryMood) {
        _uiState.update {
            it.copy(creatorForm = it.creatorForm.copy(selectedMood = mood))
        }
    }

    fun clearCreatorStatusMessage() {
        _uiState.update {
            it.copy(creatorForm = it.creatorForm.copy(statusMessage = null))
        }
    }

    fun setCreatorStatusMessage(message: String) {
        _uiState.update {
            it.copy(creatorForm = it.creatorForm.copy(statusMessage = message))
        }
    }

    fun generateStory() {
        val form = _uiState.value.creatorForm
        if (form.isGenerating) return

        val trimmedTopic = form.topic.trim()
        if (trimmedTopic.isEmpty()) {
            _uiState.update {
                it.copy(
                    creatorForm = it.creatorForm.copy(
                        topicError = "Please enter a story topic or premise before generating."
                    )
                )
            }
            return
        }

        val request = StoryGenerationRequest(
            topic = trimmedTopic,
            category = form.selectedCategory,
            language = form.selectedLanguage,
            length = form.selectedLength,
            mainCharacter = form.mainCharacter.trim(),
            mood = form.selectedMood
        )

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    creatorForm = it.creatorForm.copy(
                        isGenerating = true,
                        generationError = null,
                        statusMessage = null
                    )
                )
            }
            try {
                val generated = storyGenerator.generateStory(request)
                val nowMillis = System.currentTimeMillis()
                val draftId = "local_$nowMillis"
                val newStory = Story(
                    id = draftId,
                    title = generated.title,
                    subtitle = "AI Original • ${request.language.displayName}",
                    description = generated.plotSummary,
                    category = request.category,
                    mood = request.mood,
                    language = request.language,
                    narrator = "AI Story Studio",
                    durationMinutes = request.length.targetMinutes,
                    coverRes = coverDrawableForCategory(request.category),
                    scenes = generated.scenes,
                    introduction = generated.introduction,
                    plotSummary = generated.plotSummary,
                    ending = generated.ending,
                    createdAtMillis = nowMillis,
                    lengthLabel = request.length,
                    topic = request.topic,
                    isCreatedByUser = true,
                    isAiGenerated = true,
                    mainCharacter = request.mainCharacter.ifBlank { "Protagonist" }
                )

                _uiState.update {
                    it.copy(
                        creatorForm = it.creatorForm.copy(
                            isGenerating = false,
                            generatedStory = newStory,
                            generationError = null
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        creatorForm = it.creatorForm.copy(
                            isGenerating = false,
                            generationError = e.localizedMessage ?: "Could not generate story. Please try again."
                        )
                    )
                }
            }
        }
    }

    fun regenerateStory() {
        generateStory()
    }

    fun saveGeneratedStoryToLibrary(markFavorite: Boolean? = null) {
        val story = _uiState.value.creatorForm.generatedStory ?: return
        if (_uiState.value.creatorForm.isGenerating) return

        val currentSaved = story.id in _uiState.value.savedStoryIds && !story.id.startsWith("local_")
        val currentFav = story.id in _uiState.value.favoriteStoryIds && !story.id.startsWith("local_")
        val targetFav = markFavorite ?: currentFav
        val targetSaved = if (markFavorite != null) true else !currentSaved

        if (!story.id.startsWith("local_")) {
            _uiState.update { state ->
                state.copy(
                    savedStoryIds = if (targetSaved) state.savedStoryIds + story.id else state.savedStoryIds - story.id,
                    favoriteStoryIds = if (targetFav) state.favoriteStoryIds + story.id else state.favoriteStoryIds - story.id,
                    creatorForm = state.creatorForm.copy(
                        statusMessage = if (markFavorite == true) "Added to Favorites" else if (targetSaved) "Saved to Library" else "Removed from Saved"
                    )
                )
            }
            viewModelScope.launch {
                cloudRepository.updateStoryFlags(
                    userId = currentUserId,
                    storyId = story.id,
                    savedToLibrary = targetSaved,
                    favorite = targetFav
                ).onFailure { err ->
                    _uiState.update {
                        it.copy(cloudSyncError = err.localizedMessage ?: "Failed to update library flags.")
                    }
                }
            }
            return
        }

        viewModelScope.launch {
            val result = cloudRepository.saveStory(
                userId = currentUserId,
                story = story,
                savedToLibrary = true,
                favorite = targetFav
            )
            result.onSuccess { newDocId ->
                val persistedStory = story.copy(id = newDocId)
                _uiState.update { state ->
                    val updatedList = listOf(persistedStory) + state.stories.filterNot { it.id == newDocId }
                    state.copy(
                        stories = updatedList,
                        savedStoryIds = state.savedStoryIds + newDocId,
                        favoriteStoryIds = if (targetFav) state.favoriteStoryIds + newDocId else state.favoriteStoryIds,
                        creatorForm = state.creatorForm.copy(
                            generatedStory = persistedStory,
                            statusMessage = if (targetFav) "Saved & Added to Favorites" else "Saved to your Library"
                        )
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        creatorForm = it.creatorForm.copy(
                            generationError = err.localizedMessage ?: "Could not save story to cloud library."
                        )
                    )
                }
            }
        }
    }

    fun editStory(
        storyId: String,
        title: String,
        introduction: String,
        plotSummary: String,
        scenes: List<StoryScene>,
        ending: String
    ) {
        val currentGen = _uiState.value.creatorForm.generatedStory
        if (currentGen != null && currentGen.id == storyId) {
            val updatedGen = currentGen.copy(
                title = title,
                introduction = introduction,
                plotSummary = plotSummary,
                description = plotSummary,
                scenes = scenes,
                ending = ending
            )
            _uiState.update {
                it.copy(
                    creatorForm = it.creatorForm.copy(
                        generatedStory = updatedGen,
                        statusMessage = "Story edits applied"
                    )
                )
            }
        }

        val updatedStories = _uiState.value.stories.map { existing ->
            if (existing.id == storyId) {
                existing.copy(
                    title = title,
                    introduction = introduction,
                    plotSummary = plotSummary,
                    description = plotSummary,
                    scenes = scenes,
                    ending = ending
                )
            } else {
                existing
            }
        }
        _uiState.update { state ->
            val currentActive = state.playerState.activeStory
            val updatedActive = if (currentActive?.id == storyId) {
                updatedStories.firstOrNull { it.id == storyId }
                    ?: currentActive.copy(
                        title = title,
                        introduction = introduction,
                        plotSummary = plotSummary,
                        description = plotSummary,
                        scenes = scenes,
                        ending = ending
                    )
            } else {
                currentActive
            }
            state.copy(
                stories = updatedStories,
                playerState = state.playerState.copy(activeStory = updatedActive)
            )
        }

        // Invalidate currently prepared key & cached visual state if story text changed
        if (_uiState.value.playerState.activeStory?.id == storyId) {
            loadedChapterKey = null
        }
        _uiState.update { state ->
            state.copy(visualStates = state.visualStates - storyId)
        }
        viewModelScope.launch {
            visualRepository.clearStoryVisuals(storyId)
        }

        if (!storyId.startsWith("local_") && storyId !in sampleStoryIds) {
            viewModelScope.launch {
                cloudRepository.updateStoryContent(
                    userId = currentUserId,
                    storyId = storyId,
                    title = title,
                    introduction = introduction,
                    plotSummary = plotSummary,
                    scenes = scenes,
                    ending = ending
                ).onFailure { err ->
                    _uiState.update {
                        it.copy(cloudSyncError = err.localizedMessage ?: "Failed to save story edits.")
                    }
                }
            }
        }
    }

    // --- Story Player & AI Voice Narrator ---

    fun openStoryInPlayer(storyId: String) {
        val genStory = _uiState.value.creatorForm.generatedStory?.takeIf { it.id == storyId }
        val story = _uiState.value.stories.firstOrNull { it.id == storyId } ?: genStory ?: return

        // Save position of outgoing story if different
        val previousActive = _uiState.value.playerState.activeStory
        if (previousActive != null && previousActive.id != storyId) {
            saveCurrentPlaybackPosition()
            audioPlayer.pause()
            loadedChapterKey = null
        }

        val savedResume = cloudResumeHistory[storyId]
        val startScene = (savedResume?.sceneIndex ?: story.lastSceneIndex)
            .coerceIn(0, (story.scenes.size - 1).coerceAtLeast(0))
        val sceneDurationMs = ((story.scenes.getOrNull(startScene)?.durationSeconds ?: 180) * 1000L).coerceAtLeast(1000L)
        val initialElapsedMs = when {
            savedResume != null && savedResume.sceneIndex == startScene -> {
                val dur = if (savedResume.durationMs > 0L) savedResume.durationMs else sceneDurationMs
                savedResume.positionMs.coerceIn(0L, dur)
            }
            story.listeningProgress > 0f && startScene == story.lastSceneIndex -> {
                (sceneDurationMs * 0.35f).toLong().coerceIn(0L, sceneDurationMs)
            }
            else -> 0L
        }
        val effectiveDurMs = savedResume?.durationMs?.takeIf { it > 0L } ?: sceneDurationMs

        val updatedRecent = listOf(storyId) + _uiState.value.recentlyPlayedIds.filterNot { it == storyId }
        cloudRecentIds = updatedRecent

        val voiceId = _uiState.value.playerState.selectedVoiceId
            .ifBlank { _uiState.value.profile.preferredVoiceId }
        val isCached = audioRepository.hasCachedChapterAudio(story, startScene, voiceId)

        audioLoadJob?.cancel()
        _uiState.update { state ->
            state.copy(
                recentlyPlayedIds = updatedRecent,
                playerState = StoryPlayerState(
                    activeStory = story,
                    currentSceneIndex = startScene,
                    elapsedSecondsInScene = (initialElapsedMs / 1000L).toInt(),
                    elapsedMsInScene = initialElapsedMs,
                    totalDurationMsInScene = effectiveDurMs,
                    isPlaying = false,
                    isLoadingAudio = false,
                    audioStatusText = if (isCached) "Ready • Offline voice cache" else null,
                    audioError = null,
                    selectedVoiceId = voiceId,
                    playbackSpeed = state.playerState.playbackSpeed,
                    volume = state.playerState.volume,
                    showStoryText = state.playerState.showStoryText,
                    isFullScreen = false
                )
            )
        }

        if (isCached) {
            loadAndPlayChapter(
                story = story,
                sceneIndex = startScene,
                startPositionMs = initialElapsedMs,
                autoPlay = false
            )
        }

        if (!storyId.startsWith("local_")) {
            persistPreferences()
        }
        loadCachedVisuals(storyId)
    }

    fun togglePlayPause() {
        val player = _uiState.value.playerState
        val story = player.activeStory ?: return
        if (player.isLoadingAudio) return

        if (player.isPlaying) {
            audioPlayer.pause()
            _uiState.update {
                it.copy(playerState = it.playerState.copy(isPlaying = false))
            }
            saveCurrentPlaybackPosition(persistToCloud = true)
            return
        }

        val currentKey = chapterKey(story.id, player.currentSceneIndex, player.selectedVoiceId)
        val runtime = audioPlayer.runtimeState.value
        val isSamePrepared = loadedChapterKey == currentKey &&
            runtime.isPrepared &&
            runtime.activeStoryId == story.id &&
            runtime.activeSceneIndex == player.currentSceneIndex

        if (isSamePrepared) {
            audioPlayer.play()
        } else {
            loadAndPlayChapter(
                story = story,
                sceneIndex = player.currentSceneIndex,
                startPositionMs = player.elapsedMsInScene,
                autoPlay = true
            )
        }
    }

    fun retryAudioLoad() {
        val player = _uiState.value.playerState
        val story = player.activeStory ?: return
        if (player.isLoadingAudio) return
        loadedChapterKey = null
        loadAndPlayChapter(
            story = story,
            sceneIndex = player.currentSceneIndex,
            startPositionMs = player.elapsedMsInScene,
            autoPlay = true
        )
    }

    private fun loadAndPlayChapter(
        story: Story,
        sceneIndex: Int,
        startPositionMs: Long,
        autoPlay: Boolean
    ) {
        val voiceId = _uiState.value.playerState.selectedVoiceId
            .ifBlank { _uiState.value.profile.preferredVoiceId }
        val voice = VoiceCatalog.findVoice(voiceId)
        val orderedScenes = story.scenes.sortedBy { it.sceneNumber }
        val scene = orderedScenes.getOrNull(sceneIndex) ?: return

        audioLoadJob?.cancel()
        audioLoadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    playerState = it.playerState.copy(
                        isLoadingAudio = true,
                        audioError = null,
                        audioStatusText = "Preparing Chapter ${sceneIndex + 1} (${voice.displayName})…"
                    )
                )
            }

            var result = audioRepository.getOrCreateChapterAudio(
                story = story,
                sceneIndex = sceneIndex,
                voiceId = voice.id
            )

            // Cross-device audio hydration: if local synthesis was blocked or skipped and cloudAudioRefs has this voice, try downloading
            if (result.isFailure) {
                val cloudRef = story.cloudAudioRefs[sceneIndex]?.takeIf {
                    it.voiceId == voice.id && (it.storagePath.isNotBlank() || it.downloadUrl.isNotBlank())
                }
                if (cloudRef != null && currentUserId.isNotBlank()) {
                    val dlBytes = cloudStorage.downloadBytes(
                        userId = currentUserId,
                        storagePathOrUrl = cloudRef.storagePath.ifBlank { cloudRef.downloadUrl }
                    ).getOrNull()
                    if (dlBytes != null) {
                        val imported = audioRepository.importCachedChapterAudioBytes(
                            story = story,
                            sceneIndex = sceneIndex,
                            voiceId = voice.id,
                            wavBytes = dlBytes
                        )
                        if (imported.isSuccess) {
                            result = imported
                        }
                    }
                }
            }

            result.onSuccess { asset ->
                val currentPlayer = _uiState.value.playerState
                if (currentPlayer.activeStory?.id != story.id || currentPlayer.currentSceneIndex != sceneIndex) {
                    return@onSuccess
                }

                loadedChapterKey = chapterKey(story.id, sceneIndex, voice.id)
                val safeDuration = asset.durationMs.coerceAtLeast(1000L)
                val safeStart = startPositionMs.coerceIn(0L, (safeDuration - 400L).coerceAtLeast(0L))

                _uiState.update {
                    it.copy(
                        playerState = it.playerState.copy(
                            isLoadingAudio = false,
                            audioError = null,
                            totalDurationMsInScene = safeDuration,
                            elapsedMsInScene = safeStart,
                            elapsedSecondsInScene = (safeStart / 1000L).toInt(),
                            audioStatusText = if (asset.fromCache) {
                                "${voice.displayName} • Cached locally"
                            } else {
                                "${voice.displayName} • ${story.language.displayName}"
                            }
                        )
                    )
                }

                audioPlayer.loadAndPlayChapter(
                    storyId = story.id,
                    storyTitle = story.title,
                    chapterTitle = scene.title,
                    sceneIndex = sceneIndex,
                    totalScenes = orderedScenes.size,
                    narratorVoiceName = voice.displayName,
                    coverResId = story.coverRes,
                    filePath = asset.filePath,
                    startPositionMs = safeStart,
                    playbackSpeed = currentPlayer.playbackSpeed,
                    volume = currentPlayer.volume,
                    autoPlay = autoPlay
                )

                // Upload freshly synthesized chapter audio to Cloud Storage & sync audioRefs in Firestore
                if (!story.id.startsWith("local_") && story.id !in sampleStoryIds && currentUserId.isNotBlank()) {
                    val existingRef = story.cloudAudioRefs[sceneIndex]
                    if (existingRef == null || existingRef.voiceId != voice.id || existingRef.storagePath.isBlank()) {
                        uploadChapterAudioInBackground(story, sceneIndex, voice.id, asset.filePath, safeDuration)
                    }
                }

                if (autoPlay && sceneIndex + 1 < orderedScenes.size) {
                    prefetchNextChapter(story, sceneIndex + 1, voice.id)
                }
            }.onFailure { err ->
                safeLogError("Chapter audio synthesis failed", err)
                _uiState.update {
                    it.copy(
                        playerState = it.playerState.copy(
                            isLoadingAudio = false,
                            isPlaying = false,
                            audioStatusText = null,
                            audioError = err.localizedMessage ?: "Failed to generate chapter audio."
                        )
                    )
                }
            }
        }
    }

    private fun prefetchNextChapter(story: Story, nextSceneIndex: Int, voiceId: String) {
        if (audioRepository.hasCachedChapterAudio(story, nextSceneIndex, voiceId)) return
        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch {
            audioRepository.getOrCreateChapterAudio(
                story = story,
                sceneIndex = nextSceneIndex,
                voiceId = voiceId
            )
        }
    }

    fun selectVoice(voiceId: String) {
        val voice = VoiceCatalog.findVoice(voiceId)
        val wasPlaying = _uiState.value.playerState.isPlaying
        val currentPos = _uiState.value.playerState.elapsedMsInScene

        loadedChapterKey = null
        _uiState.update { state ->
            state.copy(
                profile = state.profile.copy(preferredVoiceId = voice.id),
                playerState = state.playerState.copy(
                    selectedVoiceId = voice.id,
                    audioError = null,
                    audioStatusText = "Voice selected: ${voice.displayName} (${voice.tone})"
                )
            )
        }
        persistPreferences()

        val active = _uiState.value.playerState.activeStory
        if (wasPlaying && active != null) {
            loadAndPlayChapter(
                story = active,
                sceneIndex = _uiState.value.playerState.currentSceneIndex,
                startPositionMs = currentPos,
                autoPlay = true
            )
        }
    }

    fun previewVoice(voiceId: String) {
        val voice = VoiceCatalog.findVoice(voiceId)
        val currentPreview = _uiState.value.playerState.previewingVoiceId
        if (currentPreview == voice.id) {
            stopVoicePreview()
            return
        }

        val language = _uiState.value.playerState.activeStory?.language
            ?: _uiState.value.profile.preferredLanguage

        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    playerState = it.playerState.copy(
                        previewingVoiceId = voice.id,
                        previewError = null
                    )
                )
            }
            val res = audioRepository.getOrCreateVoicePreview(
                storyLanguage = language,
                voiceId = voice.id
            )
            res.onSuccess { asset ->
                if (_uiState.value.playerState.previewingVoiceId == voice.id) {
                    audioPlayer.playPreview(
                        filePath = asset.filePath,
                        voiceId = voice.id,
                        voiceDisplayName = voice.displayName
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        playerState = it.playerState.copy(
                            previewingVoiceId = null,
                            previewError = err.localizedMessage ?: "Unable to preview voice."
                        )
                    )
                }
            }
        }
    }

    fun stopVoicePreview() {
        previewJob?.cancel()
        audioPlayer.stopPreview()
        _uiState.update {
            it.copy(
                playerState = it.playerState.copy(
                    previewingVoiceId = null,
                    previewError = null
                )
            )
        }
    }

    fun pausePlayback() {
        saveCurrentPlaybackPosition(persistToCloud = true)
        audioPlayer.pause()
        _uiState.update {
            it.copy(playerState = it.playerState.copy(isPlaying = false))
        }
    }

    fun seekToSecond(seconds: Int) {
        seekToMs(seconds.toLong() * 1000L)
    }

    fun seekToMs(positionMs: Long) {
        val player = _uiState.value.playerState
        val durationMs = player.effectiveDurationMs
        val clampedMs = positionMs.coerceIn(0L, durationMs)
        _uiState.update {
            it.copy(
                playerState = it.playerState.copy(
                    elapsedMsInScene = clampedMs,
                    elapsedSecondsInScene = (clampedMs / 1000L).toInt()
                )
            )
        }
        val active = player.activeStory
        if (active != null && audioPlayer.runtimeState.value.isPrepared &&
            audioPlayer.runtimeState.value.activeStoryId == active.id &&
            audioPlayer.runtimeState.value.activeSceneIndex == player.currentSceneIndex
        ) {
            audioPlayer.seekTo(clampedMs)
        }
        saveCurrentPlaybackPosition(persistToCloud = false)
    }

    fun rewind10Seconds() {
        val currentMs = _uiState.value.playerState.elapsedMsInScene
        seekToMs((currentMs - 10_000L).coerceAtLeast(0L))
    }

    fun forward10Seconds() {
        val player = _uiState.value.playerState
        seekToMs((player.elapsedMsInScene + 10_000L).coerceAtMost(player.effectiveDurationMs))
    }

    fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        _uiState.update {
            it.copy(playerState = it.playerState.copy(volume = clamped))
        }
        audioPlayer.setVolume(clamped)
    }

    fun cyclePlaybackSpeed() {
        val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        val current = _uiState.value.playerState.playbackSpeed
        val nextIndex = (speeds.indexOf(current) + 1) % speeds.size
        val nextSpeed = speeds[nextIndex]
        _uiState.update {
            it.copy(playerState = it.playerState.copy(playbackSpeed = nextSpeed))
        }
        audioPlayer.setSpeed(nextSpeed)
    }

    fun previousScene() {
        val cur = _uiState.value.playerState.currentSceneIndex
        val newIndex = (cur - 1).coerceAtLeast(0)
        if (newIndex != cur) {
            selectSceneInternal(newIndex, forceAutoPlay = _uiState.value.playerState.isPlaying)
        }
    }

    fun nextScene() {
        val player = _uiState.value.playerState
        val maxIndex = ((player.activeStory?.scenes?.size ?: 1) - 1).coerceAtLeast(0)
        val newIndex = (player.currentSceneIndex + 1).coerceAtMost(maxIndex)
        if (newIndex != player.currentSceneIndex) {
            selectSceneInternal(newIndex, forceAutoPlay = player.isPlaying)
        }
    }

    fun selectScene(index: Int) {
        selectSceneInternal(index, forceAutoPlay = _uiState.value.playerState.isPlaying)
    }

    private fun selectSceneInternal(index: Int, forceAutoPlay: Boolean) {
        val story = _uiState.value.playerState.activeStory ?: return
        val maxIndex = (story.scenes.size - 1).coerceAtLeast(0)
        val boundedIndex = index.coerceIn(0, maxIndex)
        val defaultDurationMs = ((story.scenes.getOrNull(boundedIndex)?.durationSeconds ?: 180) * 1000L).coerceAtLeast(1000L)

        audioLoadJob?.cancel()
        if (!forceAutoPlay) {
            audioPlayer.pause()
        }
        loadedChapterKey = null

        updateLocalResumeEntry(
            storyId = story.id,
            sceneIndex = boundedIndex,
            positionMs = 0L,
            durationMs = defaultDurationMs
        )
        persistPreferences()

        _uiState.update {
            val updatedStories = applyResumeProgressToStories(it.stories, cloudResumeHistory)
            it.copy(
                stories = updatedStories,
                resumePositions = cloudResumeHistory,
                playerState = it.playerState.copy(
                    currentSceneIndex = boundedIndex,
                    elapsedMsInScene = 0L,
                    elapsedSecondsInScene = 0,
                    totalDurationMsInScene = defaultDurationMs,
                    isPlaying = false,
                    isLoadingAudio = false,
                    audioError = null,
                    audioStatusText = null
                )
            )
        }

        if (forceAutoPlay) {
            loadAndPlayChapter(
                story = story,
                sceneIndex = boundedIndex,
                startPositionMs = 0L,
                autoPlay = true
            )
        }
    }

    private fun saveCurrentPlaybackPosition(persistToCloud: Boolean = false) {
        val player = _uiState.value.playerState
        val active = player.activeStory ?: return
        updateLocalResumeEntry(
            storyId = active.id,
            sceneIndex = player.currentSceneIndex,
            positionMs = player.elapsedMsInScene,
            durationMs = player.effectiveDurationMs
        )
        _uiState.update {
            it.copy(
                stories = applyResumeProgressToStories(it.stories, cloudResumeHistory),
                resumePositions = cloudResumeHistory
            )
        }
        if (persistToCloud) {
            persistPreferences()
        }
    }

    fun toggleStoryText() {
        _uiState.update {
            it.copy(playerState = it.playerState.copy(showStoryText = !it.playerState.showStoryText))
        }
    }

    fun toggleFullScreen() {
        _uiState.update {
            it.copy(playerState = it.playerState.copy(isFullScreen = !it.playerState.isFullScreen))
        }
    }

    fun exitFullScreen() {
        _uiState.update {
            it.copy(playerState = it.playerState.copy(isFullScreen = false))
        }
    }

    // --- Profile & Settings ---

    fun updateStorytellerName(name: String) {
        val cleaned = name.trim()
        if (cleaned.isNotEmpty()) {
            _uiState.update {
                it.copy(profile = it.profile.copy(storytellerName = cleaned))
            }
            persistPreferences()
        }
    }

    fun updatePreferredLanguage(language: StoryLanguage) {
        _uiState.update {
            it.copy(
                profile = it.profile.copy(preferredLanguage = language),
                creatorForm = it.creatorForm.copy(selectedLanguage = language)
            )
        }
        persistPreferences()
    }

    fun toggleAutoPlayNextScene(enabled: Boolean) {
        _uiState.update {
            it.copy(profile = it.profile.copy(autoPlayNextScene = enabled))
        }
        persistPreferences()
    }

    fun toggleHighQualityAudio(enabled: Boolean) {
        _uiState.update {
            it.copy(profile = it.profile.copy(highQualityAudio = enabled))
        }
        persistPreferences()
    }

    fun toggleAmbientSoundscape(enabled: Boolean) {
        _uiState.update {
            it.copy(profile = it.profile.copy(ambientSoundscape = enabled))
        }
        persistPreferences()
    }

    fun toggleCinemaLockMode(enabled: Boolean) {
        _uiState.update {
            it.copy(profile = it.profile.copy(cinemaLockMode = enabled))
        }
        persistPreferences()
    }

    private fun persistPreferences() {
        if (currentUserId.isBlank()) return
        val state = _uiState.value
        viewModelScope.launch {
            cloudRepository.savePreferences(
                userId = currentUserId,
                profile = state.profile,
                savedSampleIds = cloudSavedSampleIds,
                favoriteSampleIds = cloudFavoriteSampleIds,
                recentStoryIds = cloudRecentIds,
                listeningHistory = cloudResumeHistory
            ).onFailure { err ->
                safeLogWarn("Failed to persist preferences: ${err.message}", err)
            }
        }
    }

    private fun safeLogWarn(message: String, err: Throwable? = null) {
        runCatching { Log.w(TAG, message, err) }
    }

    private fun safeLogError(message: String, err: Throwable? = null) {
        runCatching { Log.e(TAG, message, err) }
    }

    private fun chapterKey(storyId: String, sceneIndex: Int, voiceId: String): String =
        "$storyId|$sceneIndex|$voiceId"

    // --- AI Scene Illustration & Video Animation (Phase 4) ---

    fun openStoryGallery(storyId: String) {
        loadCachedVisuals(storyId)
    }

    fun loadCachedVisuals(storyId: String) {
        val story = findStoryById(storyId) ?: return
        viewModelScope.launch {
            val cached = visualRepository.loadCachedVisualState(story)
            _uiState.update { state ->
                val existing = state.visualStates[storyId]
                val mergedMedia = if (existing == null) {
                    cached.sceneMediaByIndex
                } else {
                    (cached.sceneMediaByIndex.keys + existing.sceneMediaByIndex.keys).associateWith { idx ->
                        val cur = existing.sceneMediaByIndex[idx]
                        val disk = cached.sceneMediaByIndex[idx]
                        when {
                            cur != null && (cur.isGeneratingImage || cur.isGeneratingVideo) -> cur
                            disk != null -> disk
                            cur != null -> cur
                            else -> SceneVisualMedia(sceneNumber = idx + 1, sceneIndex = idx)
                        }
                    }
                }
                val mergedState = (existing ?: cached).copy(
                    plan = existing?.plan ?: cached.plan,
                    sceneMediaByIndex = mergedMedia
                )
                state.copy(visualStates = state.visualStates + (storyId to mergedState))
            }
            hydrateRemoteVisualMediaIfMissing(story, cached)
        }
    }

    private fun hydrateRemoteVisualMediaIfMissing(story: Story, localState: StoryVisualState) {
        if (currentUserId.isBlank() || story.cloudMediaRefs.isEmpty()) return
        story.cloudMediaRefs.forEach { (sceneIdx, ref) ->
            val curMedia = localState.sceneMediaByIndex[sceneIdx]
            if (curMedia?.imagePath == null && ref.imageStoragePath.isNotBlank()) {
                viewModelScope.launch {
                    val dl = cloudStorage.downloadBytes(currentUserId, ref.imageStoragePath).getOrNull() ?: return@launch
                    val imported = visualRepository.importCachedSceneImageBytes(story, sceneIdx, dl).getOrNull() ?: return@launch
                    updateVisualState(story.id) { state ->
                        val cur = state.sceneMediaByIndex[sceneIdx] ?: imported
                        state.copy(
                            sceneMediaByIndex = state.sceneMediaByIndex + (
                                sceneIdx to cur.copy(
                                    imagePath = imported.imagePath,
                                    imageFromCache = true
                                )
                            )
                        )
                    }
                }
            }
            if (curMedia?.videoPath == null && ref.videoStoragePath.isNotBlank()) {
                viewModelScope.launch {
                    val dl = cloudStorage.downloadBytes(currentUserId, ref.videoStoragePath).getOrNull() ?: return@launch
                    val imported = visualRepository.importCachedSceneVideoBytes(story, sceneIdx, dl).getOrNull() ?: return@launch
                    updateVisualState(story.id) { state ->
                        val cur = state.sceneMediaByIndex[sceneIdx] ?: imported
                        state.copy(
                            sceneMediaByIndex = state.sceneMediaByIndex + (
                                sceneIdx to cur.copy(
                                    videoPath = imported.videoPath,
                                    videoFromCache = true
                                )
                            )
                        )
                    }
                }
            }
        }
    }

    private fun uploadChapterAudioInBackground(
        story: Story,
        sceneIndex: Int,
        voiceId: String,
        filePath: String,
        durationMs: Long
    ) {
        if (cloudStorage is NoOpCloudStorageService) return
        viewModelScope.launch {
            val bytes = withContext(ioDispatcher) {
                runCatching { File(filePath).takeIf { it.exists() }?.readBytes() }.getOrNull()
            } ?: return@launch
            val fileName = File(filePath).name.ifBlank { "ch_${sceneIndex + 1}_$voiceId.wav" }
            val uploaded = cloudStorage.uploadStoryAsset(
                userId = currentUserId,
                storyId = story.id,
                folder = StoryAssetFolder.AUDIO,
                fileName = fileName,
                bytes = bytes,
                mimeType = "audio/wav"
            ).getOrNull() ?: return@launch

            val ref = CloudAudioRef(
                sceneIndex = sceneIndex,
                voiceId = voiceId,
                storagePath = uploaded.storagePath,
                downloadUrl = uploaded.downloadUrl,
                durationMs = durationMs
            )
            val latestStory = findStoryById(story.id) ?: story
            val updatedAudioRefs = latestStory.cloudAudioRefs + (sceneIndex to ref)
            cloudRepository.syncStoryMediaRefs(
                userId = currentUserId,
                storyId = story.id,
                audioRefs = updatedAudioRefs,
                mediaRefs = null
            )
        }
    }

    private fun uploadSceneMediaInBackground(
        story: Story,
        sceneIndex: Int,
        media: SceneVisualMedia,
        uploadVideo: Boolean
    ) {
        if (cloudStorage is NoOpCloudStorageService) return
        if (story.id.startsWith("local_") || story.id in sampleStoryIds || currentUserId.isBlank()) return
        viewModelScope.launch {
            var latestRef = (findStoryById(story.id) ?: story).cloudMediaRefs[sceneIndex]
                ?: CloudVisualMediaRef(sceneIndex = sceneIndex)

            val imgPath = media.imagePath
            if (!uploadVideo && !imgPath.isNullOrBlank() && latestRef.imageStoragePath.isBlank()) {
                val imgBytes = withContext(ioDispatcher) {
                    runCatching { File(imgPath).takeIf { it.exists() }?.readBytes() }.getOrNull()
                }
                if (imgBytes != null) {
                    val mime = if (imgPath.endsWith(".jpg", true) || imgPath.endsWith(".jpeg", true)) "image/jpeg" else "image/png"
                    val uploadedImg = cloudStorage.uploadStoryAsset(
                        userId = currentUserId,
                        storyId = story.id,
                        folder = StoryAssetFolder.IMAGES,
                        fileName = File(imgPath).name,
                        bytes = imgBytes,
                        mimeType = mime
                    ).getOrNull()
                    if (uploadedImg != null) {
                        latestRef = latestRef.copy(
                            imageStoragePath = uploadedImg.storagePath,
                            imageDownloadUrl = uploadedImg.downloadUrl
                        )
                    }
                }
            }

            val vidPath = media.videoPath
            if (uploadVideo && !vidPath.isNullOrBlank() && latestRef.videoStoragePath.isBlank()) {
                val vidBytes = withContext(ioDispatcher) {
                    runCatching { File(vidPath).takeIf { it.exists() }?.readBytes() }.getOrNull()
                }
                if (vidBytes != null) {
                    val uploadedVid = cloudStorage.uploadStoryAsset(
                        userId = currentUserId,
                        storyId = story.id,
                        folder = StoryAssetFolder.VIDEOS,
                        fileName = File(vidPath).name,
                        bytes = vidBytes,
                        mimeType = "video/mp4"
                    ).getOrNull()
                    if (uploadedVid != null) {
                        latestRef = latestRef.copy(
                            videoStoragePath = uploadedVid.storagePath,
                            videoDownloadUrl = uploadedVid.downloadUrl
                        )
                    }
                }
            }

            if (latestRef.imageStoragePath.isNotBlank() || latestRef.videoStoragePath.isNotBlank()) {
                val latestStory = findStoryById(story.id) ?: story
                val updatedMap = latestStory.cloudMediaRefs + (sceneIndex to latestRef)
                cloudRepository.syncStoryMediaRefs(
                    userId = currentUserId,
                    storyId = story.id,
                    audioRefs = null,
                    mediaRefs = updatedMap
                )
            }
        }
    }

    fun ensureVisualPlan(storyId: String) {
        val story = findStoryById(storyId) ?: return
        val current = _uiState.value.visualStates[storyId]
        if (current?.isAnalyzingScenes == true || current?.plan != null) return

        val jobKey = "plan|$storyId"
        visualJobs[jobKey]?.cancel()
        visualJobs[jobKey] = viewModelScope.launch {
            updateVisualState(storyId) {
                it.copy(isAnalyzingScenes = true, analysisError = null)
            }
            val result = visualRepository.getOrCreateVisualPlan(story)
            result.onSuccess { plan ->
                updateVisualState(storyId) {
                    it.copy(plan = plan, isAnalyzingScenes = false, analysisError = null)
                }
            }.onFailure { err ->
                safeLogWarn("Scene visual plan analysis failed", err)
                updateVisualState(storyId) {
                    it.copy(
                        isAnalyzingScenes = false,
                        analysisError = err.localizedMessage ?: "Failed to analyze story scenes."
                    )
                }
            }
        }
    }

    fun generateSceneImage(storyId: String, sceneIndex: Int, forceRegenerate: Boolean = false) {
        val story = findStoryById(storyId) ?: return
        val orderedScenes = story.scenes.sortedBy { it.sceneNumber }
        val scene = orderedScenes.getOrNull(sceneIndex) ?: return

        val existingMedia = _uiState.value.visualStates[storyId]?.sceneMediaByIndex?.get(sceneIndex)
        if (existingMedia?.isGeneratingImage == true) return

        val jobKey = "img|$storyId|$sceneIndex"
        visualJobs[jobKey]?.cancel()
        visualJobs[jobKey] = viewModelScope.launch {
            val needsPlan = _uiState.value.visualStates[storyId]?.plan == null
            updateVisualState(storyId) { state ->
                val curMedia = state.sceneMediaByIndex[sceneIndex]
                    ?: SceneVisualMedia(sceneNumber = scene.sceneNumber, sceneIndex = sceneIndex)
                state.copy(
                    isAnalyzingScenes = needsPlan,
                    analysisError = null,
                    galleryStatusMessage = null,
                    sceneMediaByIndex = state.sceneMediaByIndex + (
                        sceneIndex to curMedia.copy(
                            isGeneratingImage = true,
                            imageError = null
                        )
                    )
                )
            }

            val planRes = visualRepository.getOrCreateVisualPlan(story)
            if (planRes.isFailure) {
                val errMsg = planRes.exceptionOrNull()?.localizedMessage ?: "Could not break story into visual scenes."
                updateVisualState(storyId) { state ->
                    val curMedia = state.sceneMediaByIndex[sceneIndex]
                        ?: SceneVisualMedia(sceneNumber = scene.sceneNumber, sceneIndex = sceneIndex)
                    state.copy(
                        isAnalyzingScenes = false,
                        analysisError = errMsg,
                        sceneMediaByIndex = state.sceneMediaByIndex + (
                            sceneIndex to curMedia.copy(isGeneratingImage = false, imageError = errMsg)
                        )
                    )
                }
                return@launch
            }

            val plan = planRes.getOrThrow()
            updateVisualState(storyId) { it.copy(plan = plan, isAnalyzingScenes = false) }

            val imgRes = visualRepository.getOrCreateSceneImage(
                story = story,
                sceneIndex = sceneIndex,
                forceRegenerate = forceRegenerate
            )
            imgRes.onSuccess { media ->
                updateVisualState(storyId) { state ->
                    state.copy(
                        sceneMediaByIndex = state.sceneMediaByIndex + (sceneIndex to media),
                        galleryStatusMessage = if (media.usedCharacterReference) {
                            "Scene ${media.sceneNumber} illustrated with consistent character reference"
                        } else {
                            "Scene ${media.sceneNumber} illustrated"
                        }
                    )
                }
                uploadSceneMediaInBackground(story, sceneIndex, media, uploadVideo = false)
            }.onFailure { err ->
                safeLogWarn("Scene illustration failed", err)
                val errMsg = err.localizedMessage ?: "Failed to generate scene illustration."
                updateVisualState(storyId) { state ->
                    val curMedia = state.sceneMediaByIndex[sceneIndex]
                        ?: SceneVisualMedia(sceneNumber = scene.sceneNumber, sceneIndex = sceneIndex)
                    state.copy(
                        sceneMediaByIndex = state.sceneMediaByIndex + (
                            sceneIndex to curMedia.copy(isGeneratingImage = false, imageError = errMsg)
                        )
                    )
                }
            }
        }
    }

    fun generateAllSceneImages(storyId: String) {
        val story = findStoryById(storyId) ?: return
        val orderedScenes = story.scenes.sortedBy { it.sceneNumber }
        if (orderedScenes.isEmpty()) return

        if (_uiState.value.visualStates[storyId]?.isBatchGeneratingImages == true) return

        val jobKey = "batch|$storyId"
        visualJobs[jobKey]?.cancel()
        visualJobs[jobKey] = viewModelScope.launch {
            updateVisualState(storyId) {
                it.copy(
                    isAnalyzingScenes = it.plan == null,
                    analysisError = null,
                    isBatchGeneratingImages = true,
                    batchProgressCurrent = 0,
                    batchProgressTotal = orderedScenes.size,
                    galleryStatusMessage = "Analyzing visual scenes & character sheet…"
                )
            }

            val planRes = visualRepository.getOrCreateVisualPlan(story)
            if (planRes.isFailure) {
                val errMsg = planRes.exceptionOrNull()?.localizedMessage ?: "Failed to analyze visual scenes."
                updateVisualState(storyId) {
                    it.copy(
                        isAnalyzingScenes = false,
                        analysisError = errMsg,
                        isBatchGeneratingImages = false,
                        galleryStatusMessage = null
                    )
                }
                return@launch
            }

            val plan = planRes.getOrThrow()
            updateVisualState(storyId) {
                it.copy(
                    plan = plan,
                    isAnalyzingScenes = false,
                    batchProgressTotal = plan.sceneSpecs.size
                )
            }

            var completed = 0
            // Process Scene 0 first so all subsequent scenes anchor to Scene 0's character reference image
            for (idx in plan.sceneSpecs.indices) {
                val spec = plan.sceneSpecs[idx]
                updateVisualState(storyId) { state ->
                    val cur = state.sceneMediaByIndex[idx]
                        ?: SceneVisualMedia(sceneNumber = spec.sceneNumber, sceneIndex = idx)
                    state.copy(
                        batchProgressCurrent = idx + 1,
                        galleryStatusMessage = "Illustrating Scene ${idx + 1} of ${plan.sceneSpecs.size}…",
                        sceneMediaByIndex = state.sceneMediaByIndex + (
                            idx to cur.copy(isGeneratingImage = true, imageError = null)
                        )
                    )
                }

                val res = visualRepository.getOrCreateSceneImage(story = story, sceneIndex = idx)
                res.onSuccess { media ->
                    completed++
                    updateVisualState(storyId) { state ->
                        state.copy(
                            sceneMediaByIndex = state.sceneMediaByIndex + (idx to media)
                        )
                    }
                    uploadSceneMediaInBackground(story, idx, media, uploadVideo = false)
                }.onFailure { err ->
                    val errMsg = err.localizedMessage ?: "Scene ${idx + 1} illustration failed."
                    updateVisualState(storyId) { state ->
                        val cur = state.sceneMediaByIndex[idx]
                            ?: SceneVisualMedia(sceneNumber = spec.sceneNumber, sceneIndex = idx)
                        state.copy(
                            isBatchGeneratingImages = false,
                            galleryStatusMessage = if (completed > 0) {
                                "Generated $completed scene(s) before stopping: $errMsg"
                            } else {
                                null
                            },
                            sceneMediaByIndex = state.sceneMediaByIndex + (
                                idx to cur.copy(isGeneratingImage = false, imageError = errMsg)
                            )
                        )
                    }
                    return@launch
                }
            }

            updateVisualState(storyId) {
                it.copy(
                    isBatchGeneratingImages = false,
                    batchProgressCurrent = plan.sceneSpecs.size,
                    galleryStatusMessage = "All ${plan.sceneSpecs.size} scenes illustrated with consistent character identity"
                )
            }
        }
    }

    fun animateScene(storyId: String, sceneIndex: Int) {
        val story = findStoryById(storyId) ?: return
        val orderedScenes = story.scenes.sortedBy { it.sceneNumber }
        val scene = orderedScenes.getOrNull(sceneIndex) ?: return

        val existing = _uiState.value.visualStates[storyId]?.sceneMediaByIndex?.get(sceneIndex)
        if (existing?.isGeneratingVideo == true) return

        val jobKey = "vid|$storyId|$sceneIndex"
        visualJobs[jobKey]?.cancel()
        visualJobs[jobKey] = viewModelScope.launch {
            updateVisualState(storyId) { state ->
                val cur = state.sceneMediaByIndex[sceneIndex]
                    ?: SceneVisualMedia(sceneNumber = scene.sceneNumber, sceneIndex = sceneIndex)
                state.copy(
                    galleryStatusMessage = null,
                    sceneMediaByIndex = state.sceneMediaByIndex + (
                        sceneIndex to cur.copy(
                            isGeneratingVideo = true,
                            videoProgressText = "Preparing AI animation…",
                            videoError = null
                        )
                    )
                )
            }

            val res = visualRepository.animateScene(
                story = story,
                sceneIndex = sceneIndex
            ) { progressMsg ->
                updateVisualState(storyId) { state ->
                    val cur = state.sceneMediaByIndex[sceneIndex]
                        ?: SceneVisualMedia(sceneNumber = scene.sceneNumber, sceneIndex = sceneIndex)
                    state.copy(
                        sceneMediaByIndex = state.sceneMediaByIndex + (
                            sceneIndex to cur.copy(videoProgressText = progressMsg)
                        )
                    )
                }
            }

            res.onSuccess { updatedMedia ->
                updateVisualState(storyId) { state ->
                    state.copy(
                        sceneMediaByIndex = state.sceneMediaByIndex + (sceneIndex to updatedMedia),
                        galleryStatusMessage = "Scene ${updatedMedia.sceneNumber} AI video clip ready"
                    )
                }
                uploadSceneMediaInBackground(story, sceneIndex, updatedMedia, uploadVideo = true)
            }.onFailure { err ->
                safeLogWarn("Scene video animation failed", err)
                val errMsg = err.localizedMessage ?: "Failed to animate scene clip."
                updateVisualState(storyId) { state ->
                    val cur = state.sceneMediaByIndex[sceneIndex]
                        ?: SceneVisualMedia(sceneNumber = scene.sceneNumber, sceneIndex = sceneIndex)
                    state.copy(
                        sceneMediaByIndex = state.sceneMediaByIndex + (
                            sceneIndex to cur.copy(
                                isGeneratingVideo = false,
                                videoProgressText = null,
                                videoError = errMsg
                            )
                        )
                    )
                }
            }
        }
    }

    fun setGalleryStatusMessage(storyId: String, message: String?) {
        updateVisualState(storyId) { it.copy(galleryStatusMessage = message) }
    }

    private fun updateVisualState(
        storyId: String,
        transform: (StoryVisualState) -> StoryVisualState
    ) {
        _uiState.update { state ->
            val current = state.visualStates[storyId] ?: StoryVisualState(storyId = storyId)
            state.copy(visualStates = state.visualStates + (storyId to transform(current)))
        }
    }

    private fun findStoryById(storyId: String): Story? {
        val state = _uiState.value
        return state.stories.firstOrNull { it.id == storyId }
            ?: state.creatorForm.generatedStory?.takeIf { it.id == storyId }
            ?: state.playerState.activeStory?.takeIf { it.id == storyId }
    }

    override fun onCleared() {
        super.onCleared()
        audioLoadJob?.cancel()
        prefetchJob?.cancel()
        previewJob?.cancel()
        visualJobs.values.forEach { it.cancel() }
        visualJobs.clear()
        audioPlayer.stop()
    }

    private companion object {
        const val TAG = "StoryWorldVM"
        const val RESUME_SYNC_INTERVAL_MS = 5_000L
    }
}
