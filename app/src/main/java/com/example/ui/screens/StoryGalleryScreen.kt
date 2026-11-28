package com.example.ui.screens

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FaceRetouchingNatural
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.model.Story
import com.example.model.StoryScene
import com.example.ui.components.SceneMediaStage
import com.example.ui.components.SceneVideoSurface
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.DarkCharcoal
import com.example.ui.theme.ElevatedCharcoal
import com.example.ui.theme.EmeraldMuted
import com.example.ui.theme.GoldBorderGlow
import com.example.ui.theme.MatteBlack
import com.example.ui.theme.MetallicGold
import com.example.ui.theme.MutedGrey
import com.example.ui.theme.SoftGrey
import com.example.ui.theme.SubtleGoldTint
import com.example.ui.theme.WarmWhite
import com.example.visuals.CharacterVisualSheet
import com.example.visuals.GalleryImageExporter
import com.example.visuals.SceneVisualMedia
import com.example.visuals.StoryVisualState
import com.example.visuals.VisualSceneSpec
import java.io.File
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StoryGalleryScreen(
    story: Story?,
    visualState: StoryVisualState?,
    onBack: () -> Unit,
    onEnsureVisualPlan: (String) -> Unit,
    onGenerateAllImages: (String) -> Unit,
    onGenerateSceneImage: (storyId: String, sceneIndex: Int, forceRegenerate: Boolean) -> Unit,
    onAnimateScene: (storyId: String, sceneIndex: Int) -> Unit,
    onStatusMessage: (storyId: String, message: String?) -> Unit
) {
    BackHandler(onBack = onBack)

    if (story == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MatteBlack)
                .statusBarsPadding(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Select a story to view its visual gallery.",
                style = MaterialTheme.typography.bodyLarge,
                color = SoftGrey
            )
        }
        return
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val orderedScenes = remember(story.id, story.scenes) { story.scenes.sortedBy { it.sceneNumber } }

    var fullScreenIndex by remember { mutableIntStateOf(-1) }
    var pendingSafSourceFile by remember { mutableStateOf<File?>(null) }

    val safCreateLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/png")
    ) { uri ->
        val file = pendingSafSourceFile
        pendingSafSourceFile = null
        if (uri != null && file != null) {
            scope.launch {
                val res = GalleryImageExporter.copyImageToDocumentUri(context, file, uri)
                onStatusMessage(
                    story.id,
                    res.getOrElse { it.localizedMessage ?: "Failed to export image." }
                )
            }
        }
    }

    val saveSceneImage: (Int) -> Unit = { sceneIndex ->
        val path = visualState?.sceneMediaByIndex?.get(sceneIndex)?.imagePath
        val file = path?.let { File(it) }
        if (file == null || !file.exists()) {
            onStatusMessage(story.id, "Generate this scene's illustration before saving.")
        } else {
            val fileName = "${story.title}_Scene_${sceneIndex + 1}"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                scope.launch {
                    val res = GalleryImageExporter.saveSceneImageToMediaStore(
                        context = context,
                        sourceImageFile = file,
                        suggestedFileName = fileName
                    )
                    onStatusMessage(
                        story.id,
                        res.getOrElse { it.localizedMessage ?: "Failed to save image." }
                    )
                }
            } else {
                pendingSafSourceFile = file
                safCreateLauncher.launch("$fileName.png")
            }
        }
    }

    LaunchedEffect(story.id) {
        if (visualState?.plan == null && visualState?.isAnalyzingScenes != true) {
            onEnsureVisualPlan(story.id)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MatteBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("story_gallery_screen"),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 820.dp)
        ) {
            // Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(CircleShape)
                        .background(DarkCharcoal)
                        .testTag("gallery_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = WarmWhite
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.gallery_title).uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MetallicGold
                    )
                    Text(
                        text = story.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = WarmWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                val isBatchBusy = visualState?.isBatchGeneratingImages == true ||
                    visualState?.isAnalyzingScenes == true
                Button(
                    onClick = { onGenerateAllImages(story.id) },
                    enabled = !isBatchBusy && orderedScenes.isNotEmpty(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MetallicGold,
                        contentColor = MatteBlack,
                        disabledContainerColor = MetallicGold.copy(alpha = 0.45f),
                        disabledContentColor = MatteBlack
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("gallery_generate_all_button")
                ) {
                    if (isBatchBusy) {
                        CircularProgressIndicator(
                            color = MatteBlack,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Working…", fontWeight = FontWeight.Bold)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Illustrate All", fontWeight = FontWeight.Bold)
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Status & Progress Banners
                if (visualState?.isAnalyzingScenes == true || visualState?.isBatchGeneratingImages == true) {
                    item(key = "batch_progress") {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = DarkCharcoal),
                            border = BorderStroke(1.dp, GoldBorderGlow),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = visualState.galleryStatusMessage
                                        ?: if (visualState.isAnalyzingScenes) {
                                            "Breaking story into visual scenes & character blueprint…"
                                        } else {
                                            "Generating scene ${visualState.batchProgressCurrent} of ${visualState.batchProgressTotal}…"
                                        },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = ChampagneGold
                                )
                                val progress = if (visualState.batchProgressTotal > 0 && visualState.isBatchGeneratingImages) {
                                    (visualState.batchProgressCurrent.toFloat() / visualState.batchProgressTotal.toFloat()).coerceIn(0f, 1f)
                                } else {
                                    null
                                }
                                if (progress != null) {
                                    LinearProgressIndicator(
                                        progress = { progress },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(50)),
                                        color = MetallicGold,
                                        trackColor = ElevatedCharcoal
                                    )
                                } else {
                                    LinearProgressIndicator(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(50)),
                                        color = MetallicGold,
                                        trackColor = ElevatedCharcoal
                                    )
                                }
                            }
                        }
                    }
                }

                val analysisErr = visualState?.analysisError
                if (!analysisErr.isNullOrBlank()) {
                    item(key = "analysis_error") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = CrimsonAlert.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.55f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = null,
                                        tint = CrimsonAlert
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = analysisErr,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = WarmWhite
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                OutlinedButton(
                                    onClick = { onEnsureVisualPlan(story.id) },
                                    border = BorderStroke(1.dp, MetallicGold),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ChampagneGold)
                                ) {
                                    Text("Retry")
                                }
                            }
                        }
                    }
                }

                val statusMsg = visualState?.galleryStatusMessage
                if (!statusMsg.isNullOrBlank() &&
                    visualState.isBatchGeneratingImages != true &&
                    visualState.isAnalyzingScenes != true
                ) {
                    item(key = "status_banner") {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = SubtleGoldTint,
                            border = BorderStroke(1.dp, GoldBorderGlow),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("gallery_status_banner")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = EmeraldMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = statusMsg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ChampagneGold
                                )
                            }
                        }
                    }
                }

                // Character Consistency Sheet Card
                visualState?.plan?.characterSheet?.let { sheet ->
                    item(key = "character_sheet") {
                        CharacterBlueprintCard(sheet = sheet)
                    }
                }

                // Scene Cards
                itemsIndexed(
                    items = orderedScenes,
                    key = { _, scene -> "${story.id}_scene_${scene.sceneNumber}" }
                ) { index, scene ->
                    val spec = visualState?.plan?.sceneSpecs?.getOrNull(index)
                    val media = visualState?.sceneMediaByIndex?.get(index)
                    SceneGalleryCard(
                        sceneIndex = index,
                        scene = scene,
                        spec = spec,
                        media = media,
                        onOpenFullScreen = { fullScreenIndex = index },
                        onGenerateImage = { forceRegen ->
                            onGenerateSceneImage(story.id, index, forceRegen)
                        },
                        onAnimateScene = { onAnimateScene(story.id, index) },
                        onSaveImage = { saveSceneImage(index) }
                    )
                }
            }
        }
    }

    if (fullScreenIndex in orderedScenes.indices) {
        val currentScene = orderedScenes[fullScreenIndex]
        val currentSpec = visualState?.plan?.sceneSpecs?.getOrNull(fullScreenIndex)
        val currentMedia = visualState?.sceneMediaByIndex?.get(fullScreenIndex)
        FullScreenGalleryViewerDialog(
            story = story,
            sceneIndex = fullScreenIndex,
            totalScenes = orderedScenes.size,
            scene = currentScene,
            spec = currentSpec,
            media = currentMedia,
            onPrevious = {
                if (fullScreenIndex > 0) fullScreenIndex--
            },
            onNext = {
                if (fullScreenIndex < orderedScenes.lastIndex) fullScreenIndex++
            },
            onSaveImage = { saveSceneImage(fullScreenIndex) },
            onGenerateImage = { force ->
                onGenerateSceneImage(story.id, fullScreenIndex, force)
            },
            onAnimateScene = { onAnimateScene(story.id, fullScreenIndex) },
            onDismiss = { fullScreenIndex = -1 }
        )
    }
}

@Composable
private fun CharacterBlueprintCard(sheet: CharacterVisualSheet) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("gallery_character_sheet_card"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = DarkCharcoal),
        border = BorderStroke(1.dp, GoldBorderGlow)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.FaceRetouchingNatural,
                    contentDescription = null,
                    tint = MetallicGold,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "CHARACTER CONSISTENCY SHEET • ${sheet.characterName.uppercase()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = ChampagneGold
                )
            }
            Text(
                text = sheet.physicalAppearance,
                style = MaterialTheme.typography.bodyMedium,
                color = WarmWhite
            )
            Text(
                text = "Wardrobe & Props: ${sheet.wardrobeAndProps}",
                style = MaterialTheme.typography.bodySmall,
                color = SoftGrey
            )
            Text(
                text = "Art Direction: ${sheet.artStyle} • ${sheet.colorPalette}",
                style = MaterialTheme.typography.bodySmall,
                color = ChampagneGold
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SceneGalleryCard(
    sceneIndex: Int,
    scene: StoryScene,
    spec: VisualSceneSpec?,
    media: SceneVisualMedia?,
    onOpenFullScreen: () -> Unit,
    onGenerateImage: (forceRegenerate: Boolean) -> Unit,
    onAnimateScene: () -> Unit,
    onSaveImage: () -> Unit
) {
    val validImagePath = media?.imagePath?.takeIf { File(it).exists() }
    val validVideoPath = media?.videoPath?.takeIf { File(it).exists() }
    val hasImage = validImagePath != null
    val hasVideo = validVideoPath != null
    val isBusyImage = media?.isGeneratingImage == true
    val isBusyVideo = media?.isGeneratingVideo == true

    var previewVideoActive by remember(hasVideo, validVideoPath) { mutableStateOf(hasVideo) }
    var isVideoPlaying by remember(hasVideo, validVideoPath) { mutableStateOf(hasVideo) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("gallery_scene_card_$sceneIndex"),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = DarkCharcoal),
        border = BorderStroke(1.dp, if (hasVideo || hasImage) GoldBorderGlow else CharcoalBorder)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "SCENE ${scene.sceneNumber}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MetallicGold
                    )
                    Text(
                        text = spec?.title?.ifBlank { scene.title } ?: scene.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = WarmWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onOpenFullScreen,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(CircleShape)
                        .background(ElevatedCharcoal)
                        .testTag("gallery_fullscreen_btn_$sceneIndex")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Fullscreen,
                        contentDescription = stringResource(R.string.cd_fullscreen),
                        tint = ChampagneGold
                    )
                }
            }

            // 16:9 Scene Artwork / Real MP4 Clip Stage
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MatteBlack)
                    .clickable(onClick = onOpenFullScreen),
                contentAlignment = Alignment.Center
            ) {
                when {
                    validVideoPath != null && previewVideoActive -> {
                        SceneVideoSurface(
                            videoPath = validVideoPath,
                            shouldPlay = isVideoPlaying,
                            modifier = Modifier.fillMaxSize()
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MatteBlack.copy(alpha = 0.78f),
                            border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(10.dp)
                                .clip(RoundedCornerShape(50))
                                .clickable { isVideoPlaying = !isVideoPlaying }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (isVideoPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = stringResource(R.string.cd_play_pause),
                                    tint = ChampagneGold,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (isVideoPlaying) "Pause Clip" else "Play Clip",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ChampagneGold
                                )
                            }
                        }
                    }

                    validImagePath != null -> {
                        AsyncImage(
                            model = ImageRequest.Builder(LocalContext.current)
                                .data(File(validImagePath))
                                .crossfade(true)
                                .build(),
                            contentDescription = spec?.title ?: scene.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    else -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(20.dp)
                        ) {
                            if (isBusyImage) {
                                CircularProgressIndicator(
                                    color = MetallicGold,
                                    strokeWidth = 3.dp,
                                    modifier = Modifier.size(28.dp)
                                )
                                Text(
                                    text = "Illustrating Scene ${scene.sceneNumber}…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ChampagneGold
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Image,
                                    contentDescription = null,
                                    tint = MutedGrey,
                                    modifier = Modifier.size(34.dp)
                                )
                                Text(
                                    text = "No illustration generated yet",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SoftGrey
                                )
                            }
                        }
                    }
                }
            }

            // Status Badges Row
            if (hasImage || hasVideo) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (hasImage) {
                        StatusChip(
                            label = if (media.usedCharacterReference) {
                                "Character Reference Locked"
                            } else {
                                "Scene Illustration Ready"
                            }
                        )
                    }
                    if (hasVideo) {
                        StatusChip(label = "Real MP4 Clip")
                        if (hasImage) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = ElevatedCharcoal,
                                border = BorderStroke(1.dp, CharcoalBorder),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable { previewVideoActive = !previewVideoActive }
                            ) {
                                Text(
                                    text = if (previewVideoActive) "Switch to Still" else "Switch to MP4",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ChampagneGold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Visual Description
            Text(
                text = spec?.visualSummary?.ifBlank { scene.narrativeText.take(150) }
                    ?: scene.narrativeText.take(150),
                style = MaterialTheme.typography.bodySmall,
                color = SoftGrey,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )

            // Live AI Video Progress / Errors (never fake animation)
            if (isBusyVideo) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(50)),
                        color = MetallicGold,
                        trackColor = ElevatedCharcoal
                    )
                    Text(
                        text = media.videoProgressText ?: "Rendering AI video clip…",
                        style = MaterialTheme.typography.bodySmall,
                        color = ChampagneGold,
                        modifier = Modifier.testTag("gallery_video_progress_$sceneIndex")
                    )
                }
            }

            val imgErr = media?.imageError
            if (!imgErr.isNullOrBlank()) {
                Text(
                    text = imgErr,
                    style = MaterialTheme.typography.bodySmall,
                    color = CrimsonAlert,
                    modifier = Modifier.testTag("gallery_image_error_$sceneIndex")
                )
            }
            val vidErr = media?.videoError
            if (!vidErr.isNullOrBlank()) {
                Text(
                    text = vidErr,
                    style = MaterialTheme.typography.bodySmall,
                    color = CrimsonAlert,
                    modifier = Modifier.testTag("gallery_video_error_$sceneIndex")
                )
            }

            // Scene Actions
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { onGenerateImage(hasImage) },
                    enabled = !isBusyImage && !isBusyVideo,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (hasImage) ElevatedCharcoal else MetallicGold,
                        contentColor = if (hasImage) ChampagneGold else MatteBlack
                    ),
                    border = if (hasImage) BorderStroke(1.dp, CharcoalBorder) else null,
                    modifier = Modifier.testTag("gallery_generate_scene_btn_$sceneIndex")
                ) {
                    Icon(
                        imageVector = if (hasImage) Icons.Rounded.Refresh else Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (hasImage) "Regenerate" else "Illustrate Scene",
                        fontWeight = FontWeight.SemiBold
                    )
                }

                OutlinedButton(
                    onClick = onAnimateScene,
                    enabled = !isBusyVideo && !isBusyImage && !hasVideo,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (hasVideo) EmeraldMuted else MetallicGold.copy(alpha = 0.7f)
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = if (hasVideo) EmeraldMuted else ChampagneGold
                    ),
                    modifier = Modifier.testTag("gallery_animate_scene_btn_$sceneIndex")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MovieCreation,
                        contentDescription = stringResource(R.string.cd_animate_scene),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = when {
                            isBusyVideo -> "Animating…"
                            hasVideo -> "Animated"
                            else -> "Animate Clip"
                        }
                    )
                }

                if (hasImage) {
                    OutlinedButton(
                        onClick = onSaveImage,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, CharcoalBorder),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = WarmWhite),
                        modifier = Modifier.testTag("gallery_save_image_btn_$sceneIndex")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = stringResource(R.string.cd_save_image),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save Image")
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusChip(label: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = SubtleGoldTint,
        border = BorderStroke(1.dp, GoldBorderGlow)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = ChampagneGold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun FullScreenGalleryViewerDialog(
    story: Story,
    sceneIndex: Int,
    totalScenes: Int,
    scene: StoryScene,
    spec: VisualSceneSpec?,
    media: SceneVisualMedia?,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSaveImage: () -> Unit,
    onGenerateImage: (forceRegenerate: Boolean) -> Unit,
    onAnimateScene: () -> Unit,
    onDismiss: () -> Unit
) {
    val hasImage = media?.hasImage == true && media.imagePath != null && File(media.imagePath).exists()
    val hasVideo = media?.hasVideo == true && media.videoPath != null && File(media.videoPath).exists()
    var preferVideo by remember(sceneIndex, hasVideo) { mutableStateOf(hasVideo) }
    var isVideoPlaying by remember(sceneIndex, hasVideo) { mutableStateOf(true) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MatteBlack)
                .statusBarsPadding()
                .navigationBarsPadding()
                .testTag("gallery_fullscreen_dialog")
        ) {
            SceneMediaStage(
                media = media,
                fallbackCoverRes = story.coverRes,
                contentDescription = spec?.title ?: scene.title,
                isPlaying = isVideoPlaying,
                preferVideo = preferVideo,
                modifier = Modifier
                    .fillMaxSize()
                    .align(Alignment.Center)
            )

            // Top Overlay
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(MatteBlack.copy(alpha = 0.65f))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "SCENE ${sceneIndex + 1} OF $totalScenes",
                        style = MaterialTheme.typography.labelSmall,
                        color = MetallicGold
                    )
                    Text(
                        text = spec?.title?.ifBlank { scene.title } ?: scene.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = WarmWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (hasVideo && hasImage) {
                    OutlinedButton(
                        onClick = { preferVideo = !preferVideo },
                        border = BorderStroke(1.dp, MetallicGold),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = ChampagneGold)
                    ) {
                        Text(if (preferVideo) "View Image" else "Play Video")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(CircleShape)
                        .background(DarkCharcoal)
                        .testTag("gallery_fullscreen_close")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = WarmWhite
                    )
                }
            }

            // Bottom Overlay Controls
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(MatteBlack.copy(alpha = 0.82f))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = spec?.visualSummary?.ifBlank { scene.narrativeText } ?: scene.narrativeText,
                    style = MaterialTheme.typography.bodySmall,
                    color = SoftGrey,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )

                if (media?.isGeneratingVideo == true) {
                    Text(
                        text = media.videoProgressText ?: "Rendering AI video clip…",
                        style = MaterialTheme.typography.bodySmall,
                        color = ChampagneGold
                    )
                }
                val fsVideoErr = media?.videoError
                if (!fsVideoErr.isNullOrBlank()) {
                    Text(
                        text = fsVideoErr,
                        style = MaterialTheme.typography.bodySmall,
                        color = CrimsonAlert
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onPrevious,
                        enabled = sceneIndex > 0,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(DarkCharcoal)
                            .testTag("gallery_fullscreen_prev")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = stringResource(R.string.cd_prev_scene),
                            tint = if (sceneIndex > 0) WarmWhite else MutedGrey
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (hasVideo && preferVideo) {
                            Button(
                                onClick = { isVideoPlaying = !isVideoPlaying },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MetallicGold,
                                    contentColor = MatteBlack
                                )
                            ) {
                                Icon(
                                    imageVector = if (isVideoPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (isVideoPlaying) "Pause" else "Play")
                            }
                        } else if (!hasImage) {
                            Button(
                                onClick = { onGenerateImage(false) },
                                enabled = media?.isGeneratingImage != true,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MetallicGold,
                                    contentColor = MatteBlack
                                )
                            ) {
                                Text(if (media?.isGeneratingImage == true) "Generating…" else "Illustrate")
                            }
                        }

                        if (!hasVideo && media?.isGeneratingVideo != true) {
                            OutlinedButton(
                                onClick = onAnimateScene,
                                border = BorderStroke(1.dp, MetallicGold),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = ChampagneGold)
                            ) {
                                Text("Animate")
                            }
                        }

                        if (hasImage) {
                            IconButton(
                                onClick = onSaveImage,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(DarkCharcoal)
                                    .testTag("gallery_fullscreen_save")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = stringResource(R.string.cd_save_image),
                                    tint = ChampagneGold
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = onNext,
                        enabled = sceneIndex < totalScenes - 1,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(DarkCharcoal)
                            .testTag("gallery_fullscreen_next")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = stringResource(R.string.cd_next_scene),
                            tint = if (sceneIndex < totalScenes - 1) WarmWhite else MutedGrey
                        )
                    }
                }
            }
        }
    }
}
