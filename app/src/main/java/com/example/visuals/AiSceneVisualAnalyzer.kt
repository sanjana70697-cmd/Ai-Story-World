package com.example.visuals

import android.util.Log
import com.example.model.Story
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.HarmBlockThreshold
import com.google.firebase.ai.type.HarmCategory
import com.google.firebase.ai.type.SafetySetting
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.example.visuals.SimpleJson.optObject
import com.example.visuals.SimpleJson.optObjectList
import com.example.visuals.SimpleJson.optString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

interface AiSceneVisualAnalyzer {
    suspend fun analyzeStoryVisuals(story: Story): StoryVisualPlan
}

class GeminiSceneVisualAnalyzer : AiSceneVisualAnalyzer {

    private val visualPlanSchema = Schema.obj(
        properties = mapOf(
            "characterSheet" to Schema.obj(
                properties = mapOf(
                    "characterName" to Schema.string(description = "Name or role of the protagonist."),
                    "physicalAppearance" to Schema.string(
                        description = "Exact, repeatable visual traits (age range, face, hair style/color, eye expression, build) kept identical across all scenes."
                    ),
                    "wardrobeAndProps" to Schema.string(
                        description = "Signature clothing, colors, and recurring items carried across scenes."
                    ),
                    "artStyle" to Schema.string(
                        description = "Unified cinematic illustration style tailored to the story mood and category."
                    ),
                    "colorPalette" to Schema.string(
                        description = "Dominant color palette and atmospheric lighting direction."
                    )
                )
            ),
            "scenes" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "sceneNumber" to Schema.integer(description = "Matching 1-based chapter/scene number."),
                        "title" to Schema.string(description = "Short visual scene title."),
                        "visualSummary" to Schema.string(description = "1-2 sentence visual description for the user gallery."),
                        "environmentDetails" to Schema.string(description = "Architecture, weather, landscape, and props in the setting."),
                        "imagePrompt" to Schema.string(
                            description = "Detailed English text-to-image prompt incorporating the exact character appearance, action, framing, lighting, and setting. PG all-ages safe, no overlaid text."
                        ),
                        "cameraMotionPrompt" to Schema.string(
                            description = "Concise image-to-video motion prompt describing subtle camera movement and ambient scene motion for a 5-second animated clip."
                        )
                    )
                ),
                description = "One cohesive visual scene prompt per story chapter."
            )
        )
    )

    private val model by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = visualPlanSchema
                temperature = 0.55f
            },
            safetySettings = listOf(
                SafetySetting(HarmCategory.HARASSMENT, HarmBlockThreshold.LOW_AND_ABOVE),
                SafetySetting(HarmCategory.HATE_SPEECH, HarmBlockThreshold.LOW_AND_ABOVE),
                SafetySetting(HarmCategory.SEXUALLY_EXPLICIT, HarmBlockThreshold.LOW_AND_ABOVE),
                SafetySetting(HarmCategory.DANGEROUS_CONTENT, HarmBlockThreshold.LOW_AND_ABOVE)
            ),
            systemInstruction = content {
                text(
                    "You are a film director and visual development artist for AI Story World, an all-ages family storytelling platform. " +
                        "Convert each story chapter into a cohesive cinematic illustration prompt and subtle 5-second motion prompt while keeping the " +
                        "main character's appearance, wardrobe, and art style strictly consistent across every scene. " +
                        "Enforce strict all-ages safety: never include nudity, sexual themes, graphic violence, gore, self-harm, or disturbing imagery. " +
                        "Never ask the image model to render overlaid text, watermarks, or captions inside the artwork."
                )
            }
        )
    }

    override suspend fun analyzeStoryVisuals(story: Story): StoryVisualPlan {
        val orderedScenes = story.scenes.sortedBy { it.sceneNumber }
        if (orderedScenes.isEmpty()) {
            throw IllegalArgumentException("Story has no chapters to visualize.")
        }

        val contentHash = StoryVisualPlan.computeStoryContentHash(story)
        val prompt = buildString {
            appendLine("Analyze this story into ${orderedScenes.size} sequential visual scene plans matching the chapters below.")
            appendLine("Story Title: ${story.title}")
            appendLine("Category: ${story.category.displayName} | Mood: ${story.mood.displayName}")
            if (story.mainCharacter.isNotBlank()) {
                appendLine("Main Character Name: ${story.mainCharacter}")
            }
            if (story.introduction.isNotBlank()) {
                appendLine("Introduction: ${story.introduction}")
            }
            orderedScenes.forEach { scene ->
                appendLine("Chapter ${scene.sceneNumber} (${scene.title}): ${scene.narrativeText}")
            }
            if (story.ending.isNotBlank()) {
                appendLine("Ending: ${story.ending}")
            }
            appendLine()
            appendLine("Requirements:")
            appendLine("- Create 1 Character Visual Sheet with exact hair, face, outfit, and props so all scenes depict the same character.")
            appendLine("- Output exactly ${orderedScenes.size} entries in 'scenes', one for each Chapter 1..${orderedScenes.size}.")
            appendLine("- Write all imagePrompt and cameraMotionPrompt values in clear descriptive English regardless of story language.")
        }

        try {
            val response = withTimeout(60_000L) {
                model.generateContent(prompt)
            }
            val rawJson = response.text?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Scene analyzer returned an empty response.")

            return parseVisualPlanJson(story, contentHash, rawJson)
        } catch (e: TimeoutCancellationException) {
            runCatching { Log.e(TAG, "Visual scene analysis timed out", e) }
            throw IllegalStateException("Scene breakdown timed out. Check your connection and try again.", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            runCatching { Log.e(TAG, "Visual scene analysis failed", e) }
            val msg = e.localizedMessage.orEmpty()
            val friendly = when {
                msg.contains("Unable to resolve host", ignoreCase = true) ||
                    msg.contains("network", ignoreCase = true) ||
                    msg.contains("UNAVAILABLE", ignoreCase = true) ->
                    "Network unavailable. Connect to the internet to analyze story scenes."
                msg.contains("safety", ignoreCase = true) ||
                    msg.contains("blocked", ignoreCase = true) ->
                    "Scene prompts were blocked by all-ages safety guidelines."
                else -> e.localizedMessage ?: "Could not analyze story scenes."
            }
            throw IllegalStateException(friendly, e)
        }
    }

    private fun parseVisualPlanJson(
        story: Story,
        contentHash: String,
        rawJson: String
    ): StoryVisualPlan {
        val json = SimpleJson.parseObject(rawJson)
            ?: throw IllegalStateException("Scene analyzer returned malformed JSON.")
        val charObj = json.optObject("characterSheet")
        val sheet = CharacterVisualSheet(
            characterName = charObj?.optString("characterName")?.trim().orEmpty()
                .ifEmpty { story.mainCharacter.ifBlank { "Protagonist" } },
            physicalAppearance = charObj?.optString("physicalAppearance")?.trim().orEmpty()
                .ifEmpty { "Expressive traveler with consistent facial features and warm eyes" },
            wardrobeAndProps = charObj?.optString("wardrobeAndProps")?.trim().orEmpty()
                .ifEmpty { "Distinctive period coat, leather satchel, and glowing brass lantern" },
            artStyle = charObj?.optString("artStyle")?.trim().orEmpty()
                .ifEmpty { "Cinematic painterly fantasy concept art, ultra-detailed, 16:9 widescreen film still" },
            colorPalette = charObj?.optString("colorPalette")?.trim().orEmpty()
                .ifEmpty { "Obsidian twilight blues, rich charcoal shadows, and warm metallic amber highlights" }
        )

        val orderedScenes = story.scenes.sortedBy { it.sceneNumber }
        val scenesArr = json.optObjectList("scenes")
        val parsedSpecs = mutableListOf<VisualSceneSpec>()

        orderedScenes.forEachIndexed { idx, storyScene ->
            val obj = scenesArr.getOrNull(idx)
            val title = obj?.optString("title")?.trim().orEmpty().ifEmpty { storyScene.title }
            val summary = obj?.optString("visualSummary")?.trim().orEmpty()
                .ifEmpty { storyScene.narrativeText.take(160) }
            val env = obj?.optString("environmentDetails")?.trim().orEmpty()
                .ifEmpty { "${story.category.displayName} setting matching ${story.mood.displayName} atmosphere" }
            val imagePrompt = obj?.optString("imagePrompt")?.trim().orEmpty()
                .ifEmpty {
                    "Cinematic 16:9 illustration of ${sheet.characterName}, ${sheet.physicalAppearance}, wearing ${sheet.wardrobeAndProps}, " +
                        "in $env during '${storyScene.title}'. ${sheet.artStyle}. ${sheet.colorPalette}."
                }
            val motionPrompt = obj?.optString("cameraMotionPrompt")?.trim().orEmpty()
                .ifEmpty {
                    "Slow cinematic dolly push-in, gentle drifting mist and flickering warm ambient light, natural character breathing motion."
                }
            parsedSpecs.add(
                VisualSceneSpec(
                    sceneNumber = storyScene.sceneNumber,
                    title = title,
                    visualSummary = summary,
                    environmentDetails = env,
                    imagePrompt = imagePrompt,
                    cameraMotionPrompt = motionPrompt
                )
            )
        }

        return StoryVisualPlan(
            storyId = story.id,
            contentHash = contentHash,
            characterSheet = sheet,
            sceneSpecs = parsedSpecs
        )
    }

    private companion object {
        const val TAG = "GeminiSceneAnalyzer"
    }
}
