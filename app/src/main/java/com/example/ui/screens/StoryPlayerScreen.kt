package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.audio.VoiceCatalog
import com.example.model.StoryPlayerState
import com.example.model.StoryScene
import com.example.ui.components.AnimatedGoldEqualizer
import com.example.ui.components.GoldMetallicBrush
import com.example.ui.components.SceneMediaStage
import com.example.ui.components.StoryEditorDialog
import com.example.ui.components.VoiceSelectorDialog
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.DarkCharcoal
import com.example.ui.theme.ElevatedCharcoal
import com.example.ui.theme.GoldBorderGlow
import com.example.ui.theme.MatteBlack
import com.example.ui.theme.MetallicGold
import com.example.ui.theme.MutedGrey
import com.example.ui.theme.SoftGrey
import com.example.ui.theme.SubtleGoldTint
import com.example.ui.theme.WarmWhite
import com.example.visuals.SceneVisualMedia
import com.example.visuals.StoryVisualState
import java.util.Locale

@Composable
fun StoryPlayerScreen(
    playerState: StoryPlayerState,
    isSaved: Boolean,
    isFavorite: Boolean,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekMs: (Long) -> Unit,
    onRewind10: () -> Unit,
    onForward10: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onCycleSpeed: () -> Unit,
    onPreviousScene: () -> Unit,
    onNextScene: () -> Unit,
    onSelectScene: (Int) -> Unit,
    onToggleStoryText: () -> Unit,
    onToggleFullScreen: () -> Unit,
    onExitFullScreen: () -> Unit,
    onToggleSave: () -> Unit,
    onToggleFavorite: () -> Unit,
    onSelectVoice: (String) -> Unit,
    onPreviewVoice: (String) -> Unit,
    onStopPreviewVoice: () -> Unit,
    onRetryAudio: () -> Unit,
    onEditStory: ((
        storyId: String,
        title: String,
        introduction: String,
        plotSummary: String,
        scenes: List<StoryScene>,
        ending: String
    ) -> Unit)? = null,
    visualState: StoryVisualState? = null,
    onOpenGallery: (() -> Unit)? = null,
    onIllustrateCurrentScene: ((Int) -> Unit)? = null,
    onAnimateCurrentScene: ((Int) -> Unit)? = null
) {
    val story = playerState.activeStory
    val currentScene = playerState.currentScene
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current

    var showEditor by remember { mutableStateOf(false) }
    var showVoiceDialog by remember { mutableStateOf(false) }
    var copiedNotice by remember { mutableStateOf(false) }
    var askedNotificationPermission by remember { mutableStateOf(false) }
    var preMuteVolume by remember { mutableFloatStateOf(1.0f) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        onTogglePlayPause()
    }

    val handlePlayPauseClick = {
        if (!playerState.isPlaying &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !askedNotificationPermission &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            askedNotificationPermission = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onTogglePlayPause()
        }
    }

    BackHandler {
        if (playerState.isFullScreen) {
            onExitFullScreen()
        } else {
            onStopPreviewVoice()
            onBack()
        }
    }

    if (story == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MatteBlack),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Select a story to begin listening.",
                style = MaterialTheme.typography.bodyLarge,
                color = SoftGrey
            )
        }
        return
    }

    val activeSceneMedia: SceneVisualMedia? =
        visualState?.sceneMediaByIndex?.get(playerState.currentSceneIndex)
    var preferVideoClip by remember(story.id) { mutableStateOf(true) }

    if (playerState.isFullScreen) {
        FullScreenTheaterPlayer(
            playerState = playerState,
            sceneMedia = activeSceneMedia,
            preferVideo = preferVideoClip,
            onTogglePlayPause = handlePlayPauseClick,
            onRewind10 = onRewind10,
            onForward10 = onForward10,
            onPreviousScene = onPreviousScene,
            onNextScene = onNextScene,
            onExitFullScreen = onExitFullScreen
        )
        return
    }

    val totalScenes = story.scenes.size
    val effectiveDurationMs = playerState.effectiveDurationMs
    val elapsedMs = playerState.elapsedMsInScene.coerceIn(0L, effectiveDurationMs)
    val remainingMs = (effectiveDurationMs - elapsedMs).coerceAtLeast(0L)
    val activeVoice = VoiceCatalog.findVoice(playerState.selectedVoiceId)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MatteBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("story_player_screen"),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Top Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = {
                        onStopPreviewVoice()
                        onBack()
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(CircleShape)
                        .background(DarkCharcoal)
                        .testTag("player_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = WarmWhite
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AnimatedGoldEqualizer(isPlaying = playerState.isPlaying)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = when {
                            copiedNotice -> "COPIED"
                            playerState.isLoadingAudio -> "SYNTHESIZING"
                            playerState.isPlaying -> "NOW PLAYING"
                            else -> "STORY STAGE"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = ChampagneGold
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (story.isCreatedByUser && onEditStory != null) {
                        IconButton(
                            onClick = { showEditor = true },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(CircleShape)
                                .background(DarkCharcoal)
                                .testTag("player_edit_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "Edit story",
                                tint = ChampagneGold
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            clipboardManager.setText(AnnotatedString(story.fullFormattedText()))
                            copiedNotice = true
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .background(DarkCharcoal)
                            .testTag("player_copy_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "Copy story",
                            tint = WarmWhite
                        )
                    }
                    IconButton(
                        onClick = onToggleFavorite,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .background(DarkCharcoal)
                            .testTag("player_favorite_button")
                    ) {
                        Icon(
                            imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                            contentDescription = stringResource(R.string.cd_favorite),
                            tint = if (isFavorite) ChampagneGold else WarmWhite
                        )
                    }
                    IconButton(
                        onClick = onToggleSave,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .background(DarkCharcoal)
                            .testTag("player_bookmark_button")
                    ) {
                        Icon(
                            imageVector = if (isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                            contentDescription = stringResource(R.string.cd_bookmark),
                            tint = if (isSaved) MetallicGold else WarmWhite
                        )
                    }
                    if (onOpenGallery != null) {
                        IconButton(
                            onClick = onOpenGallery,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(CircleShape)
                                .background(DarkCharcoal)
                                .testTag("player_gallery_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PhotoLibrary,
                                contentDescription = stringResource(R.string.cd_gallery),
                                tint = ChampagneGold
                            )
                        }
                    }
                    IconButton(
                        onClick = onToggleFullScreen,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .background(DarkCharcoal)
                            .testTag("player_fullscreen_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Fullscreen,
                            contentDescription = stringResource(R.string.cd_fullscreen),
                            tint = WarmWhite
                        )
                    }
                }
            }

            // Large Cinematic Story Artwork / Synchronized Scene Video Stage
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 10.5f)
                    .testTag("player_visual_stage"),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = DarkCharcoal),
                border = BorderStroke(1.dp, GoldBorderGlow)
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    SceneMediaStage(
                        media = activeSceneMedia,
                        fallbackCoverRes = story.coverRes,
                        contentDescription = story.title,
                        isPlaying = playerState.isPlaying,
                        preferVideo = preferVideoClip,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, MatteBlack.copy(alpha = 0.72f))
                                )
                            )
                    )
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MatteBlack.copy(alpha = 0.8f),
                        border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(16.dp)
                    ) {
                        Text(
                            text = "Chapter ${playerState.currentSceneIndex + 1} of $totalScenes • ${currentScene?.title ?: ""}",
                            style = MaterialTheme.typography.labelMedium,
                            color = ChampagneGold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }

                    // Quick Visual Action Overlay (Illustrate / Toggle Video / Gallery)
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        when {
                            activeSceneMedia?.isGeneratingImage == true -> {
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = MatteBlack.copy(alpha = 0.82f),
                                    border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.6f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        CircularProgressIndicator(
                                            color = ChampagneGold,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Illustrating…",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ChampagneGold
                                        )
                                    }
                                }
                            }

                            activeSceneMedia?.hasVideo == true && activeSceneMedia.hasImage -> {
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = MatteBlack.copy(alpha = 0.82f),
                                    border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.65f)),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .clickable { preferVideoClip = !preferVideoClip }
                                        .testTag("player_toggle_video_mode")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.MovieCreation,
                                            contentDescription = null,
                                            tint = ChampagneGold,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = if (preferVideoClip) "MP4 Video" else "Still Art",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ChampagneGold
                                        )
                                    }
                                }
                            }

                            activeSceneMedia?.hasImage != true && onIllustrateCurrentScene != null -> {
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = MatteBlack.copy(alpha = 0.84f),
                                    border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.7f)),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .clickable { onIllustrateCurrentScene(playerState.currentSceneIndex) }
                                        .testTag("player_illustrate_scene_button")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoAwesome,
                                            contentDescription = null,
                                            tint = ChampagneGold,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "Illustrate",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ChampagneGold
                                        )
                                    }
                                }
                            }

                            activeSceneMedia?.hasImage == true &&
                                activeSceneMedia.hasVideo != true &&
                                activeSceneMedia.isGeneratingVideo != true &&
                                onAnimateCurrentScene != null -> {
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = MatteBlack.copy(alpha = 0.84f),
                                    border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.7f)),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .clickable { onAnimateCurrentScene(playerState.currentSceneIndex) }
                                        .testTag("player_animate_scene_button")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.MovieCreation,
                                            contentDescription = null,
                                            tint = ChampagneGold,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "Animate",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ChampagneGold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (activeSceneMedia?.isGeneratingVideo == true) {
                Text(
                    text = activeSceneMedia.videoProgressText ?: "Animating scene clip…",
                    style = MaterialTheme.typography.bodySmall,
                    color = ChampagneGold
                )
            }
            val visualError = activeSceneMedia?.videoError ?: activeSceneMedia?.imageError
            if (!visualError.isNullOrBlank()) {
                Text(
                    text = visualError,
                    style = MaterialTheme.typography.bodySmall,
                    color = CrimsonAlert
                )
            }

            // Title, Description & AI Voice Pill
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "${story.category.displayName.uppercase()} • ${story.language.displayName.uppercase()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MetallicGold
                )
                Text(
                    text = story.title,
                    style = MaterialTheme.typography.headlineLarge,
                    color = WarmWhite
                )
                Text(
                    text = story.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = SoftGrey
                )

                Spacer(modifier = Modifier.height(4.dp))

                // AI Narrator Voice Selector Row
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { showVoiceDialog = true }
                        .testTag("player_voice_selector_button"),
                    shape = RoundedCornerShape(16.dp),
                    color = DarkCharcoal,
                    border = BorderStroke(1.dp, CharcoalBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RecordVoiceOver,
                                contentDescription = stringResource(R.string.cd_voice_select),
                                tint = MetallicGold,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "Voice: ${activeVoice.displayName} (${activeVoice.tone})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = WarmWhite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = playerState.audioStatusText
                                        ?: "AI Narrator • ${story.language.displayName} • Tap to change or preview",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ChampagneGold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Text(
                            text = "Change",
                            style = MaterialTheme.typography.labelMedium,
                            color = MetallicGold,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // TTS Synthesis Loading Indicator
            if (playerState.isLoadingAudio) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("player_audio_loading"),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(50)),
                        color = MetallicGold,
                        trackColor = ElevatedCharcoal
                    )
                    Text(
                        text = playerState.audioStatusText ?: "Preparing AI voice narration…",
                        style = MaterialTheme.typography.bodySmall,
                        color = ChampagneGold
                    )
                }
            }

            // Audio Error Banner with Retry
            if (!playerState.audioError.isNullOrBlank()) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("player_audio_error_card"),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = ElevatedCharcoal),
                    border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.65f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = playerState.audioError,
                            style = MaterialTheme.typography.bodySmall,
                            color = ChampagneGold,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 10.dp)
                        )
                        Button(
                            onClick = onRetryAudio,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MetallicGold,
                                contentColor = MatteBlack
                            ),
                            modifier = Modifier.testTag("player_retry_audio_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Retry", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Interactive Progress Slider with Elapsed & Remaining Time
            Column {
                Slider(
                    value = elapsedMs.toFloat(),
                    onValueChange = { onSeekMs(it.toLong()) },
                    valueRange = 0f..effectiveDurationMs.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = ChampagneGold,
                        activeTrackColor = MetallicGold,
                        inactiveTrackColor = ElevatedCharcoal
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("player_progress_slider")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = formatMs(elapsedMs),
                        style = MaterialTheme.typography.bodySmall,
                        color = ChampagneGold,
                        modifier = Modifier.testTag("player_elapsed_time")
                    )
                    Text(
                        text = "-${formatMs(remainingMs)} remaining • ${formatMs(effectiveDurationMs)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = SoftGrey,
                        modifier = Modifier.testTag("player_remaining_time")
                    )
                }
            }

            // Main Transport Row: Prev Chapter | -10s | Play/Pause | +10s | Next Chapter
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                IconButton(
                    onClick = onPreviousScene,
                    enabled = playerState.currentSceneIndex > 0,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(DarkCharcoal)
                        .testTag("player_prev_scene_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = stringResource(R.string.cd_prev_scene),
                        tint = if (playerState.currentSceneIndex > 0) WarmWhite else MutedGrey,
                        modifier = Modifier.size(28.dp)
                    )
                }

                IconButton(
                    onClick = onRewind10,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(DarkCharcoal)
                        .testTag("player_rewind_10_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Replay10,
                        contentDescription = stringResource(R.string.cd_rewind_10),
                        tint = ChampagneGold,
                        modifier = Modifier.size(26.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(GoldMetallicBrush)
                        .clickable(enabled = !playerState.isLoadingAudio, onClick = handlePlayPauseClick)
                        .testTag("player_play_pause_button"),
                    contentAlignment = Alignment.Center
                ) {
                    if (playerState.isLoadingAudio) {
                        CircularProgressIndicator(
                            color = MatteBlack,
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(30.dp)
                        )
                    } else {
                        Icon(
                            imageVector = if (playerState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = stringResource(R.string.cd_play_pause),
                            tint = MatteBlack,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }

                IconButton(
                    onClick = onForward10,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(DarkCharcoal)
                        .testTag("player_forward_10_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Forward10,
                        contentDescription = stringResource(R.string.cd_forward_10),
                        tint = ChampagneGold,
                        modifier = Modifier.size(26.dp)
                    )
                }

                IconButton(
                    onClick = onNextScene,
                    enabled = playerState.currentSceneIndex < totalScenes - 1,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(DarkCharcoal)
                        .testTag("player_next_scene_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = stringResource(R.string.cd_next_scene),
                        tint = if (playerState.currentSceneIndex < totalScenes - 1) WarmWhite else MutedGrey,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            // Secondary Controls Row: Speed | Volume Slider | Story Text Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(onClick = onCycleSpeed)
                        .testTag("player_speed_button"),
                    shape = RoundedCornerShape(14.dp),
                    color = DarkCharcoal,
                    border = BorderStroke(1.dp, CharcoalBorder)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = null,
                            tint = MetallicGold,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "${playerState.playbackSpeed}x",
                            style = MaterialTheme.typography.labelLarge,
                            color = WarmWhite
                        )
                    }
                }

                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp)),
                    shape = RoundedCornerShape(14.dp),
                    color = DarkCharcoal,
                    border = BorderStroke(1.dp, CharcoalBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                if (playerState.volume > 0.01f) {
                                    preMuteVolume = playerState.volume
                                    onVolumeChange(0f)
                                } else {
                                    onVolumeChange(preMuteVolume.coerceAtLeast(0.5f))
                                }
                            },
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("player_mute_button")
                        ) {
                            Icon(
                                imageVector = if (playerState.volume <= 0.01f) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = stringResource(R.string.cd_volume),
                                tint = ChampagneGold,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Slider(
                            value = playerState.volume,
                            onValueChange = onVolumeChange,
                            valueRange = 0f..1f,
                            colors = SliderDefaults.colors(
                                thumbColor = ChampagneGold,
                                activeTrackColor = MetallicGold,
                                inactiveTrackColor = ElevatedCharcoal
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(32.dp)
                                .testTag("player_volume_slider")
                        )
                    }
                }

                Surface(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(onClick = onToggleStoryText)
                        .testTag("player_text_toggle_button"),
                    shape = RoundedCornerShape(14.dp),
                    color = if (playerState.showStoryText) SubtleGoldTint else DarkCharcoal,
                    border = BorderStroke(
                        1.dp,
                        if (playerState.showStoryText) MetallicGold else CharcoalBorder
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                            contentDescription = null,
                            tint = if (playerState.showStoryText) ChampagneGold else SoftGrey,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (playerState.showStoryText) "Text" else "Show",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (playerState.showStoryText) ChampagneGold else WarmWhite
                        )
                    }
                }
            }

            // Scene / Chapter Selector Strip
            if (story.scenes.size > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    story.scenes.forEachIndexed { index, scene ->
                        val active = index == playerState.currentSceneIndex
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelectScene(index) }
                                .testTag("player_chapter_chip_$index"),
                            shape = RoundedCornerShape(12.dp),
                            color = if (active) SubtleGoldTint else DarkCharcoal,
                            border = BorderStroke(1.dp, if (active) MetallicGold else CharcoalBorder)
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Ch ${scene.sceneNumber}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (active) ChampagneGold else SoftGrey
                                )
                            }
                        }
                    }
                }
            }

            // Expandable Story Text Panel
            AnimatedVisibility(
                visible = playerState.showStoryText,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("player_story_text_card"),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = DarkCharcoal),
                    border = BorderStroke(1.dp, CharcoalBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = currentScene?.title ?: "Story Narrative",
                                style = MaterialTheme.typography.headlineSmall,
                                color = ChampagneGold,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "CH ${playerState.currentSceneIndex + 1}/$totalScenes",
                                style = MaterialTheme.typography.labelSmall,
                                color = MetallicGold
                            )
                        }
                        if (playerState.currentSceneIndex == 0 && story.introduction.isNotBlank()) {
                            Text(
                                text = "INTRODUCTION",
                                style = MaterialTheme.typography.labelSmall,
                                color = MetallicGold
                            )
                            Text(
                                text = story.introduction,
                                style = MaterialTheme.typography.bodyMedium,
                                color = SoftGrey
                            )
                        }
                        if (playerState.currentSceneIndex == 0 && story.plotSummary.isNotBlank()) {
                            Text(
                                text = "PLOT OVERVIEW",
                                style = MaterialTheme.typography.labelSmall,
                                color = MetallicGold
                            )
                            Text(
                                text = story.plotSummary,
                                style = MaterialTheme.typography.bodyMedium,
                                color = SoftGrey
                            )
                        }
                        Text(
                            text = currentScene?.narrativeText ?: "",
                            style = MaterialTheme.typography.bodyLarge,
                            color = WarmWhite
                        )
                        if (playerState.currentSceneIndex == totalScenes - 1 && story.ending.isNotBlank()) {
                            Text(
                                text = "ENDING",
                                style = MaterialTheme.typography.labelSmall,
                                color = MetallicGold
                            )
                            Text(
                                text = story.ending,
                                style = MaterialTheme.typography.bodyMedium,
                                color = ChampagneGold
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showVoiceDialog) {
        VoiceSelectorDialog(
            selectedVoiceId = playerState.selectedVoiceId,
            previewingVoiceId = playerState.previewingVoiceId,
            previewError = playerState.previewError,
            language = story.language,
            onSelectVoice = onSelectVoice,
            onPreviewVoice = onPreviewVoice,
            onStopPreview = onStopPreviewVoice,
            onDismiss = { showVoiceDialog = false }
        )
    }

    if (showEditor && onEditStory != null) {
        StoryEditorDialog(
            story = story,
            onDismiss = { showEditor = false },
            onSaveEdits = { title, intro, plot, scenes, ending ->
                onEditStory(story.id, title, intro, plot, scenes, ending)
                showEditor = false
            }
        )
    }
}

@Composable
private fun FullScreenTheaterPlayer(
    playerState: StoryPlayerState,
    sceneMedia: SceneVisualMedia?,
    preferVideo: Boolean,
    onTogglePlayPause: () -> Unit,
    onRewind10: () -> Unit,
    onForward10: () -> Unit,
    onPreviousScene: () -> Unit,
    onNextScene: () -> Unit,
    onExitFullScreen: () -> Unit
) {
    val story = playerState.activeStory ?: return
    val currentScene = playerState.currentScene
    val effectiveDurationMs = playerState.effectiveDurationMs
    val elapsedMs = playerState.elapsedMsInScene.coerceIn(0L, effectiveDurationMs)
    val remainingMs = (effectiveDurationMs - elapsedMs).coerceAtLeast(0L)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MatteBlack)
            .testTag("player_fullscreen_view")
    ) {
        SceneMediaStage(
            media = sceneMedia,
            fallbackCoverRes = story.coverRes,
            contentDescription = story.title,
            isPlaying = playerState.isPlaying,
            preferVideo = preferVideo,
            showBadge = false,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            MatteBlack.copy(alpha = 0.65f),
                            MatteBlack.copy(alpha = 0.45f),
                            MatteBlack.copy(alpha = 0.94f)
                        )
                    )
                )
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedGoldEqualizer(isPlaying = playerState.isPlaying)
            IconButton(
                onClick = onExitFullScreen,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .background(MatteBlack.copy(alpha = 0.72f))
                    .testTag("player_exit_fullscreen_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.FullscreenExit,
                    contentDescription = stringResource(R.string.cd_fullscreen),
                    tint = ChampagneGold
                )
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "CHAPTER ${playerState.currentSceneIndex + 1} • ${currentScene?.title?.uppercase() ?: ""} • -${formatMs(remainingMs)}",
                style = MaterialTheme.typography.labelSmall,
                color = MetallicGold
            )
            Text(
                text = story.title,
                style = MaterialTheme.typography.headlineLarge,
                color = WarmWhite
            )
            Text(
                text = currentScene?.narrativeText ?: "",
                style = MaterialTheme.typography.bodyLarge,
                color = SoftGrey,
                maxLines = 6,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onPreviousScene,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = stringResource(R.string.cd_prev_scene),
                        tint = WarmWhite,
                        modifier = Modifier.size(30.dp)
                    )
                }
                IconButton(
                    onClick = onRewind10,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Replay10,
                        contentDescription = stringResource(R.string.cd_rewind_10),
                        tint = ChampagneGold,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(GoldMetallicBrush)
                        .clickable(enabled = !playerState.isLoadingAudio, onClick = onTogglePlayPause),
                    contentAlignment = Alignment.Center
                ) {
                    if (playerState.isLoadingAudio) {
                        CircularProgressIndicator(
                            color = MatteBlack,
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(28.dp)
                        )
                    } else {
                        Icon(
                            imageVector = if (playerState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = stringResource(R.string.cd_play_pause),
                            tint = MatteBlack,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }
                IconButton(
                    onClick = onForward10,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Forward10,
                        contentDescription = stringResource(R.string.cd_forward_10),
                        tint = ChampagneGold,
                        modifier = Modifier.size(28.dp)
                    )
                }
                IconButton(
                    onClick = onNextScene,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = stringResource(R.string.cd_next_scene),
                        tint = WarmWhite,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
        }
    }
}

private fun formatMs(totalMs: Long): String {
    val totalSeconds = (totalMs / 1000L).coerceAtLeast(0L)
    val mins = totalSeconds / 60L
    val secs = totalSeconds % 60L
    return String.format(Locale.US, "%d:%02d", mins, secs)
}
