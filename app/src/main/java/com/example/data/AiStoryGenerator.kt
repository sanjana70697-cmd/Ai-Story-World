package com.example.data

import android.util.Log
import com.example.model.GeneratedStoryContent
import com.example.model.StoryGenerationRequest
import com.example.model.StoryLanguage
import com.example.model.StoryScene
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.HarmBlockThreshold
import com.google.firebase.ai.type.HarmCategory
import com.google.firebase.ai.type.SafetySetting
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

interface AiStoryGenerator {
    suspend fun generateStory(request: StoryGenerationRequest): GeneratedStoryContent
}

class GeminiAiStoryGenerator : AiStoryGenerator {

    private val storySchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "An evocative, attractive story title in the target language."),
            "introduction" to Schema.string(description = "A vivid opening introduction establishing the world and main character."),
            "plotSummary" to Schema.string(description = "A concise 2-3 sentence overview of the story arc."),
            "scenes" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "sceneNumber" to Schema.integer(description = "1-based sequential chapter or scene number."),
                        "title" to Schema.string(description = "Chapter or scene title."),
                        "narrativeText" to Schema.string(description = "Rich, coherent narrative prose for this chapter/scene.")
                    )
                ),
                description = "Sequential chapters or scenes developing the plot with character continuity."
            ),
            "ending" to Schema.string(description = "A satisfying, meaningful ending resolving the story arc.")
        )
    )

    private val model by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = storySchema
                temperature = 0.85f
            },
            safetySettings = listOf(
                SafetySetting(HarmCategory.HARASSMENT, HarmBlockThreshold.LOW_AND_ABOVE),
                SafetySetting(HarmCategory.HATE_SPEECH, HarmBlockThreshold.LOW_AND_ABOVE),
                SafetySetting(HarmCategory.SEXUALLY_EXPLICIT, HarmBlockThreshold.LOW_AND_ABOVE),
                SafetySetting(HarmCategory.DANGEROUS_CONTENT, HarmBlockThreshold.LOW_AND_ABOVE)
            ),
            systemInstruction = content {
                text(
                    "You are an acclaimed literary storyteller for AI Story World, a platform for readers of all ages. " +
                        "Always craft original, coherent, emotionally engaging stories that maintain strict character continuity across scenes. " +
                        "Strictly keep all content age-appropriate, safe, respectful, and family-friendly: never generate sexually explicit, " +
                        "graphic violent, hateful, exploitative, self-harm, or harmful material. Even in Horror & Mystery, keep suspense atmospheric and PG-rated."
                )
            }
        )
    }

    override suspend fun generateStory(request: StoryGenerationRequest): GeneratedStoryContent {
        val characterLabel = request.mainCharacter.trim().ifEmpty { "a memorable original protagonist" }
        val languageInstruction = when (request.language) {
            StoryLanguage.HINDI -> "Write the ENTIRE story (title, introduction, plotSummary, scene titles, scene narrativeText, and ending) in natural, expressive Hindi using Devanagari script (हिन्दी)."
            StoryLanguage.ENGLISH -> "Write the entire story in rich, expressive English."
            else -> "Write the entire story naturally in ${request.language.displayName} (${request.language.nativeLabel})."
        }

        val prompt = buildString {
            appendLine("Create an original story with the following creative brief:")
            appendLine("- Topic / Premise: ${request.topic.trim()}")
            appendLine("- Category: ${request.category.displayName}")
            appendLine("- Main Character: $characterLabel")
            appendLine("- Mood / Tone: ${request.mood.displayName}")
            appendLine("- Target Length: ${request.length.label} (${request.length.durationHint}), divided into ${request.length.targetScenes} cohesive chapters/scenes")
            appendLine("- Language Requirement: $languageInstruction")
            appendLine()
            appendLine("Ensure the story contains:")
            appendLine("1. An attractive, memorable title.")
            appendLine("2. A captivating introduction.")
            appendLine("3. A well-developed plot summary.")
            appendLine("4. Exactly ${request.length.targetScenes} well-paced chapters/scenes with consistent characters and continuity.")
            appendLine("5. A meaningful, resonant ending.")
        }

        try {
            val response = withTimeout(60_000L) {
                model.generateContent(prompt)
            }
            val rawJson = response.text?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Gemini returned an empty response. Please try again.")

            return parseStoryJson(rawJson)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Story generation timed out", e)
            throw IllegalStateException("Story generation timed out. Check your connection and try again.", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Gemini story generation failed", e)
            val msg = e.localizedMessage.orEmpty()
            val friendly = when {
                msg.contains("Unable to resolve host", ignoreCase = true) ||
                    msg.contains("network", ignoreCase = true) ||
                    msg.contains("UNAVAILABLE", ignoreCase = true) ->
                    "Network unavailable. Please check your internet connection and try again."
                msg.contains("safety", ignoreCase = true) ||
                    msg.contains("blocked", ignoreCase = true) ->
                    "That prompt could not be generated under all-ages safety guidelines. Please adjust the topic and try again."
                else -> e.localizedMessage ?: "Failed to generate story. Please try again."
            }
            throw IllegalStateException(friendly, e)
        }
    }

    private fun parseStoryJson(rawJson: String): GeneratedStoryContent {
        val json = JSONObject(rawJson)
        val title = json.optString("title").trim().ifEmpty { "Untitled Story" }
        val introduction = json.optString("introduction").trim()
        val plotSummary = json.optString("plotSummary").trim()
        val ending = json.optString("ending").trim()

        val scenesArray = json.optJSONArray("scenes")
        val parsedScenes = mutableListOf<StoryScene>()
        if (scenesArray != null) {
            for (i in 0 until scenesArray.length()) {
                val obj = scenesArray.optJSONObject(i) ?: continue
                val num = obj.optInt("sceneNumber", i + 1).coerceAtLeast(1)
                val sceneTitle = obj.optString("title").trim().ifEmpty { "Chapter $num" }
                val text = obj.optString("narrativeText").trim()
                if (text.isNotEmpty()) {
                    val wordCount = text.split(Regex("\\s+")).size
                    val estSeconds = (wordCount / 2.2).toInt().coerceIn(60, 420)
                    parsedScenes.add(
                        StoryScene(
                            sceneNumber = num,
                            title = sceneTitle,
                            durationSeconds = estSeconds,
                            narrativeText = text
                        )
                    )
                }
            }
        }

        if (parsedScenes.isEmpty()) {
            throw IllegalStateException("The generated story had no readable chapters. Please regenerate.")
        }

        return GeneratedStoryContent(
            title = title,
            introduction = introduction.ifEmpty { parsedScenes.first().narrativeText.take(220) },
            plotSummary = plotSummary.ifEmpty { introduction.take(180) },
            scenes = parsedScenes,
            ending = ending.ifEmpty { parsedScenes.last().narrativeText }
        )
    }

    private companion object {
        const val TAG = "GeminiStoryGen"
    }
}
