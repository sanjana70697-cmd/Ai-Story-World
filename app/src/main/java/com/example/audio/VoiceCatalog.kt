package com.example.audio

import com.example.model.StoryLanguage

data class NarratorVoice(
    val id: String,
    val displayName: String,
    val gender: String,
    val tone: String,
    val description: String
)

object VoiceCatalog {

    const val DEFAULT_VOICE_ID = "Sulafat"

    val voices: List<NarratorVoice> = listOf(
        NarratorVoice(
            id = "Sulafat",
            displayName = "Sulafat",
            gender = "Female",
            tone = "Warm",
            description = "Warm, expressive storyteller ideal for drama, romance, and Hindi/English tales."
        ),
        NarratorVoice(
            id = "Charon",
            displayName = "Charon",
            gender = "Male",
            tone = "Informative & Deep",
            description = "Cinematic baritone crafted for epic fantasy, folklore, and sweeping adventures."
        ),
        NarratorVoice(
            id = "Kore",
            displayName = "Kore",
            gender = "Female",
            tone = "Firm & Clear",
            description = "Poised, crystal-clear delivery suited for dramatic narration and strong pacing."
        ),
        NarratorVoice(
            id = "Enceladus",
            displayName = "Enceladus",
            gender = "Male",
            tone = "Breathy & Atmospheric",
            description = "Intimate, suspenseful cadence for gothic mysteries and late-night thrillers."
        ),
        NarratorVoice(
            id = "Vindemiatrix",
            displayName = "Vindemiatrix",
            gender = "Female",
            tone = "Gentle",
            description = "Soft, calming bedtime narrator for inspirational and heartwarming stories."
        ),
        NarratorVoice(
            id = "Puck",
            displayName = "Puck",
            gender = "Male",
            tone = "Upbeat",
            description = "Lively, witty rhythm ideal for comedy, capers, and lighthearted worlds."
        ),
        NarratorVoice(
            id = "Gacrux",
            displayName = "Gacrux",
            gender = "Female",
            tone = "Mature",
            description = "Rich, seasoned voice with commanding theatrical presence."
        ),
        NarratorVoice(
            id = "Achird",
            displayName = "Achird",
            gender = "Male",
            tone = "Friendly",
            description = "Natural, conversational storyteller across everyday and multilingual narratives."
        )
    )

    private val supportedLanguageCodes: Map<StoryLanguage, String> = mapOf(
        StoryLanguage.ENGLISH to "en-US",
        StoryLanguage.HINDI to "hi-IN",
        StoryLanguage.SPANISH to "es-ES",
        StoryLanguage.FRENCH to "fr-FR",
        StoryLanguage.JAPANESE to "ja-JP",
        StoryLanguage.ARABIC to "ar-XA"
    )

    fun findVoice(voiceId: String?): NarratorVoice {
        return voices.firstOrNull { it.id.equals(voiceId, ignoreCase = true) }
            ?: voices.first { it.id == DEFAULT_VOICE_ID }
    }

    fun isVoiceValid(voiceId: String?): Boolean {
        return voices.any { it.id.equals(voiceId, ignoreCase = true) }
    }

    fun languageCodeOrThrow(language: StoryLanguage): String {
        return supportedLanguageCodes[language]
            ?: throw UnsupportedTtsLanguageException(
                "Voice narration is not supported for ${language.displayName}."
            )
    }

    fun languageCodeOrNull(language: StoryLanguage): String? = supportedLanguageCodes[language]

    fun isLanguageSupported(language: StoryLanguage): Boolean =
        supportedLanguageCodes.containsKey(language)

    fun previewSentence(language: StoryLanguage, voice: NarratorVoice): String {
        return when (language) {
            StoryLanguage.HINDI ->
                "नमस्ते, मैं ${voice.displayName} हूँ। एआई स्टोरी वर्ल्ड में आपकी कहानी सुनने के लिए तैयार है।"
            StoryLanguage.ENGLISH ->
                "Hello, I am ${voice.displayName}. Welcome to AI Story World, where every story has a world."
            StoryLanguage.SPANISH ->
                "Hola, soy ${voice.displayName}. Bienvenido a AI Story World, donde cada historia tiene un mundo."
            StoryLanguage.FRENCH ->
                "Bonjour, je suis ${voice.displayName}. Bienvenue dans AI Story World, où chaque histoire possède son monde."
            StoryLanguage.JAPANESE ->
                "こんにちは、${voice.displayName}です。AI Story Worldへようこそ。物語の世界へご案内します。"
            StoryLanguage.ARABIC ->
                "مرحبًا، أنا ${voice.displayName}. أهلاً بك في AI Story World، حيث لكل حكاية عالم ينتظر أن يُروى."
        }
    }
}

class UnsupportedTtsLanguageException(message: String) : IllegalArgumentException(message)
