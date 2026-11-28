package com.example.model

import androidx.annotation.DrawableRes
import com.example.R

enum class StoryCategory(val displayName: String) {
    HORROR_MYSTERY("Horror & Mystery"),
    FANTASY_ADVENTURE("Fantasy & Adventure"),
    INSPIRATIONAL("Inspirational"),
    ROMANCE_DRAMA("Romance & Drama"),
    COMEDY("Comedy");

    companion object {
        fun fromRaw(raw: String?): StoryCategory =
            entries.firstOrNull { it.name == raw } ?: FANTASY_ADVENTURE
    }
}

enum class StoryLength(val label: String, val durationHint: String, val targetMinutes: Int, val targetScenes: Int) {
    SHORT("Short", "~3 min", 3, 2),
    MEDIUM("Medium", "~7 min", 7, 3),
    EPIC("Epic", "~15 min", 15, 5);

    companion object {
        fun fromRaw(raw: String?): StoryLength =
            entries.firstOrNull { it.name == raw } ?: MEDIUM
    }
}

enum class StoryMood(val displayName: String) {
    CINEMATIC("Cinematic"),
    SUSPENSEFUL("Suspenseful"),
    WHIMSICAL("Whimsical"),
    HEARTWARMING("Heartwarming"),
    MELANCHOLIC("Melancholic"),
    LIGHTHEARTED("Lighthearted");

    companion object {
        fun fromRaw(raw: String?): StoryMood =
            entries.firstOrNull { it.name == raw } ?: CINEMATIC
    }
}

enum class StoryLanguage(val displayName: String, val nativeLabel: String) {
    ENGLISH("English", "English"),
    HINDI("Hindi", "हिन्दी"),
    SPANISH("Spanish", "Español"),
    FRENCH("French", "Français"),
    JAPANESE("Japanese", "日本語"),
    ARABIC("Arabic", "العربية");

    companion object {
        fun fromRaw(raw: String?): StoryLanguage =
            entries.firstOrNull { it.name == raw } ?: ENGLISH
    }
}

data class StoryScene(
    val sceneNumber: Int,
    val title: String,
    val durationSeconds: Int,
    val narrativeText: String
)

data class CloudAudioRef(
    val sceneIndex: Int,
    val voiceId: String,
    val storagePath: String,
    val downloadUrl: String = "",
    val durationMs: Long = 0L
)

data class CloudVisualMediaRef(
    val sceneIndex: Int,
    val imageStoragePath: String = "",
    val imageDownloadUrl: String = "",
    val videoStoragePath: String = "",
    val videoDownloadUrl: String = ""
)

data class Story(
    val id: String,
    val title: String,
    val subtitle: String,
    val description: String,
    val category: StoryCategory,
    val mood: StoryMood,
    val language: StoryLanguage,
    val narrator: String,
    val durationMinutes: Int,
    @DrawableRes val coverRes: Int,
    val scenes: List<StoryScene>,
    val introduction: String = "",
    val plotSummary: String = "",
    val ending: String = "",
    val createdAtMillis: Long = 0L,
    val lengthLabel: StoryLength = StoryLength.MEDIUM,
    val topic: String = "",
    val isFeatured: Boolean = false,
    val isTrending: Boolean = false,
    val isCreatedByUser: Boolean = false,
    val isAiGenerated: Boolean = false,
    val mainCharacter: String = "",
    val listeningProgress: Float = 0f,
    val lastSceneIndex: Int = 0,
    val cloudAudioRefs: Map<Int, CloudAudioRef> = emptyMap(),
    val cloudMediaRefs: Map<Int, CloudVisualMediaRef> = emptyMap()
) {
    fun allCloudStoragePaths(): List<String> = buildList {
        cloudAudioRefs.values.forEach { if (it.storagePath.isNotBlank()) add(it.storagePath) }
        cloudMediaRefs.values.forEach {
            if (it.imageStoragePath.isNotBlank()) add(it.imageStoragePath)
            if (it.videoStoragePath.isNotBlank()) add(it.videoStoragePath)
        }
    }.distinct()

    fun fullFormattedText(): String {
        val sb = StringBuilder()
        sb.appendLine(title)
        sb.appendLine("${category.displayName} • ${mood.displayName} • ${language.displayName}")
        sb.appendLine()
        if (introduction.isNotBlank()) {
            sb.appendLine("Introduction")
            sb.appendLine(introduction)
            sb.appendLine()
        }
        if (plotSummary.isNotBlank()) {
            sb.appendLine("Plot Overview")
            sb.appendLine(plotSummary)
            sb.appendLine()
        }
        scenes.forEach { scene ->
            sb.appendLine("Chapter ${scene.sceneNumber}: ${scene.title}")
            sb.appendLine(scene.narrativeText)
            sb.appendLine()
        }
        if (ending.isNotBlank()) {
            sb.appendLine("Ending")
            sb.appendLine(ending)
        }
        return sb.toString().trim()
    }
}

fun coverDrawableForCategory(category: StoryCategory): Int = when (category) {
    StoryCategory.HORROR_MYSTERY -> R.drawable.img_cover_horror
    StoryCategory.FANTASY_ADVENTURE -> R.drawable.img_cover_fantasy
    StoryCategory.ROMANCE_DRAMA -> R.drawable.img_cover_romance
    StoryCategory.INSPIRATIONAL -> R.drawable.img_hero_featured
    StoryCategory.COMEDY -> R.drawable.img_cover_romance
}

data class StoryGenerationRequest(
    val topic: String,
    val category: StoryCategory,
    val language: StoryLanguage,
    val length: StoryLength,
    val mainCharacter: String,
    val mood: StoryMood
)

data class GeneratedStoryContent(
    val title: String,
    val introduction: String,
    val plotSummary: String,
    val scenes: List<StoryScene>,
    val ending: String
)

data class StoryCreatorFormState(
    val topic: String = "",
    val selectedCategory: StoryCategory = StoryCategory.FANTASY_ADVENTURE,
    val selectedLanguage: StoryLanguage = StoryLanguage.ENGLISH,
    val selectedLength: StoryLength = StoryLength.MEDIUM,
    val mainCharacter: String = "",
    val selectedMood: StoryMood = StoryMood.CINEMATIC,
    val topicError: String? = null,
    val isGenerating: Boolean = false,
    val generationError: String? = null,
    val generatedStory: Story? = null,
    val statusMessage: String? = null
)

data class PlaybackResumeEntry(
    val storyId: String,
    val sceneIndex: Int,
    val positionMs: Long,
    val durationMs: Long
) {
    fun encode(): String = "$storyId|$sceneIndex|$positionMs|$durationMs"

    val progressFraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    companion object {
        fun decode(raw: String): PlaybackResumeEntry? {
            val parts = raw.split('|')
            if (parts.size < 4) return null
            val storyId = parts[0].takeIf { it.isNotBlank() } ?: return null
            val sceneIndex = parts[1].toIntOrNull()?.coerceAtLeast(0) ?: return null
            val positionMs = parts[2].toLongOrNull()?.coerceAtLeast(0L) ?: return null
            val durationMs = parts[3].toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            return PlaybackResumeEntry(
                storyId = storyId,
                sceneIndex = sceneIndex,
                positionMs = positionMs,
                durationMs = durationMs
            )
        }
    }
}

data class UserProfileState(
    val uid: String = "",
    val storytellerName: String = "Storyteller",
    val memberTier: String = "AI Story Studio",
    val email: String = "",
    val profileImageUrl: String = "",
    val profileStoragePath: String = "",
    val authProvider: String = "Google Sign-In",
    val accountCreatedAtMillis: Long = 0L,
    val lastSyncedAtMillis: Long = 0L,
    val preferredLanguage: StoryLanguage = StoryLanguage.ENGLISH,
    val preferredVoiceId: String = "Sulafat",
    val autoPlayNextScene: Boolean = true,
    val highQualityAudio: Boolean = true,
    val ambientSoundscape: Boolean = true,
    val cinemaLockMode: Boolean = false
)

sealed interface CloudSyncStatus {
    data object Idle : CloudSyncStatus
    data object Syncing : CloudSyncStatus
    data class Synced(val timestampMillis: Long) : CloudSyncStatus
    data class Error(val message: String) : CloudSyncStatus
}

data class StoryPlayerState(
    val activeStory: Story? = null,
    val currentSceneIndex: Int = 0,
    val elapsedSecondsInScene: Int = 0,
    val elapsedMsInScene: Long = 0L,
    val totalDurationMsInScene: Long = 0L,
    val isPlaying: Boolean = false,
    val isLoadingAudio: Boolean = false,
    val audioStatusText: String? = null,
    val audioError: String? = null,
    val selectedVoiceId: String = "Sulafat",
    val previewingVoiceId: String? = null,
    val previewError: String? = null,
    val playbackSpeed: Float = 1.0f,
    val volume: Float = 1.0f,
    val showStoryText: Boolean = true,
    val isFullScreen: Boolean = false
) {
    val currentScene: StoryScene?
        get() = activeStory?.scenes?.getOrNull(currentSceneIndex)

    val effectiveDurationMs: Long
        get() = if (totalDurationMsInScene > 0L) {
            totalDurationMsInScene
        } else {
            ((currentScene?.durationSeconds ?: 180) * 1000L).coerceAtLeast(1000L)
        }

    val remainingMsInScene: Long
        get() = (effectiveDurationMs - elapsedMsInScene).coerceAtLeast(0L)
}

enum class LibraryFilter(val label: String) {
    ALL("All"),
    CREATED("My Stories"),
    SAVED("Saved"),
    FAVORITES("Favorites"),
    RECENT("Recently Played"),
    CONTINUE_LISTENING("Continue Listening")
}
