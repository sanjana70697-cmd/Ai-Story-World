package com.example.audio

import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

data class AudioPlaybackRuntimeState(
    val activeStoryId: String? = null,
    val activeSceneIndex: Int = 0,
    val isPlaying: Boolean = false,
    val isPrepared: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val volume: Float = 1.0f,
    val errorMessage: String? = null,
    val isPreviewPlaying: Boolean = false,
    val previewVoiceId: String? = null
)

sealed interface AudioControllerEvent {
    data class ChapterCompleted(val storyId: String, val sceneIndex: Int) : AudioControllerEvent
    data class SkipChapterRequested(val delta: Int) : AudioControllerEvent
    data class PlaybackError(val message: String) : AudioControllerEvent
    data object PreviewCompleted : AudioControllerEvent
}

interface AudioPlayerController {
    val runtimeState: StateFlow<AudioPlaybackRuntimeState>
    val events: SharedFlow<AudioControllerEvent>

    fun loadAndPlayChapter(
        storyId: String,
        storyTitle: String,
        chapterTitle: String,
        sceneIndex: Int,
        totalScenes: Int,
        narratorVoiceName: String,
        @DrawableRes coverResId: Int,
        filePath: String,
        startPositionMs: Long,
        playbackSpeed: Float,
        volume: Float,
        autoPlay: Boolean
    )

    fun playPreview(filePath: String, voiceId: String, voiceDisplayName: String)
    fun stopPreview()
    fun play()
    fun pause()
    fun seekTo(positionMs: Long)
    fun seekRelative(deltaMs: Long)
    fun setSpeed(speed: Float)
    fun setVolume(volume: Float)
    fun stop()
}

object StoryAudioSessionBus {
    private val _runtimeState = MutableStateFlow(AudioPlaybackRuntimeState())
    val runtimeState: StateFlow<AudioPlaybackRuntimeState> = _runtimeState.asStateFlow()

    private val _events = MutableSharedFlow<AudioControllerEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<AudioControllerEvent> = _events.asSharedFlow()

    fun updateState(transform: (AudioPlaybackRuntimeState) -> AudioPlaybackRuntimeState) {
        _runtimeState.value = transform(_runtimeState.value)
    }

    fun emitEvent(event: AudioControllerEvent) {
        _events.tryEmit(event)
    }
}

class AndroidAudioPlayerController(
    context: Context
) : AudioPlayerController {

    private val appContext = context.applicationContext

    override val runtimeState: StateFlow<AudioPlaybackRuntimeState> = StoryAudioSessionBus.runtimeState
    override val events: SharedFlow<AudioControllerEvent> = StoryAudioSessionBus.events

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
        val intent = Intent(appContext, StoryNarrationService::class.java).apply {
            action = StoryNarrationService.ACTION_LOAD_CHAPTER
            putExtra(StoryNarrationService.EXTRA_STORY_ID, storyId)
            putExtra(StoryNarrationService.EXTRA_STORY_TITLE, storyTitle)
            putExtra(StoryNarrationService.EXTRA_CHAPTER_TITLE, chapterTitle)
            putExtra(StoryNarrationService.EXTRA_SCENE_INDEX, sceneIndex)
            putExtra(StoryNarrationService.EXTRA_TOTAL_SCENES, totalScenes)
            putExtra(StoryNarrationService.EXTRA_VOICE_NAME, narratorVoiceName)
            putExtra(StoryNarrationService.EXTRA_COVER_RES, coverResId)
            putExtra(StoryNarrationService.EXTRA_FILE_PATH, filePath)
            putExtra(StoryNarrationService.EXTRA_START_POS_MS, startPositionMs)
            putExtra(StoryNarrationService.EXTRA_SPEED, playbackSpeed)
            putExtra(StoryNarrationService.EXTRA_VOLUME, volume)
            putExtra(StoryNarrationService.EXTRA_AUTO_PLAY, autoPlay)
        }
        if (autoPlay) {
            ContextCompat.startForegroundService(appContext, intent)
        } else {
            appContext.startService(intent)
        }
    }

    override fun playPreview(filePath: String, voiceId: String, voiceDisplayName: String) {
        val intent = Intent(appContext, StoryNarrationService::class.java).apply {
            action = StoryNarrationService.ACTION_PLAY_PREVIEW
            putExtra(StoryNarrationService.EXTRA_FILE_PATH, filePath)
            putExtra(StoryNarrationService.EXTRA_VOICE_ID, voiceId)
            putExtra(StoryNarrationService.EXTRA_VOICE_NAME, voiceDisplayName)
        }
        appContext.startService(intent)
    }

    override fun stopPreview() {
        val intent = Intent(appContext, StoryNarrationService::class.java).apply {
            action = StoryNarrationService.ACTION_STOP_PREVIEW
        }
        appContext.startService(intent)
    }

    override fun play() {
        val intent = Intent(appContext, StoryNarrationService::class.java).apply {
            action = StoryNarrationService.ACTION_PLAY
        }
        ContextCompat.startForegroundService(appContext, intent)
    }

    override fun pause() {
        val intent = Intent(appContext, StoryNarrationService::class.java).apply {
            action = StoryNarrationService.ACTION_PAUSE
        }
        appContext.startService(intent)
    }

    override fun seekTo(positionMs: Long) {
        val intent = Intent(appContext, StoryNarrationService::class.java).apply {
            action = StoryNarrationService.ACTION_SEEK_TO
            putExtra(StoryNarrationService.EXTRA_SEEK_POS_MS, positionMs.coerceAtLeast(0L))
        }
        appContext.startService(intent)
    }

    override fun seekRelative(deltaMs: Long) {
        val intent = Intent(appContext, StoryNarrationService::class.java).apply {
            action = StoryNarrationService.ACTION_SEEK_RELATIVE
            putExtra(StoryNarrationService.EXTRA_SEEK_DELTA_MS, deltaMs)
        }
        appContext.startService(intent)
    }

    override fun setSpeed(speed: Float) {
        val intent = Intent(appContext, StoryNarrationService::class.java).apply {
            action = StoryNarrationService.ACTION_SET_SPEED
            putExtra(StoryNarrationService.EXTRA_SPEED, speed)
        }
        appContext.startService(intent)
    }

    override fun setVolume(volume: Float) {
        val intent = Intent(appContext, StoryNarrationService::class.java).apply {
            action = StoryNarrationService.ACTION_SET_VOLUME
            putExtra(StoryNarrationService.EXTRA_VOLUME, volume.coerceIn(0f, 1f))
        }
        appContext.startService(intent)
    }

    override fun stop() {
        val intent = Intent(appContext, StoryNarrationService::class.java).apply {
            action = StoryNarrationService.ACTION_STOP
        }
        appContext.startService(intent)
    }
}
