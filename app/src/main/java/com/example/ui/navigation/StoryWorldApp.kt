package com.example.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import android.net.Uri
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.R
import com.example.audio.AndroidAudioPlayerController
import com.example.audio.GeminiAiVoiceTtsGenerator
import com.example.audio.LocalStoryAudioRepository
import com.example.data.FirestoreStoryRepository
import com.example.data.GeminiAiStoryGenerator
import com.example.firebase.FirebaseRestCloudStorageService
import com.example.firebase.authStateFlow
import com.example.firebase.createCredentialManagerSafely
import com.example.firebase.extractSessionAccountInfo
import com.example.firebase.safeFirebaseAuth
import com.example.firebase.signOutUser
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.screens.StoryCreatorScreen
import com.example.ui.screens.StoryGalleryScreen
import com.example.ui.screens.StoryPlayerScreen
import com.example.ui.state.StoryWorldViewModel
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.ElevatedCharcoal
import com.example.ui.theme.MatteBlack
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SoftGrey
import com.example.ui.theme.SubtleGoldTint
import com.example.ui.theme.WarmWhite
import com.example.visuals.FalImageToVideoGenerator
import com.example.visuals.GeminiNanoBananaImageGenerator
import com.example.visuals.GeminiSceneVisualAnalyzer
import com.example.visuals.LocalStoryVisualRepository
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

object StoryWorldRoutes {
    const val HOME = "home"
    const val CREATE = "create"
    const val LIBRARY = "library"
    const val PROFILE = "profile"
    const val PLAYER = "player"
    const val GALLERY = "gallery/{storyId}"

    fun galleryRoute(storyId: String): String = "gallery/${Uri.encode(storyId)}"
}

private data class BottomNavItem(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val TopLevelTabs = listOf(
    BottomNavItem(
        route = StoryWorldRoutes.HOME,
        labelRes = R.string.nav_home,
        selectedIcon = Icons.Filled.Home,
        unselectedIcon = Icons.Outlined.Home,
        testTag = "nav_tab_home"
    ),
    BottomNavItem(
        route = StoryWorldRoutes.CREATE,
        labelRes = R.string.nav_create,
        selectedIcon = Icons.Filled.AutoAwesome,
        unselectedIcon = Icons.Outlined.AutoAwesome,
        testTag = "nav_tab_create"
    ),
    BottomNavItem(
        route = StoryWorldRoutes.LIBRARY,
        labelRes = R.string.nav_library,
        selectedIcon = Icons.AutoMirrored.Filled.LibraryBooks,
        unselectedIcon = Icons.AutoMirrored.Outlined.LibraryBooks,
        testTag = "nav_tab_library"
    ),
    BottomNavItem(
        route = StoryWorldRoutes.PROFILE,
        labelRes = R.string.nav_profile,
        selectedIcon = Icons.Filled.Person,
        unselectedIcon = Icons.Outlined.Person,
        testTag = "nav_tab_profile"
    )
)

@Composable
fun StoryWorldApp() {
    var splashCompleted by rememberSaveable { mutableStateOf(false) }

    if (!splashCompleted) {
        SplashScreen(
            onSplashFinished = { splashCompleted = true }
        )
        return
    }

    val context = LocalContext.current
    val auth = remember(context) { safeFirebaseAuth(context) }
    if (auth == null) {
        AuthScreen(
            isFirebaseConfigured = false,
            onAuthSuccess = {}
        )
        return
    }

    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser

    if (user == null) {
        AuthScreen(
            isFirebaseConfigured = true,
            onAuthSuccess = {}
        )
    } else {
        val accountInfo = remember(user.uid, user.displayName, user.email, user.photoUrl) {
            extractSessionAccountInfo(user)
        }
        key(user.uid) {
            AuthenticatedStoryWorldRoot(
                auth = auth,
                currentUserId = accountInfo.uid,
                displayName = accountInfo.displayName,
                email = accountInfo.email,
                photoUrl = accountInfo.photoUrl,
                accountCreatedAtMillis = accountInfo.createdAtMillis,
                authProvider = accountInfo.providerLabel
            )
        }
    }
}

@Composable
private fun AuthenticatedStoryWorldRoot(
    auth: FirebaseAuth,
    currentUserId: String,
    displayName: String,
    email: String,
    photoUrl: String,
    accountCreatedAtMillis: Long,
    authProvider: String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { createCredentialManagerSafely(context) }

    val viewModel: StoryWorldViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = runCatching { app.getString(R.string.firestore_database_id) }.getOrDefault("")
                val db = if (databaseId.isNotBlank()) {
                    FirebaseFirestore.getInstance(databaseId)
                } else {
                    FirebaseFirestore.getInstance()
                }
                val bucket = runCatching {
                    val resId = app.resources.getIdentifier("google_storage_bucket", "string", app.packageName)
                    if (resId != 0) app.getString(resId) else ""
                }.getOrDefault("")
                    .ifBlank { FirebaseRestCloudStorageService.DEFAULT_STORAGE_BUCKET }

                StoryWorldViewModel(
                    currentUserId = currentUserId,
                    storyGenerator = GeminiAiStoryGenerator(),
                    cloudRepository = FirestoreStoryRepository(db = db, auth = auth),
                    audioRepository = LocalStoryAudioRepository(
                        context = app,
                        ttsGenerator = GeminiAiVoiceTtsGenerator()
                    ),
                    audioPlayer = AndroidAudioPlayerController(app),
                    visualRepository = LocalStoryVisualRepository(
                        context = app,
                        sceneAnalyzer = GeminiSceneVisualAnalyzer(),
                        imageGenerator = GeminiNanoBananaImageGenerator(),
                        videoGenerator = FalImageToVideoGenerator()
                    ),
                    initialDisplayName = displayName,
                    initialEmail = email,
                    cloudStorage = FirebaseRestCloudStorageService(
                        auth = auth,
                        storageBucket = bucket
                    ),
                    initialPhotoUrl = photoUrl,
                    initialAccountCreatedAtMillis = accountCreatedAtMillis,
                    initialAuthProvider = authProvider
                )
            }
        }
    )

    val navController = rememberNavController()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    val showTopLevelNav = currentRoute in TopLevelTabs.map { it.route }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MatteBlack)
    ) {
        val useNavigationRail = maxWidth >= 640.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MatteBlack,
            contentWindowInsets = if (showTopLevelNav) WindowInsets.statusBars else WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (showTopLevelNav && !useNavigationRail) {
                    StoryWorldBottomBar(
                        currentRoute = currentRoute,
                        onNavigate = { route -> navigateToTopLevel(navController, route) }
                    )
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (showTopLevelNav && useNavigationRail) {
                    StoryWorldNavigationRail(
                        currentRoute = currentRoute,
                        onNavigate = { route -> navigateToTopLevel(navController, route) }
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = StoryWorldRoutes.HOME,
                        modifier = Modifier.fillMaxSize(),
                        enterTransition = { fadeIn(animationSpec = tween(260)) },
                        exitTransition = { fadeOut(animationSpec = tween(220)) }
                    ) {
                    composable(StoryWorldRoutes.HOME) {
                        HomeScreen(
                            uiState = uiState,
                            onSearchQueryChange = viewModel::onSearchQueryChanged,
                            onStoryClick = { storyId ->
                                viewModel.openStoryInPlayer(storyId)
                                navController.navigate(StoryWorldRoutes.PLAYER)
                            },
                            onToggleSave = viewModel::toggleSaveStory,
                            onToggleFavorite = viewModel::toggleFavoriteStory,
                            onCreateStoryClick = {
                                navigateToTopLevel(navController, StoryWorldRoutes.CREATE)
                            },
                            onProfileClick = {
                                navigateToTopLevel(navController, StoryWorldRoutes.PROFILE)
                            }
                        )
                    }

                    composable(StoryWorldRoutes.CREATE) {
                        StoryCreatorScreen(
                            formState = uiState.creatorForm,
                            savedStoryIds = uiState.savedStoryIds,
                            favoriteStoryIds = uiState.favoriteStoryIds,
                            onTopicChange = viewModel::updateCreatorTopic,
                            onCategorySelect = viewModel::updateCreatorCategory,
                            onLanguageSelect = viewModel::updateCreatorLanguage,
                            onLengthSelect = viewModel::updateCreatorLength,
                            onCharacterChange = viewModel::updateCreatorCharacter,
                            onMoodSelect = viewModel::updateCreatorMood,
                            onGenerateClick = viewModel::generateStory,
                            onRegenerateClick = viewModel::regenerateStory,
                            onSaveStoryClick = { viewModel.saveGeneratedStoryToLibrary(markFavorite = null) },
                            onFavoriteStoryClick = {
                                val current = uiState.creatorForm.generatedStory
                                val currentlyFav = current != null &&
                                    current.id in uiState.favoriteStoryIds &&
                                    !current.id.startsWith("local_")
                                viewModel.saveGeneratedStoryToLibrary(markFavorite = !currentlyFav)
                            },
                            onEditStory = viewModel::editStory,
                            onCopyStatus = viewModel::setCreatorStatusMessage,
                            onOpenInReader = { storyId ->
                                viewModel.openStoryInPlayer(storyId)
                                navController.navigate(StoryWorldRoutes.PLAYER)
                            },
                            onOpenVisualGallery = { storyId ->
                                viewModel.openStoryGallery(storyId)
                                navController.navigate(StoryWorldRoutes.galleryRoute(storyId))
                            }
                        )
                    }

                    composable(StoryWorldRoutes.LIBRARY) {
                        LibraryScreen(
                            uiState = uiState,
                            onFilterSelected = viewModel::selectLibraryFilter,
                            onStoryClick = { storyId ->
                                viewModel.openStoryInPlayer(storyId)
                                navController.navigate(StoryWorldRoutes.PLAYER)
                            },
                            onToggleSave = viewModel::toggleSaveStory,
                            onToggleFavorite = viewModel::toggleFavoriteStory,
                            onEditStory = viewModel::editStory,
                            onDeleteStory = viewModel::deleteStory,
                            onLoadMoreStories = viewModel::loadMoreCloudStories
                        )
                    }

                    composable(StoryWorldRoutes.PROFILE) {
                        ProfileScreen(
                            uiState = uiState,
                            onUpdateName = viewModel::updateStorytellerName,
                            onLanguageSelected = viewModel::updatePreferredLanguage,
                            onVoiceSelected = viewModel::selectVoice,
                            onPreviewVoice = viewModel::previewVoice,
                            onStopPreviewVoice = viewModel::stopVoicePreview,
                            onToggleAutoPlay = viewModel::toggleAutoPlayNextScene,
                            onToggleHighQuality = viewModel::toggleHighQualityAudio,
                            onToggleAmbient = viewModel::toggleAmbientSoundscape,
                            onToggleCinemaLock = viewModel::toggleCinemaLockMode,
                            onSignOutClick = {
                                viewModel.pausePlayback()
                                signOutUser(credentialManager, scope)
                            },
                            onUploadProfilePhoto = viewModel::uploadProfilePhoto,
                            onSyncNow = viewModel::syncNow,
                            onRequestBackupJson = viewModel::exportBackupJson,
                            onRestoreBackupJson = viewModel::restoreFromBackupJson,
                            onClearBackupMessages = viewModel::clearBackupMessages
                        )
                    }

                    composable(
                        route = StoryWorldRoutes.PLAYER,
                        enterTransition = {
                            slideIntoContainer(
                                towards = AnimatedContentTransitionScope.SlideDirection.Up,
                                animationSpec = tween(300)
                            ) + fadeIn(tween(240))
                        },
                        popExitTransition = {
                            slideOutOfContainer(
                                towards = AnimatedContentTransitionScope.SlideDirection.Down,
                                animationSpec = tween(260)
                            ) + fadeOut(tween(200))
                        }
                    ) {
                        val activeId = uiState.playerState.activeStory?.id ?: ""
                        StoryPlayerScreen(
                            playerState = uiState.playerState,
                            isSaved = activeId in uiState.savedStoryIds,
                            isFavorite = activeId in uiState.favoriteStoryIds,
                            onBack = {
                                viewModel.pausePlayback()
                                navController.popBackStack()
                            },
                            onTogglePlayPause = viewModel::togglePlayPause,
                            onSeekMs = viewModel::seekToMs,
                            onRewind10 = viewModel::rewind10Seconds,
                            onForward10 = viewModel::forward10Seconds,
                            onVolumeChange = viewModel::setVolume,
                            onCycleSpeed = viewModel::cyclePlaybackSpeed,
                            onPreviousScene = viewModel::previousScene,
                            onNextScene = viewModel::nextScene,
                            onSelectScene = viewModel::selectScene,
                            onToggleStoryText = viewModel::toggleStoryText,
                            onToggleFullScreen = viewModel::toggleFullScreen,
                            onExitFullScreen = viewModel::exitFullScreen,
                            onToggleSave = {
                                if (activeId.isNotEmpty()) viewModel.toggleSaveStory(activeId)
                            },
                            onToggleFavorite = {
                                if (activeId.isNotEmpty()) viewModel.toggleFavoriteStory(activeId)
                            },
                            onSelectVoice = viewModel::selectVoice,
                            onPreviewVoice = viewModel::previewVoice,
                            onStopPreviewVoice = viewModel::stopVoicePreview,
                            onRetryAudio = viewModel::retryAudioLoad,
                            onEditStory = viewModel::editStory,
                            visualState = uiState.activeVisualState,
                            onOpenGallery = if (activeId.isNotEmpty()) {
                                {
                                    viewModel.openStoryGallery(activeId)
                                    navController.navigate(StoryWorldRoutes.galleryRoute(activeId))
                                }
                            } else null,
                            onIllustrateCurrentScene = if (activeId.isNotEmpty()) {
                                { sceneIdx -> viewModel.generateSceneImage(activeId, sceneIdx) }
                            } else null,
                            onAnimateCurrentScene = if (activeId.isNotEmpty()) {
                                { sceneIdx -> viewModel.animateScene(activeId, sceneIdx) }
                            } else null
                        )
                    }

                    composable(
                        route = StoryWorldRoutes.GALLERY,
                        arguments = listOf(
                            navArgument("storyId") { type = NavType.StringType }
                        )
                    ) { backStackEntry ->
                        val encodedId = backStackEntry.arguments?.getString("storyId").orEmpty()
                        val targetId = Uri.decode(encodedId)
                        val galleryStory = uiState.stories.firstOrNull { it.id == targetId }
                            ?: uiState.creatorForm.generatedStory?.takeIf { it.id == targetId }
                            ?: uiState.playerState.activeStory?.takeIf { it.id == targetId }

                        StoryGalleryScreen(
                            story = galleryStory,
                            visualState = uiState.visualStateFor(targetId),
                            onBack = { navController.popBackStack() },
                            onEnsureVisualPlan = viewModel::ensureVisualPlan,
                            onGenerateAllImages = viewModel::generateAllSceneImages,
                            onGenerateSceneImage = viewModel::generateSceneImage,
                            onAnimateScene = viewModel::animateScene,
                            onStatusMessage = viewModel::setGalleryStatusMessage
                        )
                    }
                }

                val syncError = uiState.cloudSyncError
                androidx.compose.animation.AnimatedVisibility(
                    visible = !syncError.isNullOrBlank(),
                    enter = slideInVertically { -it } + fadeIn(),
                    exit = slideOutVertically { -it } + fadeOut(),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .then(if (!showTopLevelNav) Modifier.statusBarsPadding() else Modifier)
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    CloudSyncErrorBanner(
                        message = syncError.orEmpty(),
                        onRetry = viewModel::syncNow,
                        onDismiss = viewModel::dismissCloudSyncError
                    )
                }
            }
        }
    }
}
}

@Composable
private fun CloudSyncErrorBanner(
    message: String,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 600.dp)
            .testTag("cloud_sync_error_banner"),
        shape = RoundedCornerShape(16.dp),
        color = ElevatedCharcoal,
        border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.7f)),
        tonalElevation = 6.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.CloudOff,
                contentDescription = null,
                tint = CrimsonAlert,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = WarmWhite,
                maxLines = 2,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onRetry,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("cloud_sync_error_retry")
            ) {
                Text(
                    text = "Retry",
                    style = MaterialTheme.typography.labelMedium,
                    color = ChampagneGold
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("cloud_sync_error_dismiss")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.cd_dismiss),
                    tint = SoftGrey,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

private fun navigateToTopLevel(navController: NavHostController, route: String) {
    navController.navigate(route) {
        popUpTo(navController.graph.findStartDestination().id) {
            saveState = true
        }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun StoryWorldBottomBar(
    currentRoute: String?,
    onNavigate: (String) -> Unit
) {
    Column {
        HorizontalDivider(color = CharcoalBorder, thickness = 0.8.dp)
        NavigationBar(
            containerColor = ObsidianSurface,
            contentColor = ChampagneGold,
            windowInsets = WindowInsets.navigationBars
        ) {
            TopLevelTabs.forEach { tab ->
                val selected = currentRoute == tab.route
                NavigationBarItem(
                    selected = selected,
                    onClick = { onNavigate(tab.route) },
                    modifier = Modifier.testTag(tab.testTag),
                    icon = {
                        Icon(
                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                            contentDescription = stringResource(tab.labelRes)
                        )
                    },
                    label = {
                        Text(
                            text = stringResource(tab.labelRes),
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = ChampagneGold,
                        selectedTextColor = ChampagneGold,
                        indicatorColor = SubtleGoldTint,
                        unselectedIconColor = SoftGrey,
                        unselectedTextColor = SoftGrey
                    )
                )
            }
        }
    }
}

@Composable
private fun StoryWorldNavigationRail(
    currentRoute: String?,
    onNavigate: (String) -> Unit
) {
    NavigationRail(
        containerColor = ObsidianSurface,
        contentColor = ChampagneGold,
        modifier = Modifier
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(end = 1.dp)
    ) {
        Spacer(modifier = Modifier.height(16.dp))
        TopLevelTabs.forEach { tab ->
            val selected = currentRoute == tab.route
            NavigationRailItem(
                selected = selected,
                onClick = { onNavigate(tab.route) },
                modifier = Modifier.testTag(tab.testTag),
                icon = {
                    Icon(
                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                        contentDescription = stringResource(tab.labelRes)
                    )
                },
                label = {
                    Text(
                        text = stringResource(tab.labelRes),
                        style = MaterialTheme.typography.labelSmall
                    )
                },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = ChampagneGold,
                    selectedTextColor = ChampagneGold,
                    indicatorColor = SubtleGoldTint,
                    unselectedIconColor = SoftGrey,
                    unselectedTextColor = SoftGrey
                )
            )
        }
    }
}
