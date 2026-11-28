package com.example.data

import com.example.audio.VoiceCatalog
import com.example.model.CloudAudioRef
import com.example.model.CloudVisualMediaRef
import com.example.model.PlaybackResumeEntry
import com.example.model.Story
import com.example.model.StoryCategory
import com.example.model.StoryLanguage
import com.example.model.StoryLength
import com.example.model.StoryMood
import com.example.model.StoryScene
import com.example.model.UserProfileState
import com.example.model.coverDrawableForCategory
import com.example.visuals.SimpleJson
import com.example.visuals.SimpleJson.optBoolean
import com.example.visuals.SimpleJson.optInt
import com.example.visuals.SimpleJson.optLong
import com.example.visuals.SimpleJson.optObject
import com.example.visuals.SimpleJson.optObjectList
import com.example.visuals.SimpleJson.optString
import com.example.visuals.SimpleJson.optStringList

data class StoryBackupBundle(
    val schemaVersion: Int,
    val exportedAtMillis: Long,
    val sourceUserId: String,
    val preferences: CloudPreferencesRecord,
    val stories: List<CloudStoryRecord>
)

/**
 * Pure-Kotlin JSON Backup & Recovery serializer/validator compatible with both Android runtime
 * and JVM unit tests. Strictly validates imported payloads before restoring to Firestore.
 */
object StoryBackupManager {
    const val CURRENT_SCHEMA_VERSION = 1
    const val BACKUP_FORMAT_TAG = "AI_STORY_WORLD_BACKUP_V1"
    const val MAX_BACKUP_JSON_BYTES = 2 * 1024 * 1024 // 2 MB guard
    const val MAX_STORIES_IN_BACKUP = 100

    fun exportToJson(
        userId: String,
        profile: UserProfileState,
        savedSampleIds: Set<String>,
        favoriteSampleIds: Set<String>,
        recentStoryIds: List<String>,
        resumeHistory: Map<String, PlaybackResumeEntry>,
        userStories: List<Story>,
        savedStoryIds: Set<String>,
        favoriteStoryIds: Set<String>,
        exportedAtMillis: Long = System.currentTimeMillis()
    ): String {
        val prefsPayload = linkedMapOf<String, Any?>(
            "storytellerName" to profile.storytellerName.trim().take(60).ifEmpty { "Storyteller" },
            "preferredLanguage" to profile.preferredLanguage.name,
            "preferredVoiceId" to VoiceCatalog.findVoice(profile.preferredVoiceId).id,
            "autoPlayNextScene" to profile.autoPlayNextScene,
            "highQualityAudio" to profile.highQualityAudio,
            "ambientSoundscape" to profile.ambientSoundscape,
            "cinemaLockMode" to profile.cinemaLockMode,
            "profileImageUrl" to profile.profileImageUrl.take(800),
            "profileStoragePath" to profile.profileStoragePath.take(256),
            "savedSampleIds" to savedSampleIds.take(50),
            "favoriteSampleIds" to favoriteSampleIds.take(50),
            "recentStoryIds" to recentStoryIds.take(50),
            "listeningHistory" to resumeHistory.values.take(50).map { it.encode() }
        )

        val storiesPayload = userStories
            .filter { it.isCreatedByUser && !it.id.startsWith("local_") }
            .take(MAX_STORIES_IN_BACKUP)
            .map { story ->
                val audioList = story.cloudAudioRefs.values.map { ref ->
                    linkedMapOf<String, Any?>(
                        "sceneIndex" to ref.sceneIndex,
                        "voiceId" to ref.voiceId,
                        "storagePath" to ref.storagePath,
                        "downloadUrl" to ref.downloadUrl,
                        "durationMs" to ref.durationMs
                    )
                }
                val mediaList = story.cloudMediaRefs.values.map { ref ->
                    linkedMapOf<String, Any?>(
                        "sceneIndex" to ref.sceneIndex,
                        "imageStoragePath" to ref.imageStoragePath,
                        "imageDownloadUrl" to ref.imageDownloadUrl,
                        "videoStoragePath" to ref.videoStoragePath,
                        "videoDownloadUrl" to ref.videoDownloadUrl
                    )
                }
                linkedMapOf<String, Any?>(
                    "id" to story.id,
                    "title" to story.title.take(180),
                    "introduction" to story.introduction.take(4000),
                    "plotSummary" to story.plotSummary.take(4000),
                    "ending" to story.ending.take(4000),
                    "category" to story.category.name,
                    "mood" to story.mood.name,
                    "language" to story.language.name,
                    "lengthLabel" to story.lengthLabel.name,
                    "mainCharacter" to story.mainCharacter.take(140),
                    "topic" to story.topic.take(600),
                    "durationMinutes" to story.durationMinutes.coerceIn(1, 60),
                    "createdAtMillis" to story.createdAtMillis,
                    "savedToLibrary" to (story.id in savedStoryIds),
                    "favorite" to (story.id in favoriteStoryIds),
                    "scenes" to story.scenes.take(12).map { scene ->
                        linkedMapOf<String, Any?>(
                            "sceneNumber" to scene.sceneNumber,
                            "title" to scene.title.take(160),
                            "durationSeconds" to scene.durationSeconds.coerceIn(10, 3600),
                            "narrativeText" to scene.narrativeText.take(8000)
                        )
                    },
                    "audioRefs" to audioList,
                    "mediaRefs" to mediaList
                )
            }

        val root = linkedMapOf<String, Any?>(
            "format" to BACKUP_FORMAT_TAG,
            "schemaVersion" to CURRENT_SCHEMA_VERSION,
            "exportedAtMillis" to exportedAtMillis,
            "userId" to userId,
            "preferences" to prefsPayload,
            "stories" to storiesPayload
        )
        return SimpleJson.encode(root)
    }

    fun parseAndValidate(rawJson: String): Result<StoryBackupBundle> {
        if (rawJson.isBlank()) {
            return Result.failure(IllegalArgumentException("Backup file is empty."))
        }
        if (rawJson.toByteArray(Charsets.UTF_8).size > MAX_BACKUP_JSON_BYTES) {
            return Result.failure(IllegalArgumentException("Backup file exceeds maximum allowed 2 MB size."))
        }

        val root = SimpleJson.parseObject(rawJson)
            ?: return Result.failure(IllegalArgumentException("Invalid JSON format in backup file."))

        val format = root.optString("format", "")
        val version = root.optInt("schemaVersion", 0)
        if (format != BACKUP_FORMAT_TAG || version !in 1..CURRENT_SCHEMA_VERSION) {
            return Result.failure(IllegalArgumentException("Unsupported AI Story World backup format."))
        }

        val prefsObj = root.optObject("preferences")
            ?: return Result.failure(IllegalArgumentException("Backup file is missing profile preferences."))

        val parsedResume = prefsObj.optStringList("listeningHistory")
            .take(50)
            .mapNotNull { PlaybackResumeEntry.decode(it) }
            .associateBy { it.storyId }

        val profile = UserProfileState(
            storytellerName = prefsObj.optString("storytellerName", "Storyteller").trim().take(60).ifEmpty { "Storyteller" },
            preferredLanguage = StoryLanguage.fromRaw(prefsObj.optString("preferredLanguage", "ENGLISH")),
            preferredVoiceId = VoiceCatalog.findVoice(prefsObj.optString("preferredVoiceId", VoiceCatalog.DEFAULT_VOICE_ID)).id,
            autoPlayNextScene = prefsObj.optBoolean("autoPlayNextScene", true),
            highQualityAudio = prefsObj.optBoolean("highQualityAudio", true),
            ambientSoundscape = prefsObj.optBoolean("ambientSoundscape", true),
            cinemaLockMode = prefsObj.optBoolean("cinemaLockMode", false),
            profileImageUrl = prefsObj.optString("profileImageUrl", "").take(800),
            profileStoragePath = prefsObj.optString("profileStoragePath", "").take(256)
        )

        val preferencesRecord = CloudPreferencesRecord(
            profile = profile,
            savedSampleIds = prefsObj.optStringList("savedSampleIds").take(50).toSet(),
            favoriteSampleIds = prefsObj.optStringList("favoriteSampleIds").take(50).toSet(),
            recentStoryIds = prefsObj.optStringList("recentStoryIds").take(50),
            listeningHistory = parsedResume
        )

        val storyObjs = root.optObjectList("stories").take(MAX_STORIES_IN_BACKUP)
        val restoredStories = storyObjs.mapIndexedNotNull { idx, obj ->
            val rawId = obj.optString("id", "").replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(120)
            val safeId = rawId.ifBlank { "restored_${System.currentTimeMillis()}_$idx" }
            val title = obj.optString("title", "").trim().take(180)
            if (title.isEmpty()) return@mapIndexedNotNull null

            val sceneObjs = obj.optObjectList("scenes").take(12)
            val scenes = sceneObjs.mapIndexed { sIdx, sObj ->
                StoryScene(
                    sceneNumber = sObj.optInt("sceneNumber", sIdx + 1).coerceAtLeast(1),
                    title = sObj.optString("title", "Chapter ${sIdx + 1}").trim().take(160).ifEmpty { "Chapter ${sIdx + 1}" },
                    durationSeconds = sObj.optInt("durationSeconds", 150).coerceIn(10, 3600),
                    narrativeText = sObj.optString("narrativeText", "").trim().take(8000)
                )
            }.ifEmpty {
                listOf(
                    StoryScene(
                        sceneNumber = 1,
                        title = "Chapter 1",
                        durationSeconds = 180,
                        narrativeText = obj.optString("introduction", title).take(8000)
                    )
                )
            }

            val category = StoryCategory.fromRaw(obj.optString("category", "FANTASY_ADVENTURE"))
            val language = StoryLanguage.fromRaw(obj.optString("language", "ENGLISH"))
            val mood = StoryMood.fromRaw(obj.optString("mood", "CINEMATIC"))
            val length = StoryLength.fromRaw(obj.optString("lengthLabel", "MEDIUM"))
            val intro = obj.optString("introduction", "").trim().take(4000).ifEmpty { scenes.first().narrativeText.take(400) }
            val plot = obj.optString("plotSummary", "").trim().take(4000).ifEmpty { intro }
            val ending = obj.optString("ending", "").trim().take(4000).ifEmpty { scenes.last().narrativeText.take(400) }

            val audioRefs = obj.optObjectList("audioRefs").mapNotNull { aObj ->
                val sIdx = aObj.optInt("sceneIndex", -1)
                val path = aObj.optString("storagePath", "")
                if (sIdx < 0 || path.isBlank()) null
                else sIdx to CloudAudioRef(
                    sceneIndex = sIdx,
                    voiceId = VoiceCatalog.findVoice(aObj.optString("voiceId", VoiceCatalog.DEFAULT_VOICE_ID)).id,
                    storagePath = path.take(256),
                    downloadUrl = aObj.optString("downloadUrl", "").take(800),
                    durationMs = aObj.optLong("durationMs", 0L).coerceAtLeast(0L)
                )
            }.toMap()

            val mediaRefs = obj.optObjectList("mediaRefs").mapNotNull { mObj ->
                val sIdx = mObj.optInt("sceneIndex", -1)
                if (sIdx < 0) null
                else sIdx to CloudVisualMediaRef(
                    sceneIndex = sIdx,
                    imageStoragePath = mObj.optString("imageStoragePath", "").take(256),
                    imageDownloadUrl = mObj.optString("imageDownloadUrl", "").take(800),
                    videoStoragePath = mObj.optString("videoStoragePath", "").take(256),
                    videoDownloadUrl = mObj.optString("videoDownloadUrl", "").take(800)
                )
            }.toMap()

            val story = Story(
                id = safeId,
                title = title,
                subtitle = "AI Original • ${language.displayName}",
                description = plot,
                category = category,
                mood = mood,
                language = language,
                narrator = "AI Story Studio",
                durationMinutes = obj.optInt("durationMinutes", length.targetMinutes).coerceIn(1, 60),
                coverRes = coverDrawableForCategory(category),
                scenes = scenes,
                introduction = intro,
                plotSummary = plot,
                ending = ending,
                createdAtMillis = obj.optLong("createdAtMillis", System.currentTimeMillis()),
                lengthLabel = length,
                topic = obj.optString("topic", title).trim().take(600).ifEmpty { title },
                isCreatedByUser = true,
                isAiGenerated = true,
                mainCharacter = obj.optString("mainCharacter", "").trim().take(140),
                cloudAudioRefs = audioRefs,
                cloudMediaRefs = mediaRefs
            )

            CloudStoryRecord(
                story = story,
                savedToLibrary = obj.optBoolean("savedToLibrary", true),
                favorite = obj.optBoolean("favorite", false)
            )
        }

        return Result.success(
            StoryBackupBundle(
                schemaVersion = version,
                exportedAtMillis = root.optLong("exportedAtMillis", 0L),
                sourceUserId = root.optString("userId", ""),
                preferences = preferencesRecord,
                stories = restoredStories
            )
        )
    }
}
