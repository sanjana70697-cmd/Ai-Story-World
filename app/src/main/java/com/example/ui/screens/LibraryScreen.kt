package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.LibraryFilter
import com.example.model.Story
import com.example.model.StoryScene
import com.example.ui.components.CategorySectionHeader
import com.example.ui.components.CompactStoryListCard
import com.example.ui.components.ContinueListeningCard
import com.example.ui.components.GoldChoiceChip
import com.example.ui.components.StoryEditorDialog
import com.example.ui.state.StoryWorldUiState
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.DarkCharcoal
import com.example.ui.theme.MatteBlack
import com.example.ui.theme.MetallicGold
import com.example.ui.theme.SoftGrey
import com.example.ui.theme.WarmWhite

@Composable
fun LibraryScreen(
    uiState: StoryWorldUiState,
    onFilterSelected: (LibraryFilter) -> Unit,
    onStoryClick: (String) -> Unit,
    onToggleSave: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onEditStory: (
        storyId: String,
        title: String,
        introduction: String,
        plotSummary: String,
        scenes: List<StoryScene>,
        ending: String
    ) -> Unit = { _, _, _, _, _, _ -> },
    onDeleteStory: (String) -> Unit = {},
    onLoadMoreStories: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val savedStories = uiState.stories.filter { it.id in uiState.savedStoryIds }
    val recentStories = uiState.recentlyPlayedIds.mapNotNull { id ->
        uiState.stories.firstOrNull { it.id == id }
    }
    val createdStories = uiState.recentlyCreatedStories
    val favoriteStories = uiState.stories.filter { it.id in uiState.favoriteStoryIds }
    val continueListeningStories = uiState.continueListeningStories

    var storyPendingEdit by remember { mutableStateOf<Story?>(null) }
    var storyPendingDelete by remember { mutableStateOf<Story?>(null) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MatteBlack),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp)
                .testTag("library_screen"),
            contentPadding = PaddingValues(top = 18.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            item(key = "library_header") {
                Column(modifier = Modifier.padding(horizontal = 20.dp)) {
                    Text(
                        text = "PERSONAL ARCHIVE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MetallicGold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.library_title),
                        style = MaterialTheme.typography.headlineLarge,
                        color = WarmWhite
                    )
                }
            }

            item(key = "library_filters") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(LibraryFilter.entries, key = { it.name }) { filter ->
                        GoldChoiceChip(
                            label = filter.label,
                            selected = uiState.selectedLibraryFilter == filter,
                            onClick = { onFilterSelected(filter) },
                            modifier = Modifier.testTag("library_filter_${filter.name}")
                        )
                    }
                }
            }

            val showAll = uiState.selectedLibraryFilter == LibraryFilter.ALL

            if (showAll || uiState.selectedLibraryFilter == LibraryFilter.CONTINUE_LISTENING) {
                item(key = "hdr_continue") {
                    CategorySectionHeader(
                        title = stringResource(R.string.library_continue_listening),
                        subtitle = "${continueListeningStories.size} IN PROGRESS"
                    )
                }
                if (continueListeningStories.isEmpty()) {
                    item(key = "empty_continue") {
                        LibraryEmptyCard("Stories you pause mid-narration will stay synced here across devices.")
                    }
                } else {
                    item(key = "continue_carousel") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            items(continueListeningStories, key = { "lib_cont_${it.id}" }) { story ->
                                ContinueListeningCard(
                                    story = story,
                                    onClick = { onStoryClick(story.id) }
                                )
                            }
                        }
                    }
                }
            }

            if (showAll || uiState.selectedLibraryFilter == LibraryFilter.CREATED) {
                item(key = "hdr_created") {
                    CategorySectionHeader(
                        title = stringResource(R.string.library_created),
                        subtitle = "${createdStories.size} MY STORIES"
                    )
                }
                if (createdStories.isEmpty()) {
                    item(key = "empty_created") {
                        LibraryEmptyCard("Use the Create tab to craft your first story blueprint.")
                    }
                } else {
                    items(createdStories, key = { "created_${it.id}" }) { story ->
                        LibraryStoryItem(
                            story = story,
                            uiState = uiState,
                            onStoryClick = onStoryClick,
                            onToggleSave = onToggleSave,
                            onToggleFavorite = onToggleFavorite,
                            onEdit = { storyPendingEdit = story },
                            onDelete = { storyPendingDelete = story }
                        )
                    }
                }
            }

            if (showAll || uiState.selectedLibraryFilter == LibraryFilter.SAVED) {
                item(key = "hdr_saved") {
                    CategorySectionHeader(
                        title = stringResource(R.string.library_saved),
                        subtitle = "${savedStories.size} STORIES"
                    )
                }
                if (savedStories.isEmpty()) {
                    item(key = "empty_saved") {
                        LibraryEmptyCard("Bookmark stories from Home to keep them ready here.")
                    }
                } else {
                    items(savedStories, key = { "saved_${it.id}" }) { story ->
                        LibraryStoryItem(
                            story = story,
                            uiState = uiState,
                            onStoryClick = onStoryClick,
                            onToggleSave = onToggleSave,
                            onToggleFavorite = onToggleFavorite,
                            onEdit = if (story.isCreatedByUser) ({ storyPendingEdit = story }) else null,
                            onDelete = if (story.isCreatedByUser) ({ storyPendingDelete = story }) else null
                        )
                    }
                }
            }

            if (showAll || uiState.selectedLibraryFilter == LibraryFilter.FAVORITES) {
                item(key = "hdr_favorites") {
                    CategorySectionHeader(
                        title = stringResource(R.string.library_favorites),
                        subtitle = "${favoriteStories.size} LOVED"
                    )
                }
                if (favoriteStories.isEmpty()) {
                    item(key = "empty_favorites") {
                        LibraryEmptyCard("Tap the heart inside any story to add it to Favorites.")
                    }
                } else {
                    items(favoriteStories, key = { "fav_${it.id}" }) { story ->
                        LibraryStoryItem(
                            story = story,
                            uiState = uiState,
                            onStoryClick = onStoryClick,
                            onToggleSave = onToggleSave,
                            onToggleFavorite = onToggleFavorite,
                            onEdit = if (story.isCreatedByUser) ({ storyPendingEdit = story }) else null,
                            onDelete = if (story.isCreatedByUser) ({ storyPendingDelete = story }) else null
                        )
                    }
                }
            }

            if (showAll || uiState.selectedLibraryFilter == LibraryFilter.RECENT) {
                item(key = "hdr_recent") {
                    CategorySectionHeader(
                        title = stringResource(R.string.library_recent),
                        subtitle = "${recentStories.size} PLAYED"
                    )
                }
                if (recentStories.isEmpty()) {
                    item(key = "empty_recent") {
                        LibraryEmptyCard("Stories you listen to will appear in your history.")
                    }
                } else {
                    items(recentStories, key = { "recent_${it.id}" }) { story ->
                        LibraryStoryItem(
                            story = story,
                            uiState = uiState,
                            onStoryClick = onStoryClick,
                            onToggleSave = onToggleSave,
                            onToggleFavorite = onToggleFavorite,
                            onEdit = if (story.isCreatedByUser) ({ storyPendingEdit = story }) else null,
                            onDelete = if (story.isCreatedByUser) ({ storyPendingDelete = story }) else null
                        )
                    }
                }
            }

            if (uiState.hasMoreCloudStories) {
                item(key = "load_more_cloud") {
                    OutlinedButton(
                        onClick = onLoadMoreStories,
                        enabled = !uiState.isLoadingMoreStories,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                            .height(48.dp)
                            .testTag("library_load_more_button"),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, CharcoalBorder),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = ChampagneGold)
                    ) {
                        if (uiState.isLoadingMoreStories) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = ChampagneGold,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Loading older stories…")
                        } else {
                            Text("Load More Cloud Stories", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }

    storyPendingEdit?.let { target ->
        StoryEditorDialog(
            story = target,
            onDismiss = { storyPendingEdit = null },
            onSaveEdits = { title, intro, plot, scenes, ending ->
                onEditStory(target.id, title, intro, plot, scenes, ending)
                storyPendingEdit = null
            }
        )
    }

    storyPendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { storyPendingDelete = null },
            containerColor = DarkCharcoal,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = CrimsonAlert
                )
            },
            title = {
                Text(
                    text = "Delete Story?",
                    style = MaterialTheme.typography.headlineSmall,
                    color = WarmWhite
                )
            },
            text = {
                Text(
                    text = "\"${target.title}\" and its synced chapter audio and scene visuals will be permanently removed from your library and cloud account.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SoftGrey
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteStory(target.id)
                        storyPendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CrimsonAlert,
                        contentColor = WarmWhite
                    ),
                    modifier = Modifier.testTag("confirm_delete_story_button")
                ) {
                    Text("Delete", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { storyPendingDelete = null }) {
                    Text("Cancel", color = ChampagneGold)
                }
            }
        )
    }
}

@Composable
private fun LibraryStoryItem(
    story: Story,
    uiState: StoryWorldUiState,
    onStoryClick: (String) -> Unit,
    onToggleSave: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onEdit: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null
) {
    CompactStoryListCard(
        story = story,
        isSaved = story.id in uiState.savedStoryIds,
        isFavorite = story.id in uiState.favoriteStoryIds,
        onClick = { onStoryClick(story.id) },
        onToggleSave = { onToggleSave(story.id) },
        onToggleFavorite = { onToggleFavorite(story.id) },
        onEdit = onEdit,
        onDelete = onDelete,
        modifier = Modifier.padding(horizontal = 20.dp)
    )
}

@Composable
private fun LibraryEmptyCard(message: String) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = DarkCharcoal),
        border = BorderStroke(1.dp, CharcoalBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.LibraryBooks,
                contentDescription = null,
                tint = MetallicGold,
                modifier = Modifier.size(28.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = SoftGrey
            )
        }
    }
}
