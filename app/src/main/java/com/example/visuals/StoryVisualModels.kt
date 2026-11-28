package com.example.visuals

import com.example.model.Story
import com.example.visuals.SimpleJson.optInt
import com.example.visuals.SimpleJson.optObject
import com.example.visuals.SimpleJson.optObjectList
import com.example.visuals.SimpleJson.optString
import java.security.MessageDigest

data class CharacterVisualSheet(
    val characterName: String,
    val physicalAppearance: String,
    val wardrobeAndProps: String,
    val artStyle: String,
    val colorPalette: String
) {
    fun toPromptBlock(): String = buildString {
        appendLine("Character Identity ($characterName):")
        appendLine("- Physical Appearance: $physicalAppearance")
        appendLine("- Wardrobe & Signature Props: $wardrobeAndProps")
        appendLine("- Visual Art Direction: $artStyle")
        appendLine("- Color & Lighting Palette: $colorPalette")
    }.trim()
}

data class VisualSceneSpec(
    val sceneNumber: Int,
    val title: String,
    val visualSummary: String,
    val environmentDetails: String,
    val imagePrompt: String,
    val cameraMotionPrompt: String
)

data class StoryVisualPlan(
    val storyId: String,
    val contentHash: String,
    val characterSheet: CharacterVisualSheet,
    val sceneSpecs: List<VisualSceneSpec>
) {
    fun toJsonString(): String {
        val payload = linkedMapOf<String, Any?>(
            "storyId" to storyId,
            "contentHash" to contentHash,
            "characterSheet" to linkedMapOf(
                "characterName" to characterSheet.characterName,
                "physicalAppearance" to characterSheet.physicalAppearance,
                "wardrobeAndProps" to characterSheet.wardrobeAndProps,
                "artStyle" to characterSheet.artStyle,
                "colorPalette" to characterSheet.colorPalette
            ),
            "sceneSpecs" to sceneSpecs.map { spec ->
                linkedMapOf(
                    "sceneNumber" to spec.sceneNumber,
                    "title" to spec.title,
                    "visualSummary" to spec.visualSummary,
                    "environmentDetails" to spec.environmentDetails,
                    "imagePrompt" to spec.imagePrompt,
                    "cameraMotionPrompt" to spec.cameraMotionPrompt
                )
            }
        )
        return SimpleJson.encode(payload)
    }

    companion object {
        fun computeStoryContentHash(story: Story): String {
            val raw = buildString {
                append(story.id).append('|')
                append(story.title).append('|')
                append(story.category.name).append('|')
                append(story.mood.name).append('|')
                append(story.mainCharacter).append('|')
                append(story.introduction).append('|')
                story.scenes.sortedBy { it.sceneNumber }.forEach {
                    append(it.sceneNumber).append(':').append(it.title).append(':').append(it.narrativeText).append('|')
                }
                append(story.ending)
            }
            val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            return digest.take(8).joinToString("") { "%02x".format(it) }
        }

        fun fromJsonString(raw: String): StoryVisualPlan? {
            return runCatching {
                val root = SimpleJson.parseObject(raw) ?: return@runCatching null
                val storyId = root.optString("storyId").takeIf { it.isNotBlank() } ?: return@runCatching null
                val contentHash = root.optString("contentHash").takeIf { it.isNotBlank() } ?: return@runCatching null
                val charObj = root.optObject("characterSheet") ?: return@runCatching null
                val sheet = CharacterVisualSheet(
                    characterName = charObj.optString("characterName", "Protagonist"),
                    physicalAppearance = charObj.optString("physicalAppearance", ""),
                    wardrobeAndProps = charObj.optString("wardrobeAndProps", ""),
                    artStyle = charObj.optString("artStyle", "Cinematic painterly concept art"),
                    colorPalette = charObj.optString("colorPalette", "Deep obsidian shadows and warm amber gold")
                )
                val scenesArr = root.optObjectList("sceneSpecs")
                val specs = scenesArr.mapIndexed { i, item ->
                    VisualSceneSpec(
                        sceneNumber = item.optInt("sceneNumber", i + 1),
                        title = item.optString("title", "Scene ${i + 1}"),
                        visualSummary = item.optString("visualSummary", ""),
                        environmentDetails = item.optString("environmentDetails", ""),
                        imagePrompt = item.optString("imagePrompt", ""),
                        cameraMotionPrompt = item.optString(
                            "cameraMotionPrompt",
                            "Slow cinematic camera push-in with subtle atmospheric motion."
                        )
                    )
                }
                if (specs.isEmpty()) null else StoryVisualPlan(storyId, contentHash, sheet, specs)
            }.getOrNull()
        }
    }
}

data class SceneVisualMedia(
    val sceneNumber: Int,
    val sceneIndex: Int,
    val imagePath: String? = null,
    val imageFromCache: Boolean = false,
    val usedCharacterReference: Boolean = false,
    val videoPath: String? = null,
    val videoFromCache: Boolean = false,
    val isGeneratingImage: Boolean = false,
    val isGeneratingVideo: Boolean = false,
    val videoProgressText: String? = null,
    val imageError: String? = null,
    val videoError: String? = null
) {
    val hasImage: Boolean get() = !imagePath.isNullOrBlank()
    val hasVideo: Boolean get() = !videoPath.isNullOrBlank()
}

data class StoryVisualState(
    val storyId: String,
    val plan: StoryVisualPlan? = null,
    val isAnalyzingScenes: Boolean = false,
    val analysisError: String? = null,
    val sceneMediaByIndex: Map<Int, SceneVisualMedia> = emptyMap(),
    val isBatchGeneratingImages: Boolean = false,
    val batchProgressCurrent: Int = 0,
    val batchProgressTotal: Int = 0,
    val galleryStatusMessage: String? = null
)

object VisualMediaValidator {
    fun isValidPng(bytes: ByteArray): Boolean {
        if (bytes.size < 24) return false
        return bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte() &&
            bytes[4] == 0x0D.toByte() &&
            bytes[5] == 0x0A.toByte() &&
            bytes[6] == 0x1A.toByte() &&
            bytes[7] == 0x0A.toByte()
    }

    fun isValidJpeg(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        return bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()
    }

    /**
     * Checks ISO Base Media File Format ('ftyp' box at bytes 4..7) to ensure a downloaded file is
     * an authentic MP4/MOV video container rather than an empty or placeholder text/HTML payload.
     */
    fun isValidMp4Container(bytes: ByteArray): Boolean {
        if (bytes.size < 16) return false
        return bytes[4] == 'f'.code.toByte() &&
            bytes[5] == 't'.code.toByte() &&
            bytes[6] == 'y'.code.toByte() &&
            bytes[7] == 'p'.code.toByte()
    }
}
