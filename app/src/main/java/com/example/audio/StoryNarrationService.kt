package com.example.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class StoryNarrationService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var mediaPlayer: MediaPlayer? = null
    private var previewPlayer: MediaPlayer? = null
    private var mediaSession: MediaSession? = null
    private lateinit var audioManager: AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private var hasAudioFocus = false
    private var resumeOnFocusGain = false
    private var noisyReceiverRegistered = false

    private var progressTickerJob: Job? = null

    private var currentStoryId: String? = null
    private var currentStoryTitle: String = "AI Story World"
    private var currentChapterTitle: String = ""
    private var currentSceneIndex: Int = 0
    private var currentTotalScenes: Int = 1
    private var currentVoiceName: String = "Sulafat"
    private var currentCoverRes: Int = R.drawable.img_hero_featured
    private var currentVolume: Float = 1.0f
    private var currentSpeed: Float = 1.0f
    private var cachedCoverArtResId: Int = 0
    private var cachedCoverArtBitmap: Bitmap? = null

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                pausePlayback(userInitiated = false)
            }
        }
    }

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasAudioFocus = true
                applyEffectiveVolume(currentVolume)
                if (resumeOnFocusGain) {
                    resumeOnFocusGain = false
                    resumePreparedPlayback()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                hasAudioFocus = false
                resumeOnFocusGain = false
                pausePlayback(userInitiated = false)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                val wasPlaying = mediaPlayer?.isPlaying == true
                resumeOnFocusGain = wasPlaying
                if (wasPlaying) {
                    pausePlayback(userInitiated = false)
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                applyEffectiveVolume((currentVolume * 0.25f).coerceIn(0.05f, 1f))
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        createNotificationChannel()
        initMediaSession()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_LOAD_CHAPTER -> {
                val storyId = intent.getStringExtra(EXTRA_STORY_ID) ?: return START_NOT_STICKY
                val storyTitle = intent.getStringExtra(EXTRA_STORY_TITLE).orEmpty()
                val chapterTitle = intent.getStringExtra(EXTRA_CHAPTER_TITLE).orEmpty()
                val sceneIndex = intent.getIntExtra(EXTRA_SCENE_INDEX, 0)
                val totalScenes = intent.getIntExtra(EXTRA_TOTAL_SCENES, 1)
                val voiceName = intent.getStringExtra(EXTRA_VOICE_NAME) ?: "Sulafat"
                val coverRes = intent.getIntExtra(EXTRA_COVER_RES, R.drawable.img_hero_featured)
                val filePath = intent.getStringExtra(EXTRA_FILE_PATH).orEmpty()
                val startPosMs = intent.getLongExtra(EXTRA_START_POS_MS, 0L)
                val speed = intent.getFloatExtra(EXTRA_SPEED, 1.0f)
                val volume = intent.getFloatExtra(EXTRA_VOLUME, 1.0f)
                val autoPlay = intent.getBooleanExtra(EXTRA_AUTO_PLAY, true)

                if (autoPlay) {
                    promoteToForeground()
                }

                loadChapterAudio(
                    storyId = storyId,
                    storyTitle = storyTitle,
                    chapterTitle = chapterTitle,
                    sceneIndex = sceneIndex,
                    totalScenes = totalScenes,
                    voiceName = voiceName,
                    coverRes = coverRes,
                    filePath = filePath,
                    startPosMs = startPosMs,
                    speed = speed,
                    volume = volume,
                    autoPlay = autoPlay
                )
            }

            ACTION_PLAY -> {
                promoteToForeground()
                resumePreparedPlayback()
            }

            ACTION_PAUSE -> {
                pausePlayback(userInitiated = true)
            }

            ACTION_TOGGLE_PLAY_PAUSE -> {
                if (mediaPlayer?.isPlaying == true) {
                    pausePlayback(userInitiated = true)
                } else {
                    promoteToForeground()
                    resumePreparedPlayback()
                }
            }

            ACTION_SEEK_TO -> {
                val targetMs = intent.getLongExtra(EXTRA_SEEK_POS_MS, 0L)
                seekPlayerTo(targetMs)
            }

            ACTION_SEEK_RELATIVE -> {
                val deltaMs = intent.getLongExtra(EXTRA_SEEK_DELTA_MS, 0L)
                val currentPos = mediaPlayer?.currentPosition?.toLong()
                    ?: StoryAudioSessionBus.runtimeState.value.positionMs
                seekPlayerTo(currentPos + deltaMs)
            }

            ACTION_SET_SPEED -> {
                val speed = intent.getFloatExtra(EXTRA_SPEED, 1.0f).coerceIn(0.5f, 2.5f)
                currentSpeed = speed
                applySpeed(speed)
                StoryAudioSessionBus.updateState { it.copy(playbackSpeed = speed) }
                updateMediaSessionState()
            }

            ACTION_SET_VOLUME -> {
                val volume = intent.getFloatExtra(EXTRA_VOLUME, 1.0f).coerceIn(0f, 1f)
                currentVolume = volume
                applyEffectiveVolume(volume)
                StoryAudioSessionBus.updateState { it.copy(volume = volume) }
            }

            ACTION_PREV_CHAPTER -> {
                StoryAudioSessionBus.emitEvent(AudioControllerEvent.SkipChapterRequested(-1))
            }

            ACTION_NEXT_CHAPTER -> {
                StoryAudioSessionBus.emitEvent(AudioControllerEvent.SkipChapterRequested(1))
            }

            ACTION_PLAY_PREVIEW -> {
                val filePath = intent.getStringExtra(EXTRA_FILE_PATH).orEmpty()
                val voiceId = intent.getStringExtra(EXTRA_VOICE_ID).orEmpty()
                playVoicePreview(filePath, voiceId)
            }

            ACTION_STOP_PREVIEW -> {
                stopVoicePreview()
            }

            ACTION_STOP -> {
                stopAllPlaybackAndService()
            }
        }
        return START_NOT_STICKY
    }

    private fun initMediaSession() {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivityPendingIntent = PendingIntent.getActivity(
            this,
            100,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaSession = MediaSession(this, "AIStoryWorldSession").apply {
            setSessionActivity(sessionActivityPendingIntent)
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    promoteToForeground()
                    resumePreparedPlayback()
                }

                override fun onPause() {
                    pausePlayback(userInitiated = true)
                }

                override fun onSeekTo(pos: Long) {
                    seekPlayerTo(pos)
                }

                override fun onFastForward() {
                    val cur = mediaPlayer?.currentPosition?.toLong() ?: 0L
                    seekPlayerTo(cur + 10_000L)
                }

                override fun onRewind() {
                    val cur = mediaPlayer?.currentPosition?.toLong() ?: 0L
                    seekPlayerTo(cur - 10_000L)
                }

                override fun onSkipToNext() {
                    StoryAudioSessionBus.emitEvent(AudioControllerEvent.SkipChapterRequested(1))
                }

                override fun onSkipToPrevious() {
                    StoryAudioSessionBus.emitEvent(AudioControllerEvent.SkipChapterRequested(-1))
                }

                override fun onStop() {
                    stopAllPlaybackAndService()
                }
            })
            isActive = true
        }
    }

    private fun loadChapterAudio(
        storyId: String,
        storyTitle: String,
        chapterTitle: String,
        sceneIndex: Int,
        totalScenes: Int,
        voiceName: String,
        coverRes: Int,
        filePath: String,
        startPosMs: Long,
        speed: Float,
        volume: Float,
        autoPlay: Boolean
    ) {
        stopVoicePreview()
        releaseMainPlayer()

        val audioFile = File(filePath)
        if (!audioFile.exists() || audioFile.length() <= 44L) {
            val err = "Audio file could not be loaded."
            StoryAudioSessionBus.updateState {
                it.copy(isPlaying = false, isPrepared = false, errorMessage = err)
            }
            StoryAudioSessionBus.emitEvent(AudioControllerEvent.PlaybackError(err))
            return
        }

        currentStoryId = storyId
        currentStoryTitle = storyTitle
        currentChapterTitle = chapterTitle
        currentSceneIndex = sceneIndex
        currentTotalScenes = totalScenes
        currentVoiceName = voiceName
        currentCoverRes = coverRes
        currentSpeed = speed
        currentVolume = volume

        try {
            val player = MediaPlayer().apply {
                setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(filePath)
                setOnPreparedListener { mp ->
                    val durationMs = mp.duration.toLong().coerceAtLeast(1000L)
                    val safeStart = startPosMs.coerceIn(0L, (durationMs - 500L).coerceAtLeast(0L))
                    if (safeStart > 0L) {
                        mp.seekTo(safeStart.toInt())
                    }
                    applyEffectiveVolume(currentVolume)
                    applySpeed(currentSpeed)
                    updateMediaSessionMetadata(durationMs)

                    StoryAudioSessionBus.updateState {
                        it.copy(
                            activeStoryId = storyId,
                            activeSceneIndex = sceneIndex,
                            isPrepared = true,
                            positionMs = safeStart,
                            durationMs = durationMs,
                            playbackSpeed = currentSpeed,
                            volume = currentVolume,
                            errorMessage = null
                        )
                    }

                    if (autoPlay) {
                        resumePreparedPlayback()
                    } else {
                        updateMediaSessionState()
                    }
                }
                setOnCompletionListener {
                    stopProgressTicker()
                    val finishedDuration = mediaPlayer?.duration?.toLong()
                        ?: StoryAudioSessionBus.runtimeState.value.durationMs
                    StoryAudioSessionBus.updateState {
                        it.copy(isPlaying = false, positionMs = finishedDuration)
                    }
                    updateMediaSessionState()
                    StoryAudioSessionBus.emitEvent(
                        AudioControllerEvent.ChapterCompleted(storyId = storyId, sceneIndex = sceneIndex)
                    )
                }
                setOnErrorListener { _, what, extra ->
                    Log.e(TAG, "MediaPlayer error what=$what extra=$extra")
                    stopProgressTicker()
                    val msg = "Audio playback failed (code $what). Tap retry to reload."
                    StoryAudioSessionBus.updateState {
                        it.copy(isPlaying = false, isPrepared = false, errorMessage = msg)
                    }
                    StoryAudioSessionBus.emitEvent(AudioControllerEvent.PlaybackError(msg))
                    true
                }
                prepareAsync()
            }
            mediaPlayer = player
        } catch (e: Exception) {
            Log.e(TAG, "Failed to prepare MediaPlayer", e)
            val msg = e.localizedMessage ?: "Audio playback failed to start."
            StoryAudioSessionBus.updateState {
                it.copy(isPlaying = false, isPrepared = false, errorMessage = msg)
            }
            StoryAudioSessionBus.emitEvent(AudioControllerEvent.PlaybackError(msg))
        }
    }

    private fun resumePreparedPlayback() {
        stopVoicePreview()
        val player = mediaPlayer
        if (player == null) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            return
        }
        if (!requestAudioFocus()) {
            val msg = "Audio focus is currently unavailable due to another audio session."
            StoryAudioSessionBus.updateState { it.copy(errorMessage = msg, isPlaying = false) }
            return
        }

        try {
            registerNoisyReceiver()
            applySpeed(currentSpeed)
            applyEffectiveVolume(currentVolume)
            player.start()
            StoryAudioSessionBus.updateState {
                it.copy(isPlaying = true, errorMessage = null)
            }
            startProgressTicker()
            updateMediaSessionState()
            postOrUpdateNotification()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start MediaPlayer", e)
            StoryAudioSessionBus.updateState {
                it.copy(isPlaying = false, errorMessage = e.localizedMessage ?: "Unable to start playback.")
            }
        }
    }

    private fun pausePlayback(userInitiated: Boolean) {
        if (userInitiated) {
            resumeOnFocusGain = false
        }
        try {
            if (mediaPlayer?.isPlaying == true) {
                mediaPlayer?.pause()
            }
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Pause called in invalid state", e)
        }
        unregisterNoisyReceiver()
        stopProgressTicker()
        val currentPos = mediaPlayer?.currentPosition?.toLong()
            ?: StoryAudioSessionBus.runtimeState.value.positionMs
        StoryAudioSessionBus.updateState {
            it.copy(isPlaying = false, positionMs = currentPos)
        }
        updateMediaSessionState()
        postOrUpdateNotification()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
    }

    private fun seekPlayerTo(targetMs: Long) {
        val player = mediaPlayer ?: return
        val duration = player.duration.toLong().coerceAtLeast(1000L)
        val clamped = targetMs.coerceIn(0L, duration)
        try {
            player.seekTo(clamped.toInt())
            StoryAudioSessionBus.updateState { it.copy(positionMs = clamped) }
            updateMediaSessionState()
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Seek failed in invalid state", e)
        }
    }

    private fun applySpeed(speed: Float) {
        val player = mediaPlayer ?: return
        try {
            val wasPlaying = player.isPlaying
            val params = PlaybackParams().apply { this.speed = speed }
            player.playbackParams = params
            if (!wasPlaying && player.isPlaying) {
                player.pause()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to apply playback speed $speed", e)
        }
    }

    private fun applyEffectiveVolume(vol: Float) {
        val clamped = vol.coerceIn(0f, 1f)
        try {
            mediaPlayer?.setVolume(clamped, clamped)
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Volume update failed", e)
        }
    }

    private fun playVoicePreview(filePath: String, voiceId: String) {
        if (mediaPlayer?.isPlaying == true) {
            pausePlayback(userInitiated = true)
        }
        stopVoicePreview()

        val file = File(filePath)
        if (!file.exists()) {
            StoryAudioSessionBus.emitEvent(AudioControllerEvent.PreviewCompleted)
            return
        }

        requestAudioFocus()
        try {
            previewPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(filePath)
                setOnPreparedListener { mp ->
                    mp.setVolume(currentVolume, currentVolume)
                    mp.start()
                    StoryAudioSessionBus.updateState {
                        it.copy(isPreviewPlaying = true, previewVoiceId = voiceId)
                    }
                }
                setOnCompletionListener {
                    stopVoicePreview()
                    StoryAudioSessionBus.emitEvent(AudioControllerEvent.PreviewCompleted)
                }
                setOnErrorListener { _, _, _ ->
                    stopVoicePreview()
                    StoryAudioSessionBus.emitEvent(AudioControllerEvent.PreviewCompleted)
                    true
                }
                prepareAsync()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Preview playback failed", e)
            stopVoicePreview()
            StoryAudioSessionBus.emitEvent(AudioControllerEvent.PreviewCompleted)
        }
    }

    private fun stopVoicePreview() {
        try {
            previewPlayer?.let {
                if (it.isPlaying) it.stop()
                it.release()
            }
        } catch (_: Exception) {
        } finally {
            previewPlayer = null
            StoryAudioSessionBus.updateState {
                it.copy(isPreviewPlaying = false, previewVoiceId = null)
            }
        }
    }

    private fun stopAllPlaybackAndService() {
        stopProgressTicker()
        stopVoicePreview()
        releaseMainPlayer()
        abandonAudioFocus()
        unregisterNoisyReceiver()
        StoryAudioSessionBus.updateState {
            it.copy(isPlaying = false, isPrepared = false, positionMs = 0L)
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun releaseMainPlayer() {
        stopProgressTicker()
        try {
            mediaPlayer?.let {
                if (it.isPlaying) it.stop()
                it.reset()
                it.release()
            }
        } catch (_: Exception) {
        } finally {
            mediaPlayer = null
        }
    }

    private fun startProgressTicker() {
        progressTickerJob?.cancel()
        progressTickerJob = serviceScope.launch {
            while (isActive) {
                val player = mediaPlayer
                if (player != null && player.isPlaying) {
                    val pos = player.currentPosition.toLong().coerceAtLeast(0L)
                    val dur = player.duration.toLong().coerceAtLeast(1000L)
                    StoryAudioSessionBus.updateState {
                        it.copy(positionMs = pos, durationMs = dur, isPlaying = true)
                    }
                    updateMediaSessionState()
                }
                delay(250L)
            }
        }
    }

    private fun stopProgressTicker() {
        progressTickerJob?.cancel()
        progressTickerJob = null
    }

    private fun requestAudioFocus(): Boolean {
        if (hasAudioFocus) return true
        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attrs)
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener(audioFocusChangeListener)
                .build()
            focusRequest = req
            audioManager.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                audioFocusChangeListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN
            )
        }
        hasAudioFocus = (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        return hasAudioFocus
    }

    private fun abandonAudioFocus() {
        if (!hasAudioFocus) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(audioFocusChangeListener)
        }
        hasAudioFocus = false
    }

    private fun registerNoisyReceiver() {
        if (!noisyReceiverRegistered) {
            ContextCompat.registerReceiver(
                this,
                becomingNoisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            noisyReceiverRegistered = true
        }
    }

    private fun unregisterNoisyReceiver() {
        if (noisyReceiverRegistered) {
            try {
                unregisterReceiver(becomingNoisyReceiver)
            } catch (_: Exception) {
            }
            noisyReceiverRegistered = false
        }
    }

    private fun updateMediaSessionMetadata(durationMs: Long) {
        val session = mediaSession ?: return
        val art = getCachedCoverArt()
        val metadata = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, currentStoryTitle)
            .putString(
                MediaMetadata.METADATA_KEY_ARTIST,
                "Scene ${currentSceneIndex + 1}/$currentTotalScenes • $currentVoiceName"
            )
            .putString(MediaMetadata.METADATA_KEY_ALBUM, currentChapterTitle)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs)
            .apply {
                if (art != null) putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art)
            }
            .build()
        session.setMetadata(metadata)
    }

    private fun updateMediaSessionState() {
        val session = mediaSession ?: return
        val stateVal = StoryAudioSessionBus.runtimeState.value
        val playbackStateCode = if (stateVal.isPlaying) {
            PlaybackState.STATE_PLAYING
        } else {
            PlaybackState.STATE_PAUSED
        }
        val actions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SEEK_TO or
            PlaybackState.ACTION_FAST_FORWARD or
            PlaybackState.ACTION_REWIND or
            PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_STOP

        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(actions)
                .setState(playbackStateCode, stateVal.positionMs, currentSpeed)
                .build()
        )
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val existing = manager.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.narration_notification_channel),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Background story narration controls"
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun promoteToForeground() {
        val notification = buildMediaNotification()
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else {
                0
            }
        )
    }

    private fun postOrUpdateNotification() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildMediaNotification())
    }

    private fun buildMediaNotification(): Notification {
        val isPlaying = StoryAudioSessionBus.runtimeState.value.isPlaying
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            200,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val prevIntent = serviceActionPendingIntent(ACTION_PREV_CHAPTER, 201)
        val rewindIntent = serviceActionPendingIntent(ACTION_SEEK_RELATIVE, 202) {
            putExtra(EXTRA_SEEK_DELTA_MS, -10_000L)
        }
        val playPauseIntent = serviceActionPendingIntent(ACTION_TOGGLE_PLAY_PAUSE, 203)
        val forwardIntent = serviceActionPendingIntent(ACTION_SEEK_RELATIVE, 204) {
            putExtra(EXTRA_SEEK_DELTA_MS, 10_000L)
        }
        val nextIntent = serviceActionPendingIntent(ACTION_NEXT_CHAPTER, 205)

        val art = getCachedCoverArt()
        val subtitle = if (currentChapterTitle.isNotBlank()) {
            "Scene ${currentSceneIndex + 1}: $currentChapterTitle • $currentVoiceName"
        } else {
            "Narrated by $currentVoiceName"
        }

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        val style = Notification.MediaStyle()
            .setShowActionsInCompactView(0, 2, 4)
        mediaSession?.sessionToken?.let { style.setMediaSession(it) }

        return builder
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(currentStoryTitle)
            .setContentText(subtitle)
            .setLargeIcon(art)
            .setContentIntent(contentIntent)
            .setOngoing(isPlaying)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(buildNotificationAction(android.R.drawable.ic_media_previous, "Previous", prevIntent))
            .addAction(buildNotificationAction(android.R.drawable.ic_media_rew, "-10s", rewindIntent))
            .addAction(
                buildNotificationAction(
                    if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                    if (isPlaying) "Pause" else "Play",
                    playPauseIntent
                )
            )
            .addAction(buildNotificationAction(android.R.drawable.ic_media_ff, "+10s", forwardIntent))
            .addAction(buildNotificationAction(android.R.drawable.ic_media_next, "Next", nextIntent))
            .setStyle(style)
            .build()
    }

    private fun buildNotificationAction(
        iconResId: Int,
        title: CharSequence,
        intent: PendingIntent
    ): Notification.Action {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Notification.Action.Builder(
                Icon.createWithResource(this, iconResId),
                title,
                intent
            ).build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Action.Builder(iconResId, title, intent).build()
        }
    }

    private fun getCachedCoverArt(): Bitmap? {
        if (cachedCoverArtBitmap != null && cachedCoverArtResId == currentCoverRes) {
            return cachedCoverArtBitmap
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = 2
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val decoded = runCatching {
            BitmapFactory.decodeResource(resources, currentCoverRes, opts)
        }.getOrNull()
        cachedCoverArtResId = currentCoverRes
        cachedCoverArtBitmap = decoded
        return decoded
    }

    private fun serviceActionPendingIntent(
        action: String,
        requestCode: Int,
        configure: Intent.() -> Unit = {}
    ): PendingIntent {
        val intent = Intent(this, StoryNarrationService::class.java).apply {
            this.action = action
            configure()
        }
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    override fun onDestroy() {
        stopProgressTicker()
        stopVoicePreview()
        releaseMainPlayer()
        abandonAudioFocus()
        unregisterNoisyReceiver()
        mediaSession?.release()
        mediaSession = null
        cachedCoverArtBitmap = null
        cachedCoverArtResId = 0
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "StoryNarrationSvc"
        private const val CHANNEL_ID = "story_narration_playback"
        private const val NOTIFICATION_ID = 3042

        const val ACTION_LOAD_CHAPTER = "com.example.action.LOAD_CHAPTER"
        const val ACTION_PLAY = "com.example.action.PLAY"
        const val ACTION_PAUSE = "com.example.action.PAUSE"
        const val ACTION_TOGGLE_PLAY_PAUSE = "com.example.action.TOGGLE_PLAY_PAUSE"
        const val ACTION_SEEK_TO = "com.example.action.SEEK_TO"
        const val ACTION_SEEK_RELATIVE = "com.example.action.SEEK_RELATIVE"
        const val ACTION_SET_SPEED = "com.example.action.SET_SPEED"
        const val ACTION_SET_VOLUME = "com.example.action.SET_VOLUME"
        const val ACTION_PREV_CHAPTER = "com.example.action.PREV_CHAPTER"
        const val ACTION_NEXT_CHAPTER = "com.example.action.NEXT_CHAPTER"
        const val ACTION_PLAY_PREVIEW = "com.example.action.PLAY_PREVIEW"
        const val ACTION_STOP_PREVIEW = "com.example.action.STOP_PREVIEW"
        const val ACTION_STOP = "com.example.action.STOP"

        const val EXTRA_STORY_ID = "extra_story_id"
        const val EXTRA_STORY_TITLE = "extra_story_title"
        const val EXTRA_CHAPTER_TITLE = "extra_chapter_title"
        const val EXTRA_SCENE_INDEX = "extra_scene_index"
        const val EXTRA_TOTAL_SCENES = "extra_total_scenes"
        const val EXTRA_VOICE_ID = "extra_voice_id"
        const val EXTRA_VOICE_NAME = "extra_voice_name"
        const val EXTRA_COVER_RES = "extra_cover_res"
        const val EXTRA_FILE_PATH = "extra_file_path"
        const val EXTRA_START_POS_MS = "extra_start_pos_ms"
        const val EXTRA_SPEED = "extra_speed"
        const val EXTRA_VOLUME = "extra_volume"
        const val EXTRA_AUTO_PLAY = "extra_auto_play"
        const val EXTRA_SEEK_POS_MS = "extra_seek_pos_ms"
        const val EXTRA_SEEK_DELTA_MS = "extra_seek_delta_ms"
    }
}
