package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.model.Story
import com.example.model.StoryCategory
import com.example.ui.components.CategorySectionHeader
import com.example.ui.components.CompactStoryListCard
import com.example.ui.components.ContinueListeningCard
import com.example.ui.components.FeaturedStoryHeroCard
import com.example.ui.components.GoldMetallicBrush
import com.example.ui.components.StoryPosterCard
import com.example.ui.state.StoryWorldUiState
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.DarkCharcoal
import com.example.ui.theme.ElevatedCharcoal
import com.example.ui.theme.GoldBorderGlow
import com.example.ui.theme.MatteBlack
import com.example.ui.theme.MetallicGold
import com.example.ui.theme.MutedGrey
import com.example.ui.theme.SoftGrey
import com.example.ui.theme.WarmWhite

@Composable
fun HomeScreen(
    uiState: StoryWorldUiState,
    onSearchQueryChange: (String) -> Unit,
    onStoryClick: (String) -> Unit,
    onToggleSave: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onCreateStoryClick: () -> Unit,
    onProfileClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isSearching = uiState.searchQuery.isNotBlank()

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
                .testTag("home_dashboard_list"),
            contentPadding = PaddingValues(top = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            // Welcome Greeting Header
            item(key = "header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.home_greeting_subtitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = MetallicGold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Welcome, ${uiState.profile.storytellerName}",
                            style = MaterialTheme.typography.headlineMedium,
                            color = WarmWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .clickable(onClick = onProfileClick)
                            .testTag("home_profile_avatar"),
                        shape = CircleShape,
                        color = DarkCharcoal,
                        border = BorderStroke(1.dp, GoldBorderGlow)
                    ) {
                        Box(
                            modifier = Modifier.size(48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (uiState.profile.profileImageUrl.isNotBlank()) {
                                AsyncImage(
                                    model = uiState.profile.profileImageUrl,
                                    contentDescription = stringResource(R.string.nav_profile),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Person,
                                    contentDescription = stringResource(R.string.nav_profile),
                                    tint = ChampagneGold
                                )
                            }
                        }
                    }
                }
            }

            // Search Bar
            item(key = "search_bar") {
                OutlinedTextField(
                    value = uiState.searchQuery,
                    onValueChange = onSearchQueryChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .testTag("home_search_input"),
                    placeholder = {
                        Text(
                            text = stringResource(R.string.search_placeholder),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedGrey
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = MetallicGold
                        )
                    },
                    trailingIcon = {
                        if (uiState.searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { onSearchQueryChange("") },
                                modifier = Modifier.testTag("home_clear_search_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.cd_clear_search),
                                    tint = SoftGrey
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = DarkCharcoal,
                        unfocusedContainerColor = DarkCharcoal,
                        focusedBorderColor = MetallicGold,
                        unfocusedBorderColor = CharcoalBorder,
                        focusedTextColor = WarmWhite,
                        unfocusedTextColor = WarmWhite,
                        cursorColor = MetallicGold
                    )
                )
            }

            if (isSearching) {
                val results = uiState.filteredSearchResults
                item(key = "search_header") {
                    CategorySectionHeader(
                        title = "Search Results",
                        subtitle = "${results.size} FOUND"
                    )
                }
                if (results.isEmpty()) {
                    item(key = "search_empty") {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp)
                                .testTag("search_empty_state"),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = DarkCharcoal),
                            border = BorderStroke(1.dp, CharcoalBorder)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = MetallicGold,
                                    modifier = Modifier.size(34.dp)
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = "No matching stories found",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = WarmWhite
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Try searching by genre, mood, narrator, or title.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SoftGrey
                                )
                            }
                        }
                    }
                } else {
                    items(results, key = { "search_${it.id}" }) { story ->
                        CompactStoryListCard(
                            story = story,
                            isSaved = story.id in uiState.savedStoryIds,
                            isFavorite = story.id in uiState.favoriteStoryIds,
                            onClick = { onStoryClick(story.id) },
                            onToggleSave = { onToggleSave(story.id) },
                            onToggleFavorite = { onToggleFavorite(story.id) },
                            modifier = Modifier.padding(horizontal = 20.dp)
                        )
                    }
                }
            } else {
                // Featured Story Section
                uiState.featuredStory?.let { featured ->
                    item(key = "featured_story") {
                        FeaturedStoryHeroCard(
                            story = featured,
                            isSaved = featured.id in uiState.savedStoryIds,
                            onPlayClick = { onStoryClick(featured.id) },
                            onToggleSave = { onToggleSave(featured.id) }
                        )
                    }
                }

                // Create Your Own Story CTA Banner
                item(key = "create_story_cta") {
                    CreateYourOwnStoryBanner(
                        onClick = onCreateStoryClick
                    )
                }

                // Continue Listening
                if (uiState.continueListeningStories.isNotEmpty()) {
                    item(key = "continue_listening") {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            CategorySectionHeader(
                                title = stringResource(R.string.section_continue_listening),
                                subtitle = "${uiState.continueListeningStories.size} ACTIVE"
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 20.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                items(uiState.continueListeningStories, key = { "cont_${it.id}" }) { story ->
                                    ContinueListeningCard(
                                        story = story,
                                        onClick = { onStoryClick(story.id) }
                                    )
                                }
                            }
                        }
                    }
                }

                // Trending Stories
                item(key = "trending_stories") {
                    StoryCarouselSection(
                        title = stringResource(R.string.section_trending),
                        subtitle = "TOP CURATED",
                        stories = uiState.trendingStories,
                        savedIds = uiState.savedStoryIds,
                        onStoryClick = onStoryClick,
                        onToggleSave = onToggleSave
                    )
                }

                // Horror & Mystery
                item(key = "cat_horror") {
                    StoryCarouselSection(
                        title = stringResource(R.string.section_horror),
                        subtitle = "MIDNIGHT",
                        stories = uiState.storiesByCategory(StoryCategory.HORROR_MYSTERY),
                        savedIds = uiState.savedStoryIds,
                        onStoryClick = onStoryClick,
                        onToggleSave = onToggleSave
                    )
                }

                // Fantasy & Adventure
                item(key = "cat_fantasy") {
                    StoryCarouselSection(
                        title = stringResource(R.string.section_fantasy),
                        subtitle = "ODYSSEY",
                        stories = uiState.storiesByCategory(StoryCategory.FANTASY_ADVENTURE),
                        savedIds = uiState.savedStoryIds,
                        onStoryClick = onStoryClick,
                        onToggleSave = onToggleSave
                    )
                }

                // Inspirational Stories
                item(key = "cat_inspirational") {
                    StoryCarouselSection(
                        title = stringResource(R.string.section_inspirational),
                        subtitle = "UPLIFTING",
                        stories = uiState.storiesByCategory(StoryCategory.INSPIRATIONAL),
                        savedIds = uiState.savedStoryIds,
                        onStoryClick = onStoryClick,
                        onToggleSave = onToggleSave
                    )
                }

                // Romance & Drama
                item(key = "cat_romance") {
                    StoryCarouselSection(
                        title = stringResource(R.string.section_romance),
                        subtitle = "TIMELESS",
                        stories = uiState.storiesByCategory(StoryCategory.ROMANCE_DRAMA),
                        savedIds = uiState.savedStoryIds,
                        onStoryClick = onStoryClick,
                        onToggleSave = onToggleSave
                    )
                }

                // Comedy Stories
                item(key = "cat_comedy") {
                    StoryCarouselSection(
                        title = stringResource(R.string.section_comedy),
                        subtitle = "WIT & CHARM",
                        stories = uiState.storiesByCategory(StoryCategory.COMEDY),
                        savedIds = uiState.savedStoryIds,
                        onStoryClick = onStoryClick,
                        onToggleSave = onToggleSave
                    )
                }

                // Recently Created Stories
                if (uiState.recentlyCreatedStories.isNotEmpty()) {
                    item(key = "recently_created") {
                        StoryCarouselSection(
                            title = stringResource(R.string.section_recently_created),
                            subtitle = "STUDIO",
                            stories = uiState.recentlyCreatedStories,
                            savedIds = uiState.savedStoryIds,
                            onStoryClick = onStoryClick,
                            onToggleSave = onToggleSave
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CreateYourOwnStoryBanner(
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .testTag("home_create_story_button")
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = DarkCharcoal),
        border = BorderStroke(1.dp, GoldBorderGlow)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            ElevatedCharcoal,
                            DarkCharcoal,
                            MetallicGold.copy(alpha = 0.14f)
                        )
                    )
                )
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(GoldMetallicBrush),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MatteBlack,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.create_own_story_cta),
                    style = MaterialTheme.typography.titleMedium,
                    color = ChampagneGold
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.create_own_story_sub),
                    style = MaterialTheme.typography.bodySmall,
                    color = SoftGrey
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = null,
                tint = MetallicGold
            )
        }
    }
}

@Composable
private fun StoryCarouselSection(
    title: String,
    subtitle: String,
    stories: List<Story>,
    savedIds: Set<String>,
    onStoryClick: (String) -> Unit,
    onToggleSave: (String) -> Unit
) {
    if (stories.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CategorySectionHeader(title = title, subtitle = subtitle)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            items(stories, key = { "${title}_${it.id}" }) { story ->
                StoryPosterCard(
                    story = story,
                    isSaved = story.id in savedIds,
                    onClick = { onStoryClick(story.id) },
                    onToggleSave = { onToggleSave(story.id) }
                )
            }
        }
    }
}
