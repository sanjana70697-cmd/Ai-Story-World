package com.example

import com.example.audio.GeminiAiVoiceTtsGenerator
import com.example.audio.StoryChapterNarrationBuilder
import com.example.audio.VoiceCatalog
import com.example.model.Story
import com.example.model.StoryCategory
import com.example.model.StoryLanguage
import com.example.model.StoryMood
import com.example.model.StoryScene
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupSafetyAndConfigTest {

    private fun resolveAppFile(relativePath: String): File {
        val direct = File(relativePath)
        if (direct.exists()) return direct
        val fromAppDir = File("app/$relativePath")
        if (fromAppDir.exists()) return fromAppDir
        return direct
    }

    @Test
    fun `custom typography ttf resources exist and contain valid sfnt headers`() {
        val fontNames = listOf("cinzel.ttf", "playfair_display.ttf", "plus_jakarta_sans.ttf")
        fontNames.forEach { font ->
            val file = resolveAppFile("src/main/res/font/$font")
            assertTrue("Font file missing: ${file.path}", file.exists())
            assertTrue("Font file empty: $font", file.length() > 1024L)
            val header = file.inputStream().use { input ->
                ByteArray(4).also { buf -> input.read(buf) }
            }
            val isTrueType = header[0] == 0x00.toByte() &&
                header[1] == 0x01.toByte() &&
                header[2] == 0x00.toByte() &&
                header[3] == 0x00.toByte()
            val isOpenType = String(header, Charsets.US_ASCII) == "OTTO"
            assertTrue("Invalid SFNT font header in $font", isTrueType || isOpenType)
        }
    }

    @Test
    fun `manifest declares StoryWorldApplication, MainActivity, StoryNarrationService, and required permissions`() {
        val manifest = resolveAppFile("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android:name=\".StoryWorldApplication\""))
        assertTrue(manifest.contains("android:name=\".MainActivity\""))
        assertTrue(manifest.contains("android:name=\".audio.StoryNarrationService\""))
        assertTrue(manifest.contains("android:foregroundServiceType=\"mediaPlayback\""))
        assertTrue(manifest.contains("android.permission.INTERNET"))
        assertTrue(manifest.contains("android.permission.FOREGROUND_SERVICE"))
        assertTrue(manifest.contains("android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK"))
        assertTrue(manifest.contains("android.permission.WAKE_LOCK"))
        assertTrue(manifest.contains("android.permission.POST_NOTIFICATIONS"))
    }

    @Test
    fun `startup entry points do not use unguarded Firebase auth or unguarded R string default_web_client_id`() {
        val startupFiles = listOf(
            "src/main/java/com/example/StoryWorldApplication.kt",
            "src/main/java/com/example/MainActivity.kt",
            "src/main/java/com/example/firebase/AppCheckInitializer.kt",
            "src/main/java/com/example/firebase/AuthHelper.kt",
            "src/main/java/com/example/firebase/FirestoreErrorHandler.kt",
            "src/main/java/com/example/ui/screens/AuthScreen.kt",
            "src/main/java/com/example/ui/navigation/StoryWorldApp.kt"
        )
        startupFiles.forEach { path ->
            val content = resolveAppFile(path).readText()
            assertFalse(
                "Unguarded R.string.default_web_client_id found in $path",
                content.contains("R.string.default_web_client_id")
            )
        }

        val storyWorldApp = resolveAppFile("src/main/java/com/example/ui/navigation/StoryWorldApp.kt").readText()
        assertTrue(storyWorldApp.contains("safeFirebaseAuth("))
        assertFalse(storyWorldApp.contains("Firebase.auth"))

        val errorHandler = resolveAppFile("src/main/java/com/example/firebase/FirestoreErrorHandler.kt").readText()
        assertTrue(errorHandler.contains("runCatching { FirebaseAuth.getInstance() }"))
    }

    @Test
    fun `google services config matches applicationId and defines web client oauth`() {
        val gsJson = resolveAppFile("google-services.json").readText()
        assertTrue(gsJson.contains("\"package_name\": \"com.aistudio.aistoryworld.qmzktv\""))
        assertTrue(gsJson.contains("\"client_type\": 3"))
    }

    @Test
    fun `multilingual Hindi and English voice narration builder preserves chapter order`() {
        assertEquals("hi-IN", VoiceCatalog.languageCodeOrThrow(StoryLanguage.HINDI))
        assertEquals("en-US", VoiceCatalog.languageCodeOrThrow(StoryLanguage.ENGLISH))

        val hindiStory = Story(
            id = "hindi_test",
            title = "चाँदनी की नाव",
            subtitle = "AI Original",
            description = "एक जादुई रात की कहानी",
            category = StoryCategory.FANTASY_ADVENTURE,
            mood = StoryMood.CINEMATIC,
            language = StoryLanguage.HINDI,
            narrator = "Sulafat",
            durationMinutes = 5,
            coverRes = R.drawable.img_hero_featured,
            introduction = "प्रस्तावना पाठ।",
            scenes = listOf(
                StoryScene(2, "दूसरा अध्याय", 90, "नदी पार हुई।"),
                StoryScene(1, "पहला अध्याय", 90, "नाव खुली।")
            ),
            ending = "शुभ समापन।"
        )

        val ch1 = StoryChapterNarrationBuilder.buildChapterScript(hindiStory, 0)
        val ch2 = StoryChapterNarrationBuilder.buildChapterScript(hindiStory, 1)
        assertTrue(ch1.startsWith("प्रस्तावना पाठ।"))
        assertTrue(ch1.contains("पहला अध्याय"))
        assertFalse(ch1.contains("शुभ समापन।"))
        assertTrue(ch2.contains("दूसरा अध्याय"))
        assertTrue(ch2.endsWith("शुभ समापन।"))

        val prompt = GeminiAiVoiceTtsGenerator.buildStructuredTtsPrompt(
            transcript = ch1,
            voice = VoiceCatalog.findVoice(VoiceCatalog.DEFAULT_VOICE_ID),
            mood = hindiStory.mood,
            language = hindiStory.language,
            isPreview = false
        )
        assertTrue(prompt.contains("Hindi"))
        assertTrue(prompt.contains(ch1))
    }
}
