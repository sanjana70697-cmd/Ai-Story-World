package com.example.audio

import android.util.Log
import com.example.model.StoryLanguage
import com.example.model.StoryMood
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.generationConfig
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

data class TtsSynthesisRequest(
    val text: String,
    val language: StoryLanguage,
    val voiceId: String,
    val mood: StoryMood,
    val isPreview: Boolean = false
)

data class SynthesizedAudioResult(
    val audioBytes: ByteArray,
    val mimeType: String
)

interface AiVoiceTtsGenerator {
    suspend fun synthesizeSpeech(request: TtsSynthesisRequest): SynthesizedAudioResult
}

class GeminiAiVoiceTtsGenerator : AiVoiceTtsGenerator {

    private val aiBackend by lazy {
        Firebase.ai(backend = GenerativeBackend.googleAI())
    }

    override suspend fun synthesizeSpeech(request: TtsSynthesisRequest): SynthesizedAudioResult {
        val cleanText = request.text.trim()
        if (cleanText.isEmpty()) {
            throw IllegalArgumentException("Chapter narration text cannot be empty.")
        }

        val languageCode = VoiceCatalog.languageCodeOrThrow(request.language)
        val voice = VoiceCatalog.findVoice(request.voiceId)
        val chunks = splitIntoTtsChunks(cleanText, maxCharsPerChunk = MAX_CHARS_PER_CHUNK, maxChunks = MAX_CHUNKS_PER_CHAPTER)

        val mergedPcm = ByteArrayOutputStream()
        var detectedMimeType = "audio/pcm"

        for ((index, chunkText) in chunks.withIndex()) {
            val prompt = buildStructuredTtsPrompt(
                transcript = chunkText,
                voice = voice,
                mood = request.mood,
                language = request.language,
                isPreview = request.isPreview
            )
            val chunkResult = synthesizeSingleChunkWithRetry(
                prompt = prompt,
                voiceId = voice.id,
                languageCode = languageCode,
                chunkIndex = index
            )
            if (index == 0) {
                detectedMimeType = chunkResult.mimeType
            }
            if (WavAudioWriter.isWavContainer(chunkResult.audioBytes) && chunkResult.audioBytes.size > 44) {
                mergedPcm.write(chunkResult.audioBytes, 44, chunkResult.audioBytes.size - 44)
                detectedMimeType = "audio/pcm"
            } else {
                mergedPcm.write(chunkResult.audioBytes)
            }
        }

        val finalBytes = mergedPcm.toByteArray()
        if (finalBytes.isEmpty()) {
            throw IllegalStateException("TTS provider returned empty audio output. Please try again.")
        }
        return SynthesizedAudioResult(audioBytes = finalBytes, mimeType = detectedMimeType)
    }

    @OptIn(PublicPreviewAPI::class)
    private suspend fun synthesizeSingleChunkWithRetry(
        prompt: String,
        voiceId: String,
        languageCode: String,
        chunkIndex: Int
    ): SynthesizedAudioResult {
        val config = generationConfig {
            responseModalities = listOf(ResponseModality.AUDIO)
            speechConfig = SpeechConfig(
                voice = Voice(voiceId),
                languageCode = languageCode
            )
        }
        val model = aiBackend.generativeModel(
            modelName = TTS_MODEL_NAME,
            generationConfig = config
        )

        var lastError: Exception? = null
        for (attempt in 1..MAX_RETRY_ATTEMPTS) {
            try {
                val response = withTimeout(60_000L) {
                    model.generateContent(prompt)
                }
                val audioParts = response.candidates
                    .firstOrNull()
                    ?.content
                    ?.parts
                    ?.filterIsInstance<InlineDataPart>()
                    .orEmpty()

                if (audioParts.isNotEmpty()) {
                    val out = ByteArrayOutputStream()
                    var mime = "audio/pcm"
                    audioParts.forEachIndexed { idx, part ->
                        if (idx == 0 && part.mimeType.isNotBlank()) mime = part.mimeType
                        out.write(part.inlineData)
                    }
                    val bytes = out.toByteArray()
                    if (bytes.isNotEmpty()) {
                        return SynthesizedAudioResult(audioBytes = bytes, mimeType = mime)
                    }
                }
                lastError = IllegalStateException("Narration audio was empty on attempt $attempt.")
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "TTS timed out on chunk $chunkIndex attempt $attempt", e)
                throw IllegalStateException("Voice generation timed out. Check your connection and retry.", e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "TTS error on chunk $chunkIndex attempt $attempt", e)
                lastError = e
                val msg = e.localizedMessage.orEmpty()
                if (msg.contains("Unable to resolve host", ignoreCase = true) ||
                    msg.contains("network", ignoreCase = true) ||
                    msg.contains("UNAVAILABLE", ignoreCase = true)
                ) {
                    throw IllegalStateException(
                        "Network unavailable. Connect to the internet to synthesize voice narration.",
                        e
                    )
                }
                if (msg.contains("safety", ignoreCase = true) ||
                    msg.contains("PROHIBITED_CONTENT", ignoreCase = true) ||
                    msg.contains("blocked", ignoreCase = true)
                ) {
                    throw IllegalStateException(
                        "Voice narration could not be synthesized due to content safety filters.",
                        e
                    )
                }
            }
            if (attempt < MAX_RETRY_ATTEMPTS) {
                delay(350L)
            }
        }

        val rootMsg = lastError?.localizedMessage.orEmpty()
        throw IllegalStateException(
            if (rootMsg.isNotBlank()) "Voice synthesis failed: $rootMsg"
            else "Voice synthesis failed. Please try again.",
            lastError
        )
    }

    companion object {
        private const val TAG = "GeminiVoiceTTS"
        const val TTS_MODEL_NAME = "gemini-3.1-flash-tts-preview"
        const val MAX_CHARS_PER_CHUNK = 2_200
        const val MAX_CHUNKS_PER_CHAPTER = 3
        private const val MAX_RETRY_ATTEMPTS = 2

        fun buildStructuredTtsPrompt(
            transcript: String,
            voice: NarratorVoice,
            mood: StoryMood,
            language: StoryLanguage,
            isPreview: Boolean
        ): String {
            val styleDirective = when (mood) {
                StoryMood.CINEMATIC -> "Speak with cinematic gravitas, measured phrasing, and vivid dramatic pauses."
                StoryMood.SUSPENSEFUL -> "Speak with low, atmospheric tension and deliberate suspenseful pacing."
                StoryMood.WHIMSICAL -> "Speak with warm curiosity, nimble cadence, and gentle wonder."
                StoryMood.HEARTWARMING -> "Speak tenderly with heartfelt warmth and comforting sincerity."
                StoryMood.MELANCHOLIC -> "Speak softly and reflectively with poignant emotional restraint."
                StoryMood.LIGHTHEARTED -> "Speak cheerfully with crisp comedic timing and bright energy."
            }
            val roleNote = if (isPreview) {
                "Read the sample introduction naturally so the listener can audition your voice."
            } else {
                "Narrate the exact story text verbatim in ${language.displayName} without adding commentary or skipping words."
            }

            return buildString {
                appendLine("[Audio Profile: ${voice.displayName}, ${voice.tone} audiobook narrator]")
                appendLine("[Scene: An intimate, studio-quality storytelling booth]")
                appendLine("[Director's Notes: $styleDirective $roleNote]")
                appendLine()
                append(transcript)
            }
        }

        fun splitIntoTtsChunks(
            text: String,
            maxCharsPerChunk: Int = MAX_CHARS_PER_CHUNK,
            maxChunks: Int = MAX_CHUNKS_PER_CHAPTER
        ): List<String> {
            val normalized = text.trim()
            if (normalized.isEmpty()) return emptyList()
            if (normalized.length <= maxCharsPerChunk) return listOf(normalized)

            val chunks = mutableListOf<String>()
            var remaining = normalized
            while (remaining.isNotEmpty() && chunks.size < maxChunks) {
                if (remaining.length <= maxCharsPerChunk) {
                    chunks.add(remaining)
                    break
                }
                val slice = remaining.substring(0, maxCharsPerChunk)
                val splitAt = listOf(
                    slice.lastIndexOf('\n'),
                    slice.lastIndexOf('.'),
                    slice.lastIndexOf('।'),
                    slice.lastIndexOf('!'),
                    slice.lastIndexOf('?'),
                    slice.lastIndexOf('。'),
                    slice.lastIndexOf(' ')
                ).maxOrNull()?.takeIf { it > maxCharsPerChunk / 3 } ?: maxCharsPerChunk

                val piece = remaining.substring(0, splitAt).trim()
                if (piece.isNotEmpty()) chunks.add(piece)
                remaining = remaining.substring(splitAt).trim()
            }
            return chunks
        }
    }
}
