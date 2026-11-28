package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.Story
import com.example.model.StoryCategory
import com.example.model.StoryCreatorFormState
import com.example.model.StoryLanguage
import com.example.model.StoryLength
import com.example.model.StoryMood
import com.example.model.StoryScene
import com.example.ui.components.GoldChoiceChip
import com.example.ui.components.StoryEditorDialog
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StoryCreatorScreen(
    formState: StoryCreatorFormState,
    savedStoryIds: Set<String>,
    favoriteStoryIds: Set<String>,
    onTopicChange: (String) -> Unit,
    onCategorySelect: (StoryCategory) -> Unit,
    onLanguageSelect: (StoryLanguage) -> Unit,
    onLengthSelect: (StoryLength) -> Unit,
    onCharacterChange: (String) -> Unit,
    onMoodSelect: (StoryMood) -> Unit,
    onGenerateClick: () -> Unit,
    onRegenerateClick: () -> Unit,
    onSaveStoryClick: () -> Unit,
    onFavoriteStoryClick: () -> Unit,
    onEditStory: (
        storyId: String,
        title: String,
        introduction: String,
        plotSummary: String,
        scenes: List<StoryScene>,
        ending: String
    ) -> Unit,
    onCopyStatus: (String) -> Unit,
    onOpenInReader: (String) -> Unit,
    onOpenVisualGallery: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val clipboardManager = LocalClipboardManager.current
    var showEditor by remember { mutableStateOf(false) }

    val inspirationPrompts = listOf(
        "A sunken clockwork library beneath Venice",
        "Two strangers trapped in an alpine observatory",
        "एक रहस्यमयी जादुई लालटेन और चाँदनी जंगल"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MatteBlack),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 18.dp)
                .testTag("story_creator_screen"),
            verticalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            // Header
            Column {
                Text(
                    text = "GEMINI STORY STUDIO",
                    style = MaterialTheme.typography.labelSmall,
                    color = MetallicGold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.creator_title),
                    style = MaterialTheme.typography.headlineLarge,
                    color = WarmWhite
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.creator_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SoftGrey
                )
            }

            // Story Topic Input
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.creator_topic_label),
                    style = MaterialTheme.typography.titleMedium,
                    color = ChampagneGold
                )
                OutlinedTextField(
                    value = formState.topic,
                    onValueChange = onTopicChange,
                    enabled = !formState.isGenerating,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("creator_topic_input"),
                    placeholder = {
                        Text(
                            text = stringResource(R.string.creator_topic_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedGrey
                        )
                    },
                    isError = formState.topicError != null,
                    supportingText = formState.topicError?.let { errorMsg ->
                        {
                            Text(
                                text = errorMsg,
                                style = MaterialTheme.typography.bodySmall,
                                color = CrimsonAlert
                            )
                        }
                    },
                    minLines = 3,
                    maxLines = 5,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = DarkCharcoal,
                        unfocusedContainerColor = DarkCharcoal,
                        disabledContainerColor = DarkCharcoal,
                        focusedBorderColor = MetallicGold,
                        unfocusedBorderColor = CharcoalBorder,
                        errorBorderColor = CrimsonAlert,
                        focusedTextColor = WarmWhite,
                        unfocusedTextColor = WarmWhite,
                        disabledTextColor = SoftGrey,
                        cursorColor = MetallicGold
                    )
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    inspirationPrompts.forEach { idea ->
                        Surface(
                            modifier = Modifier.clickable(enabled = !formState.isGenerating) {
                                onTopicChange(idea)
                            },
                            shape = RoundedCornerShape(50),
                            color = ElevatedCharcoal,
                            border = BorderStroke(1.dp, CharcoalBorder)
                        ) {
                            Text(
                                text = "+ $idea",
                                style = MaterialTheme.typography.bodySmall,
                                color = SoftGrey,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            }

            // Main Character Input
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.creator_character_label),
                    style = MaterialTheme.typography.titleMedium,
                    color = ChampagneGold
                )
                OutlinedTextField(
                    value = formState.mainCharacter,
                    onValueChange = onCharacterChange,
                    enabled = !formState.isGenerating,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("creator_character_input"),
                    placeholder = {
                        Text(
                            text = stringResource(R.string.creator_character_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedGrey
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Person,
                            contentDescription = null,
                            tint = MetallicGold
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = DarkCharcoal,
                        unfocusedContainerColor = DarkCharcoal,
                        disabledContainerColor = DarkCharcoal,
                        focusedBorderColor = MetallicGold,
                        unfocusedBorderColor = CharcoalBorder,
                        focusedTextColor = WarmWhite,
                        unfocusedTextColor = WarmWhite,
                        disabledTextColor = SoftGrey,
                        cursorColor = MetallicGold
                    )
                )
            }

            // Story Category Selection
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Story Category",
                    style = MaterialTheme.typography.titleMedium,
                    color = ChampagneGold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StoryCategory.entries.forEach { category ->
                        GoldChoiceChip(
                            label = category.displayName,
                            selected = formState.selectedCategory == category,
                            onClick = { if (!formState.isGenerating) onCategorySelect(category) },
                            modifier = Modifier.testTag("category_chip_${category.name}")
                        )
                    }
                }
            }

            // Story Mood Selection
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Story Mood",
                    style = MaterialTheme.typography.titleMedium,
                    color = ChampagneGold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StoryMood.entries.forEach { mood ->
                        GoldChoiceChip(
                            label = mood.displayName,
                            selected = formState.selectedMood == mood,
                            onClick = { if (!formState.isGenerating) onMoodSelect(mood) },
                            modifier = Modifier.testTag("mood_chip_${mood.name}")
                        )
                    }
                }
            }

            // Story Length Selection
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Timer,
                        contentDescription = null,
                        tint = MetallicGold,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Story Length",
                        style = MaterialTheme.typography.titleMedium,
                        color = ChampagneGold
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StoryLength.entries.forEach { length ->
                        GoldChoiceChip(
                            label = length.label,
                            subLabel = length.durationHint,
                            selected = formState.selectedLength == length,
                            onClick = { if (!formState.isGenerating) onLengthSelect(length) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("length_chip_${length.name}")
                        )
                    }
                }
            }

            // Language Selection
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Language,
                        contentDescription = null,
                        tint = MetallicGold,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Preferred Language",
                        style = MaterialTheme.typography.titleMedium,
                        color = ChampagneGold
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StoryLanguage.entries.forEach { language ->
                        GoldChoiceChip(
                            label = language.displayName,
                            subLabel = language.nativeLabel,
                            selected = formState.selectedLanguage == language,
                            onClick = { if (!formState.isGenerating) onLanguageSelect(language) },
                            modifier = Modifier.testTag("language_chip_${language.name}")
                        )
                    }
                }
            }

            // Error Card
            AnimatedVisibility(visible = formState.generationError != null) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = CrimsonAlert.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("creator_error_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = CrimsonAlert
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = formState.generationError.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = WarmWhite
                        )
                    }
                }
            }

            // Generate Story Primary Button (prevents duplicate concurrent clicks)
            Button(
                onClick = onGenerateClick,
                enabled = !formState.isGenerating,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("creator_generate_button"),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MetallicGold,
                    contentColor = MatteBlack,
                    disabledContainerColor = MetallicGold.copy(alpha = 0.55f),
                    disabledContentColor = MatteBlack
                ),
                contentPadding = PaddingValues(horizontal = 24.dp)
            ) {
                if (formState.isGenerating) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .size(20.dp)
                            .testTag("creator_loading_indicator"),
                        color = MatteBlack,
                        strokeWidth = 2.5.dp
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Crafting Your World…",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.creator_generate_btn),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Status Message Feedback (Saved, Copied, Edited, Favorited)
            AnimatedVisibility(visible = formState.statusMessage != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = SubtleGoldTint,
                    border = BorderStroke(1.dp, GoldBorderGlow),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("creator_status_banner")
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
                            text = formState.statusMessage.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = ChampagneGold
                        )
                    }
                }
            }

            // Generated Story Display & Full Story Action Controls
            formState.generatedStory?.let { generated ->
                val isSaved = generated.id in savedStoryIds && !generated.id.startsWith("local_")
                val isFavorite = generated.id in favoriteStoryIds && !generated.id.startsWith("local_")

                GeneratedStoryPreviewCard(
                    story = generated,
                    isGenerating = formState.isGenerating,
                    isSaved = isSaved,
                    isFavorite = isFavorite,
                    onRegenerate = onRegenerateClick,
                    onEdit = { showEditor = true },
                    onSave = onSaveStoryClick,
                    onFavorite = onFavoriteStoryClick,
                    onCopy = {
                        clipboardManager.setText(AnnotatedString(generated.fullFormattedText()))
                        onCopyStatus("Story copied to clipboard")
                    },
                    onOpenReader = { onOpenInReader(generated.id) },
                    onOpenGallery = onOpenVisualGallery?.let { cb -> { cb(generated.id) } }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    val editingStory = formState.generatedStory
    if (showEditor && editingStory != null) {
        StoryEditorDialog(
            story = editingStory,
            onDismiss = { showEditor = false },
            onSaveEdits = { title, intro, plot, scenes, ending ->
                onEditStory(editingStory.id, title, intro, plot, scenes, ending)
                showEditor = false
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GeneratedStoryPreviewCard(
    story: Story,
    isGenerating: Boolean,
    isSaved: Boolean,
    isFavorite: Boolean,
    onRegenerate: () -> Unit,
    onEdit: () -> Unit,
    onSave: () -> Unit,
    onFavorite: () -> Unit,
    onCopy: () -> Unit,
    onOpenReader: () -> Unit,
    onOpenGallery: (() -> Unit)? = null
) {
    val dateText = remember(story.createdAtMillis) {
        SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(story.createdAtMillis))
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("generated_story_card"),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = DarkCharcoal),
        border = BorderStroke(1.dp, GoldBorderGlow)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "GENERATED STORY • ${story.category.displayName.uppercase()} • ${story.language.displayName.uppercase()} • $dateText",
                style = MaterialTheme.typography.labelSmall,
                color = MetallicGold
            )

            Text(
                text = story.title,
                style = MaterialTheme.typography.headlineMedium,
                color = ChampagneGold,
                modifier = Modifier.testTag("generated_story_title")
            )

            Text(
                text = "Mood: ${story.mood.displayName} • Lead: ${story.mainCharacter} • ${story.durationMinutes} min",
                style = MaterialTheme.typography.bodySmall,
                color = SoftGrey
            )

            // Action Controls Bar: Regenerate, Edit, Save, Favorite, Copy
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onRegenerate,
                    enabled = !isGenerating,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MetallicGold),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ChampagneGold),
                    modifier = Modifier.testTag("action_regenerate_button")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Regenerate")
                }

                OutlinedButton(
                    onClick = onEdit,
                    enabled = !isGenerating,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, CharcoalBorder),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = WarmWhite),
                    modifier = Modifier.testTag("action_edit_button")
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Edit")
                }

                Button(
                    onClick = onSave,
                    enabled = !isGenerating,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isSaved) ElevatedCharcoal else MetallicGold,
                        contentColor = if (isSaved) ChampagneGold else MatteBlack
                    ),
                    border = if (isSaved) BorderStroke(1.dp, MetallicGold) else null,
                    modifier = Modifier.testTag("action_save_button")
                ) {
                    Icon(
                        imageVector = if (isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isSaved) "Saved" else "Save Story", fontWeight = FontWeight.SemiBold)
                }

                OutlinedButton(
                    onClick = onFavorite,
                    enabled = !isGenerating,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (isFavorite) MetallicGold else CharcoalBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (isFavorite) SubtleGoldTint else DarkCharcoal,
                        contentColor = if (isFavorite) ChampagneGold else WarmWhite
                    ),
                    modifier = Modifier.testTag("action_favorite_button")
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isFavorite) "Favorited" else "Favorite")
                }

                OutlinedButton(
                    onClick = onCopy,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, CharcoalBorder),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = WarmWhite),
                    modifier = Modifier.testTag("action_copy_button")
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Copy")
                }
            }

            HorizontalDivider(color = CharcoalBorder)

            // Introduction
            if (story.introduction.isNotBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "INTRODUCTION",
                        style = MaterialTheme.typography.labelSmall,
                        color = MetallicGold
                    )
                    Text(
                        text = story.introduction,
                        style = MaterialTheme.typography.bodyLarge,
                        color = WarmWhite
                    )
                }
            }

            // Plot Overview
            if (story.plotSummary.isNotBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
            }

            // Chapters / Scenes
            story.scenes.forEach { scene ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = ElevatedCharcoal,
                    border = BorderStroke(1.dp, CharcoalBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "CHAPTER ${scene.sceneNumber} • ${scene.title.uppercase()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = ChampagneGold
                        )
                        Text(
                            text = scene.narrativeText,
                            style = MaterialTheme.typography.bodyLarge,
                            color = WarmWhite
                        )
                    }
                }
            }

            // Meaningful Ending
            if (story.ending.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = SubtleGoldTint,
                    border = BorderStroke(1.dp, GoldBorderGlow)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "ENDING",
                            style = MaterialTheme.typography.labelSmall,
                            color = MetallicGold
                        )
                        Text(
                            text = story.ending,
                            style = MaterialTheme.typography.bodyLarge,
                            color = WarmWhite
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onOpenReader,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("open_generated_reader_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElevatedCharcoal,
                        contentColor = ChampagneGold
                    ),
                    border = BorderStroke(1.dp, GoldBorderGlow)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Story Reader", fontWeight = FontWeight.SemiBold)
                }

                if (onOpenGallery != null) {
                    Button(
                        onClick = onOpenGallery,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("open_generated_gallery_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MetallicGold,
                            contentColor = MatteBlack
                        )
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Visual Gallery", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
