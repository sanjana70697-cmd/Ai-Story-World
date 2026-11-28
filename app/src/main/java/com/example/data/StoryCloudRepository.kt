package com.example.data

import androidx.annotation.Keep
import com.example.audio.VoiceCatalog
import com.example.firebase.OperationType
import com.example.firebase.handleFirestoreError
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
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

@Keep
@IgnoreExtraProperties
data class FirestoreUserStory(
    @com.google.firebase.firestore.DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val introduction: String = "",
    val plotSummary: String = "",
    val scenes: List<Map<String, Any>> = emptyList(),
    val ending: String = "",
    val category: String = StoryCategory.FANTASY_ADVENTURE.name,
    val mood: String = StoryMood.CINEMATIC.name,
    val language: String = StoryLanguage.ENGLISH.name,
    val lengthLabel: String = StoryLength.MEDIUM.name,
    val mainCharacter: String = "",
    val topic: String = "",
    val durationMinutes: Long = 5L,
    val savedToLibrary: Boolean = true,
    val favorite: Boolean = false,
    val audioRefs: Map<String, Any>? = null,
    val mediaRefs: Map<String, Any>? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FirestorePreferences(
    @com.google.firebase.firestore.DocumentId val id: String = "",
    val userId: String = "",
    val storytellerName: String = "Storyteller",
    val preferredLanguage: String = StoryLanguage.ENGLISH.name,
    val preferredVoiceId: String = VoiceCatalog.DEFAULT_VOICE_ID,
    val autoPlayNextScene: Boolean = true,
    val highQualityAudio: Boolean = true,
    val ambientSoundscape: Boolean = true,
    val cinemaLockMode: Boolean = false,
    val savedSampleIds: List<String> = emptyList(),
    val favoriteSampleIds: List<String> = emptyList(),
    val recentStoryIds: List<String> = emptyList(),
    val listeningHistory: List<String> = emptyList(),
    val profileImageUrl: String? = null,
    val profileStoragePath: String? = null,
    val accountEmail: String? = null,
    val authProvider: String? = null,
    val lastSyncedAtMillis: Long? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class CloudStoryRecord(
    val story: Story,
    val savedToLibrary: Boolean,
    val favorite: Boolean
)

data class CloudPreferencesRecord(
    val profile: UserProfileState,
    val savedSampleIds: Set<String>,
    val favoriteSampleIds: Set<String>,
    val recentStoryIds: List<String>,
    val listeningHistory: Map<String, PlaybackResumeEntry> = emptyMap()
)

data class PagedStoriesResult(
    val records: List<CloudStoryRecord>,
    val hasMore: Boolean,
    val nextCursorStoryId: String?
)

interface StoryCloudRepository {
    fun observeUserStories(userId: String): Flow<List<CloudStoryRecord>>
    fun observePreferences(userId: String): Flow<CloudPreferencesRecord?>
    suspend fun saveStory(
        userId: String,
        story: Story,
        savedToLibrary: Boolean,
        favorite: Boolean
    ): Result<String>
    suspend fun updateStoryContent(
        userId: String,
        storyId: String,
        title: String,
        introduction: String,
        plotSummary: String,
        scenes: List<StoryScene>,
        ending: String
    ): Result<Unit>
    suspend fun updateStoryFlags(
        userId: String,
        storyId: String,
        savedToLibrary: Boolean,
        favorite: Boolean
    ): Result<Unit>
    suspend fun deleteStory(userId: String, storyId: String): Result<Unit>
    suspend fun savePreferences(
        userId: String,
        profile: UserProfileState,
        savedSampleIds: Set<String>,
        favoriteSampleIds: Set<String>,
        recentStoryIds: List<String>,
        listeningHistory: Map<String, PlaybackResumeEntry> = emptyMap()
    ): Result<Unit>

    suspend fun syncStoryMediaRefs(
        userId: String,
        storyId: String,
        audioRefs: Map<Int, CloudAudioRef>?,
        mediaRefs: Map<Int, CloudVisualMediaRef>?
    ): Result<Unit> = Result.success(Unit)

    suspend fun loadStoriesPage(
        userId: String,
        pageSize: Int = DEFAULT_PAGE_SIZE,
        afterStoryId: String? = null
    ): Result<PagedStoriesResult> = Result.success(PagedStoriesResult(emptyList(), hasMore = false, nextCursorStoryId = null))

    suspend fun fetchAllStoriesForBackup(userId: String): Result<List<CloudStoryRecord>> =
        Result.success(emptyList())

    suspend fun restoreStoriesBatch(
        userId: String,
        records: List<CloudStoryRecord>
    ): Result<Int> = Result.success(0)

    suspend fun refreshFromServer(userId: String): Result<Long> =
        Result.success(System.currentTimeMillis())

    companion object {
        const val LIVE_LISTENER_LIMIT = 25L
        const val DEFAULT_PAGE_SIZE = 15
    }
}

class FirestoreStoryRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth
) : StoryCloudRepository {

    private val paginationCursors = mutableMapOf<String, DocumentSnapshot>()

    private fun requireActiveUser(expectedUserId: String): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
        check(uid == expectedUserId) { "Signed-in user changed; refusing cross-user access." }
        return uid
    }

    override fun observeUserStories(userId: String): Flow<List<CloudStoryRecord>> {
        val path = "users/$userId/stories"
        return db.collection("users").document(userId).collection("stories")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(StoryCloudRepository.LIVE_LISTENER_LIMIT)
            .snapshots()
            .map { snapshot ->
                snapshot.documents.lastOrNull()?.let { lastDoc ->
                    paginationCursors[lastDoc.id] = lastDoc
                }
                snapshot.toObjects(
                    FirestoreUserStory::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ).map { it.toDomainRecord() }
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val exceptionToLog = firestoreError ?: (error as? Exception)
                if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                    handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                }
                throw error
            }
    }

    override fun observePreferences(userId: String): Flow<CloudPreferencesRecord?> {
        val path = "users/$userId/preferences/profile"
        return db.collection("users").document(userId)
            .collection("preferences").document("profile")
            .snapshots()
            .map { snapshot ->
                if (!snapshot.exists()) {
                    null
                } else {
                    snapshot.toObject(
                        FirestorePreferences::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )?.toDomainRecord()
                }
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val exceptionToLog = firestoreError ?: (error as? Exception)
                if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                    handleFirestoreError(exceptionToLog, OperationType.GET, path)
                }
                throw error
            }
    }

    override suspend fun loadStoriesPage(
        userId: String,
        pageSize: Int,
        afterStoryId: String?
    ): Result<PagedStoriesResult> {
        val path = "users/$userId/stories"
        return try {
            val uid = requireActiveUser(userId)
            val safeLimit = pageSize.coerceIn(1, 50)
            var query: Query = db.collection("users").document(uid).collection("stories")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit((safeLimit + 1).toLong())

            if (!afterStoryId.isNullOrBlank()) {
                val cursor = paginationCursors[afterStoryId]
                    ?: db.collection("users").document(uid).collection("stories").document(afterStoryId).get().await()
                if (cursor.exists()) {
                    query = query.startAfter(cursor)
                }
            }

            val snapshot = query.get().await()
            val docs = snapshot.documents
            val hasMore = docs.size > safeLimit
            val pageDocs = if (hasMore) docs.take(safeLimit) else docs
            pageDocs.lastOrNull()?.let { lastDoc ->
                paginationCursors[lastDoc.id] = lastDoc
            }

            val records = pageDocs.mapNotNull { doc ->
                doc.toObject(
                    FirestoreUserStory::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )?.toDomainRecord()
            }
            Result.success(
                PagedStoriesResult(
                    records = records,
                    hasMore = hasMore,
                    nextCursorStoryId = pageDocs.lastOrNull()?.id
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    override suspend fun fetchAllStoriesForBackup(userId: String): Result<List<CloudStoryRecord>> {
        val path = "users/$userId/stories"
        return try {
            val uid = requireActiveUser(userId)
            val allRecords = mutableListOf<CloudStoryRecord>()
            var lastSnapshot: DocumentSnapshot? = null
            var pages = 0
            while (pages < 10) {
                var query = db.collection("users").document(uid).collection("stories")
                    .orderBy("createdAt", Query.Direction.DESCENDING)
                    .limit(25)
                if (lastSnapshot != null) {
                    query = query.startAfter(lastSnapshot)
                }
                val snap = query.get().await()
                if (snap.isEmpty) break
                val batch = snap.toObjects(
                    FirestoreUserStory::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ).map { it.toDomainRecord() }
                allRecords.addAll(batch)
                if (snap.documents.size < 25) break
                lastSnapshot = snap.documents.last()
                pages++
            }
            Result.success(allRecords)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    override suspend fun saveStory(
        userId: String,
        story: Story,
        savedToLibrary: Boolean,
        favorite: Boolean
    ): Result<String> {
        val collectionRef = db.collection("users").document(userId).collection("stories")
        val docRef = if (story.id.isNotBlank() && !story.id.startsWith("local_")) {
            collectionRef.document(sanitizeDocId(story.id))
        } else {
            collectionRef.document()
        }
        val docPath = docRef.path
        return try {
            val uid = requireActiveUser(userId)
            val payload = buildStoryCreatePayload(
                uid = uid,
                story = story,
                savedToLibrary = savedToLibrary,
                favorite = favorite
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun restoreStoriesBatch(
        userId: String,
        records: List<CloudStoryRecord>
    ): Result<Int> {
        val basePath = "users/$userId/stories"
        return try {
            val uid = requireActiveUser(userId)
            val colRef = db.collection("users").document(uid).collection("stories")
            var restoredCount = 0
            records.take(100).chunked(20).forEach { chunk ->
                val existingIds = chunk.mapNotNull { rec ->
                    val cleanId = sanitizeDocId(rec.story.id)
                    if (cleanId.isNotBlank()) {
                        val snap = colRef.document(cleanId).get().await()
                        if (snap.exists()) cleanId else null
                    } else null
                }.toSet()

                val batch = db.batch()
                chunk.forEach { rec ->
                    val cleanId = sanitizeDocId(rec.story.id).ifEmpty { colRef.document().id }
                    val docRef = colRef.document(cleanId)
                    if (cleanId in existingIds) {
                        val updatePayload = buildStoryFullUpdatePayload(
                            story = rec.story,
                            savedToLibrary = rec.savedToLibrary,
                            favorite = rec.favorite
                        )
                        batch.update(docRef, updatePayload)
                    } else {
                        val createPayload = buildStoryCreatePayload(
                            uid = uid,
                            story = rec.story,
                            savedToLibrary = rec.savedToLibrary,
                            favorite = rec.favorite
                        )
                        batch.set(docRef, createPayload)
                    }
                    restoredCount++
                }
                batch.commit().await()
            }
            Result.success(restoredCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, basePath)
            Result.failure(e)
        }
    }

    override suspend fun updateStoryContent(
        userId: String,
        storyId: String,
        title: String,
        introduction: String,
        plotSummary: String,
        scenes: List<StoryScene>,
        ending: String
    ): Result<Unit> {
        val docPath = "users/$userId/stories/$storyId"
        return try {
            val uid = requireActiveUser(userId)
            require(storyId.isNotBlank()) { "Story ID must not be blank" }
            val docRef = db.collection("users").document(uid).collection("stories").document(storyId)
            val safeScenes = scenes.take(12).map { scene ->
                mapOf(
                    "sceneNumber" to scene.sceneNumber.toLong(),
                    "title" to scene.title.take(160),
                    "durationSeconds" to scene.durationSeconds.toLong(),
                    "narrativeText" to scene.narrativeText.take(8000)
                )
            }
            docRef.update(
                mapOf(
                    "title" to title.trim().take(180).ifEmpty { "Untitled Story" },
                    "introduction" to introduction.trim().take(4000).ifEmpty { "Opening scene" },
                    "plotSummary" to plotSummary.trim().take(4000).ifEmpty { "Story overview" },
                    "scenes" to safeScenes,
                    "ending" to ending.trim().take(4000).ifEmpty { "Story conclusion" },
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun updateStoryFlags(
        userId: String,
        storyId: String,
        savedToLibrary: Boolean,
        favorite: Boolean
    ): Result<Unit> {
        val docPath = "users/$userId/stories/$storyId"
        return try {
            val uid = requireActiveUser(userId)
            require(storyId.isNotBlank()) { "Story ID must not be blank" }
            db.collection("users").document(uid).collection("stories").document(storyId)
                .update(
                    mapOf(
                        "savedToLibrary" to savedToLibrary,
                        "favorite" to favorite,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun syncStoryMediaRefs(
        userId: String,
        storyId: String,
        audioRefs: Map<Int, CloudAudioRef>?,
        mediaRefs: Map<Int, CloudVisualMediaRef>?
    ): Result<Unit> {
        val docPath = "users/$userId/stories/$storyId"
        return try {
            val uid = requireActiveUser(userId)
            if (storyId.isBlank() || storyId.startsWith("local_")) {
                return Result.success(Unit)
            }
            val updates = linkedMapOf<String, Any>(
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (audioRefs != null) {
                updates["audioRefs"] = encodeAudioRefs(audioRefs)
            }
            if (mediaRefs != null) {
                updates["mediaRefs"] = encodeMediaRefs(mediaRefs)
            }
            if (updates.size <= 1) return Result.success(Unit)

            db.collection("users").document(uid).collection("stories").document(storyId)
                .update(updates)
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun deleteStory(userId: String, storyId: String): Result<Unit> {
        val docPath = "users/$userId/stories/$storyId"
        return try {
            val uid = requireActiveUser(userId)
            require(storyId.isNotBlank()) { "Story ID must not be blank" }
            db.collection("users").document(uid).collection("stories").document(storyId)
                .delete()
                .await()
            paginationCursors.remove(storyId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun savePreferences(
        userId: String,
        profile: UserProfileState,
        savedSampleIds: Set<String>,
        favoriteSampleIds: Set<String>,
        recentStoryIds: List<String>,
        listeningHistory: Map<String, PlaybackResumeEntry>
    ): Result<Unit> {
        val docPath = "users/$userId/preferences/profile"
        return try {
            val uid = requireActiveUser(userId)
            val docRef = db.collection("users").document(uid)
                .collection("preferences").document("profile")
            val snapshot = docRef.get().await()
            val safeName = profile.storytellerName.trim().take(60).ifEmpty { "Storyteller" }
            val safeVoice = VoiceCatalog.findVoice(profile.preferredVoiceId).id
            val safeSaved = savedSampleIds.take(50)
            val safeFavs = favoriteSampleIds.take(50)
            val safeRecent = recentStoryIds.take(50)
            val safeHistory = listeningHistory.values
                .take(50)
                .map { it.encode() }

            val optionalFields = buildMap<String, Any?> {
                if (profile.profileImageUrl.isNotBlank()) put("profileImageUrl", profile.profileImageUrl.take(800))
                if (profile.profileStoragePath.isNotBlank()) put("profileStoragePath", profile.profileStoragePath.take(256))
                if (profile.email.isNotBlank()) put("accountEmail", profile.email.take(160))
                if (profile.authProvider.isNotBlank()) put("authProvider", profile.authProvider.take(40))
                put("lastSyncedAtMillis", System.currentTimeMillis())
            }.filterValues { it != null }.mapValues { it.value!! }

            if (!snapshot.exists()) {
                val createMap = linkedMapOf<String, Any>(
                    "userId" to uid,
                    "storytellerName" to safeName,
                    "preferredLanguage" to profile.preferredLanguage.name,
                    "preferredVoiceId" to safeVoice,
                    "autoPlayNextScene" to profile.autoPlayNextScene,
                    "highQualityAudio" to profile.highQualityAudio,
                    "ambientSoundscape" to profile.ambientSoundscape,
                    "cinemaLockMode" to profile.cinemaLockMode,
                    "savedSampleIds" to safeSaved,
                    "favoriteSampleIds" to safeFavs,
                    "recentStoryIds" to safeRecent,
                    "listeningHistory" to safeHistory,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                createMap.putAll(optionalFields)
                docRef.set(createMap).await()
            } else {
                val updateMap = linkedMapOf<String, Any>(
                    "storytellerName" to safeName,
                    "preferredLanguage" to profile.preferredLanguage.name,
                    "preferredVoiceId" to safeVoice,
                    "autoPlayNextScene" to profile.autoPlayNextScene,
                    "highQualityAudio" to profile.highQualityAudio,
                    "ambientSoundscape" to profile.ambientSoundscape,
                    "cinemaLockMode" to profile.cinemaLockMode,
                    "savedSampleIds" to safeSaved,
                    "favoriteSampleIds" to safeFavs,
                    "recentStoryIds" to safeRecent,
                    "listeningHistory" to safeHistory,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                updateMap.putAll(optionalFields)
                docRef.update(updateMap).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun refreshFromServer(userId: String): Result<Long> {
        val path = "users/$userId/preferences/profile"
        return try {
            val uid = requireActiveUser(userId)
            db.collection("users").document(uid)
                .collection("preferences").document("profile")
                .get(Source.SERVER)
                .await()
            db.collection("users").document(uid)
                .collection("stories")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(StoryCloudRepository.LIVE_LISTENER_LIMIT)
                .get(Source.SERVER)
                .await()
            Result.success(System.currentTimeMillis())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    private fun buildStoryCreatePayload(
        uid: String,
        story: Story,
        savedToLibrary: Boolean,
        favorite: Boolean
    ): Map<String, Any> {
        val safeTitle = story.title.trim().take(180).ifEmpty { "Untitled Story" }
        val safeIntro = story.introduction.trim().take(4000).ifEmpty { story.description.take(4000).ifEmpty { safeTitle } }
        val safePlot = story.plotSummary.trim().take(4000).ifEmpty { safeIntro }
        val safeEnding = story.ending.trim().take(4000).ifEmpty {
            story.scenes.lastOrNull()?.narrativeText?.take(4000) ?: safeIntro
        }
        val safeScenes = story.scenes.take(12).map { scene ->
            mapOf(
                "sceneNumber" to scene.sceneNumber.toLong(),
                "title" to scene.title.take(160).ifEmpty { "Chapter ${scene.sceneNumber}" },
                "durationSeconds" to scene.durationSeconds.toLong().coerceIn(10L, 3600L),
                "narrativeText" to scene.narrativeText.take(8000)
            )
        }
        val map = linkedMapOf<String, Any>(
            "userId" to uid,
            "title" to safeTitle,
            "introduction" to safeIntro,
            "plotSummary" to safePlot,
            "scenes" to safeScenes,
            "ending" to safeEnding,
            "category" to story.category.name,
            "mood" to story.mood.name,
            "language" to story.language.name,
            "lengthLabel" to story.lengthLabel.name,
            "mainCharacter" to story.mainCharacter.trim().take(140),
            "topic" to story.topic.trim().take(600).ifEmpty { safeTitle },
            "durationMinutes" to story.durationMinutes.coerceIn(1, 60).toLong(),
            "savedToLibrary" to savedToLibrary,
            "favorite" to favorite,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (story.cloudAudioRefs.isNotEmpty()) {
            map["audioRefs"] = encodeAudioRefs(story.cloudAudioRefs)
        }
        if (story.cloudMediaRefs.isNotEmpty()) {
            map["mediaRefs"] = encodeMediaRefs(story.cloudMediaRefs)
        }
        return map
    }

    private fun buildStoryFullUpdatePayload(
        story: Story,
        savedToLibrary: Boolean,
        favorite: Boolean
    ): Map<String, Any> {
        val safeTitle = story.title.trim().take(180).ifEmpty { "Untitled Story" }
        val safeIntro = story.introduction.trim().take(4000).ifEmpty { story.description.take(4000).ifEmpty { safeTitle } }
        val safePlot = story.plotSummary.trim().take(4000).ifEmpty { safeIntro }
        val safeEnding = story.ending.trim().take(4000).ifEmpty {
            story.scenes.lastOrNull()?.narrativeText?.take(4000) ?: safeIntro
        }
        val safeScenes = story.scenes.take(12).map { scene ->
            mapOf(
                "sceneNumber" to scene.sceneNumber.toLong(),
                "title" to scene.title.take(160).ifEmpty { "Chapter ${scene.sceneNumber}" },
                "durationSeconds" to scene.durationSeconds.toLong().coerceIn(10L, 3600L),
                "narrativeText" to scene.narrativeText.take(8000)
            )
        }
        val map = linkedMapOf<String, Any>(
            "title" to safeTitle,
            "introduction" to safeIntro,
            "plotSummary" to safePlot,
            "scenes" to safeScenes,
            "ending" to safeEnding,
            "category" to story.category.name,
            "mood" to story.mood.name,
            "language" to story.language.name,
            "lengthLabel" to story.lengthLabel.name,
            "mainCharacter" to story.mainCharacter.trim().take(140),
            "topic" to story.topic.trim().take(600).ifEmpty { safeTitle },
            "durationMinutes" to story.durationMinutes.coerceIn(1, 60).toLong(),
            "savedToLibrary" to savedToLibrary,
            "favorite" to favorite,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (story.cloudAudioRefs.isNotEmpty()) {
            map["audioRefs"] = encodeAudioRefs(story.cloudAudioRefs)
        }
        if (story.cloudMediaRefs.isNotEmpty()) {
            map["mediaRefs"] = encodeMediaRefs(story.cloudMediaRefs)
        }
        return map
    }

    private fun encodeAudioRefs(refs: Map<Int, CloudAudioRef>): Map<String, Any> {
        return refs.entries.take(15).associate { (sceneIdx, ref) ->
            "scene_$sceneIdx" to mapOf(
                "sceneIndex" to sceneIdx.toLong(),
                "voiceId" to ref.voiceId.take(40),
                "storagePath" to ref.storagePath.take(256),
                "downloadUrl" to ref.downloadUrl.take(800),
                "durationMs" to ref.durationMs.coerceAtLeast(0L)
            )
        }
    }

    private fun encodeMediaRefs(refs: Map<Int, CloudVisualMediaRef>): Map<String, Any> {
        return refs.entries.take(20).associate { (sceneIdx, ref) ->
            "scene_$sceneIdx" to mapOf(
                "sceneIndex" to sceneIdx.toLong(),
                "imageStoragePath" to ref.imageStoragePath.take(256),
                "imageDownloadUrl" to ref.imageDownloadUrl.take(800),
                "videoStoragePath" to ref.videoStoragePath.take(256),
                "videoDownloadUrl" to ref.videoDownloadUrl.take(800)
            )
        }
    }

    private fun sanitizeDocId(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(120)

    private fun FirestoreUserStory.toDomainRecord(): CloudStoryRecord {
        val cat = StoryCategory.fromRaw(category)
        val parsedScenes = scenes.mapIndexed { idx, rawMap ->
            StoryScene(
                sceneNumber = (rawMap["sceneNumber"] as? Number)?.toInt() ?: (idx + 1),
                title = (rawMap["title"] as? String).orEmpty().ifEmpty { "Chapter ${idx + 1}" },
                durationSeconds = (rawMap["durationSeconds"] as? Number)?.toInt() ?: 150,
                narrativeText = (rawMap["narrativeText"] as? String).orEmpty()
            )
        }.ifEmpty {
            listOf(
                StoryScene(
                    sceneNumber = 1,
                    title = "Chapter 1",
                    durationSeconds = 180,
                    narrativeText = introduction
                )
            )
        }

        val parsedAudioRefs = audioRefs?.entries?.mapNotNull { (_, value) ->
            @Suppress("UNCHECKED_CAST")
            val m = value as? Map<String, Any?> ?: return@mapNotNull null
            val idx = (m["sceneIndex"] as? Number)?.toInt() ?: return@mapNotNull null
            idx to CloudAudioRef(
                sceneIndex = idx,
                voiceId = (m["voiceId"] as? String).orEmpty().ifBlank { VoiceCatalog.DEFAULT_VOICE_ID },
                storagePath = (m["storagePath"] as? String).orEmpty(),
                downloadUrl = (m["downloadUrl"] as? String).orEmpty(),
                durationMs = (m["durationMs"] as? Number)?.toLong() ?: 0L
            )
        }?.toMap() ?: emptyMap()

        val parsedMediaRefs = mediaRefs?.entries?.mapNotNull { (_, value) ->
            @Suppress("UNCHECKED_CAST")
            val m = value as? Map<String, Any?> ?: return@mapNotNull null
            val idx = (m["sceneIndex"] as? Number)?.toInt() ?: return@mapNotNull null
            idx to CloudVisualMediaRef(
                sceneIndex = idx,
                imageStoragePath = (m["imageStoragePath"] as? String).orEmpty(),
                imageDownloadUrl = (m["imageDownloadUrl"] as? String).orEmpty(),
                videoStoragePath = (m["videoStoragePath"] as? String).orEmpty(),
                videoDownloadUrl = (m["videoDownloadUrl"] as? String).orEmpty()
            )
        }?.toMap() ?: emptyMap()

        val createdMillis = (createdAt ?: updatedAt)?.toDate()?.time ?: System.currentTimeMillis()
        val domainStory = Story(
            id = id,
            title = title,
            subtitle = "AI Original • ${StoryLanguage.fromRaw(language).displayName}",
            description = plotSummary.ifBlank { introduction },
            category = cat,
            mood = StoryMood.fromRaw(mood),
            language = StoryLanguage.fromRaw(language),
            narrator = "AI Story Studio",
            durationMinutes = durationMinutes.toInt().coerceAtLeast(1),
            coverRes = coverDrawableForCategory(cat),
            scenes = parsedScenes,
            introduction = introduction,
            plotSummary = plotSummary,
            ending = ending,
            createdAtMillis = createdMillis,
            lengthLabel = StoryLength.fromRaw(lengthLabel),
            topic = topic,
            isCreatedByUser = true,
            isAiGenerated = true,
            mainCharacter = mainCharacter,
            cloudAudioRefs = parsedAudioRefs,
            cloudMediaRefs = parsedMediaRefs
        )
        return CloudStoryRecord(
            story = domainStory,
            savedToLibrary = savedToLibrary,
            favorite = favorite
        )
    }

    private fun FirestorePreferences.toDomainRecord(): CloudPreferencesRecord {
        val parsedHistory = listeningHistory
            .mapNotNull { PlaybackResumeEntry.decode(it) }
            .associateBy { it.storyId }
        return CloudPreferencesRecord(
            profile = UserProfileState(
                uid = userId,
                storytellerName = storytellerName.ifBlank { "Storyteller" },
                email = accountEmail.orEmpty(),
                profileImageUrl = profileImageUrl.orEmpty(),
                profileStoragePath = profileStoragePath.orEmpty(),
                authProvider = authProvider?.takeIf { it.isNotBlank() } ?: "Google Sign-In",
                lastSyncedAtMillis = lastSyncedAtMillis ?: 0L,
                preferredLanguage = StoryLanguage.fromRaw(preferredLanguage),
                preferredVoiceId = VoiceCatalog.findVoice(preferredVoiceId).id,
                autoPlayNextScene = autoPlayNextScene,
                highQualityAudio = highQualityAudio,
                ambientSoundscape = ambientSoundscape,
                cinemaLockMode = cinemaLockMode
            ),
            savedSampleIds = savedSampleIds.toSet(),
            favoriteSampleIds = favoriteSampleIds.toSet(),
            recentStoryIds = recentStoryIds,
            listeningHistory = parsedHistory
        )
    }
}
