package com.example.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.audio.VoiceCatalog
import com.example.data.StoryBackupManager
import com.example.firebase.openGoogleAccountRecovery
import com.example.model.CloudSyncStatus
import com.example.model.StoryLanguage
import com.example.ui.components.GoldMetallicBrush
import com.example.ui.components.VoiceSelectorDialog
import com.example.ui.state.StoryWorldUiState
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
import com.example.ui.theme.WarmWhite
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ProfileScreen(
    uiState: StoryWorldUiState,
    onUpdateName: (String) -> Unit,
    onLanguageSelected: (StoryLanguage) -> Unit,
    onVoiceSelected: (String) -> Unit = {},
    onPreviewVoice: (String) -> Unit = {},
    onStopPreviewVoice: () -> Unit = {},
    onToggleAutoPlay: (Boolean) -> Unit,
    onToggleHighQuality: (Boolean) -> Unit,
    onToggleAmbient: (Boolean) -> Unit,
    onToggleCinemaLock: (Boolean) -> Unit,
    onSignOutClick: () -> Unit = {},
    onUploadProfilePhoto: (bytes: ByteArray, mimeType: String) -> Unit = { _, _ -> },
    onSyncNow: () -> Unit = {},
    onRequestBackupJson: (onReady: (Result<String>) -> Unit) -> Unit = {},
    onRestoreBackupJson: (String) -> Unit = {},
    onClearBackupMessages: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showLanguageDialog by remember { mutableStateOf(false) }
    var showVoiceDialog by remember { mutableStateOf(false) }
    var showEditNameDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var pendingExportJson by remember { mutableStateOf<String?>(null) }
    var localErrorBanner by remember { mutableStateOf<String?>(null) }

    // Zero-permission Photo Picker for profile avatar (Play Policy compliant)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            localErrorBanner = null
            onClearBackupMessages()
            scope.launch {
                val compressed = withContext(Dispatchers.IO) {
                    compressAvatarUriToJpeg(context, uri)
                }
                if (compressed != null) {
                    onUploadProfilePhoto(compressed, "image/jpeg")
                } else {
                    localErrorBanner = "Could not process the selected image. Choose another photo."
                }
            }
        }
    }

    // Zero-permission Storage Access Framework JSON backup exporter
    val createBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        val payload = pendingExportJson
        pendingExportJson = null
        if (uri != null && payload != null) {
            scope.launch {
                val writeRes = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { stream ->
                            stream.write(payload.toByteArray(Charsets.UTF_8))
                            stream.flush()
                        } ?: error("Unable to open backup destination.")
                    }
                }
                if (writeRes.isFailure) {
                    localErrorBanner = writeRes.exceptionOrNull()?.localizedMessage ?: "Failed to save backup file."
                }
            }
        }
    }

    // Zero-permission Storage Access Framework JSON backup restorer
    val openBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            localErrorBanner = null
            onClearBackupMessages()
            scope.launch {
                val readRes = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            val bytes = input.readBytes()
                            if (bytes.size > StoryBackupManager.MAX_BACKUP_JSON_BYTES) {
                                error("Backup file exceeds maximum 2 MB size.")
                            }
                            bytes.toString(Charsets.UTF_8)
                        } ?: error("Unable to read selected backup file.")
                    }
                }
                readRes.onSuccess { json ->
                    onRestoreBackupJson(json)
                }.onFailure { err ->
                    localErrorBanner = err.localizedMessage ?: "Could not open backup file."
                }
            }
        }
    }

    val profile = uiState.profile
    val selectedVoice = VoiceCatalog.findVoice(profile.preferredVoiceId)
    val syncStatusLabel = when (val status = uiState.syncStatus) {
        CloudSyncStatus.Idle -> "Ready"
        CloudSyncStatus.Syncing -> "Syncing…"
        is CloudSyncStatus.Synced -> "Synced ${formatTimestampShort(status.timestampMillis)}"
        is CloudSyncStatus.Error -> "Sync Issue"
    }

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
                .testTag("profile_screen"),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Column {
                Text(
                    text = "ACCOUNT & STUDIO",
                    style = MaterialTheme.typography.labelSmall,
                    color = MetallicGold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.profile_title),
                    style = MaterialTheme.typography.headlineLarge,
                    color = WarmWhite
                )
            }

            // User Profile Card
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = DarkCharcoal),
                border = BorderStroke(1.dp, GoldBorderGlow)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(70.dp)
                                    .testTag("profile_avatar_picker")
                                    .clickable(enabled = !uiState.isUploadingProfilePhoto) {
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(66.dp)
                                        .clip(CircleShape)
                                        .background(GoldMetallicBrush),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (profile.profileImageUrl.isNotBlank()) {
                                        AsyncImage(
                                            model = profile.profileImageUrl,
                                            contentDescription = profile.storytellerName,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.Person,
                                            contentDescription = null,
                                            tint = MatteBlack,
                                            modifier = Modifier.size(34.dp)
                                        )
                                    }
                                    if (uiState.isUploadingProfilePhoto) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(MatteBlack.copy(alpha = 0.6f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(22.dp),
                                                color = ChampagneGold,
                                                strokeWidth = 2.dp
                                            )
                                        }
                                    }
                                }
                                Surface(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .size(24.dp),
                                    shape = CircleShape,
                                    color = ElevatedCharcoal,
                                    border = BorderStroke(1.dp, MetallicGold)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.CameraAlt,
                                            contentDescription = stringResource(R.string.cd_change_profile_photo),
                                            tint = ChampagneGold,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.width(14.dp))
                            Column {
                                Text(
                                    text = profile.storytellerName,
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = WarmWhite
                                )
                                if (profile.email.isNotBlank()) {
                                    Text(
                                        text = profile.email,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SoftGrey
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = ElevatedCharcoal,
                                    border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.5f))
                                ) {
                                    Text(
                                        text = profile.memberTier.uppercase(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ChampagneGold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = { showEditNameDialog = true },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(CircleShape)
                                .background(ElevatedCharcoal)
                                .testTag("profile_edit_name_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "Edit name",
                                tint = ChampagneGold
                            )
                        }
                    }

                    HorizontalDivider(color = CharcoalBorder)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceAround
                    ) {
                        ProfileStatColumn(
                            value = uiState.savedStoryIds.size.toString(),
                            label = "Saved"
                        )
                        ProfileStatColumn(
                            value = uiState.recentlyCreatedStories.size.toString(),
                            label = "Created"
                        )
                        ProfileStatColumn(
                            value = uiState.favoriteStoryIds.size.toString(),
                            label = "Favorites"
                        )
                    }
                }
            }

            // Account Information & Multi-Device Sync Card
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Account & Cloud Sync",
                    style = MaterialTheme.typography.titleMedium,
                    color = ChampagneGold
                )
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = DarkCharcoal),
                    border = BorderStroke(1.dp, CharcoalBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = when (uiState.syncStatus) {
                                        is CloudSyncStatus.Error -> Icons.Rounded.ErrorOutline
                                        CloudSyncStatus.Syncing -> Icons.Rounded.CloudSync
                                        else -> Icons.Rounded.CloudDone
                                    },
                                    contentDescription = null,
                                    tint = if (uiState.syncStatus is CloudSyncStatus.Error) CrimsonAlert else MetallicGold
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = syncStatusLabel,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = WarmWhite
                                    )
                                    Text(
                                        text = "${profile.authProvider} • Cross-device sync",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SoftGrey
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = onSyncNow,
                                enabled = uiState.syncStatus !is CloudSyncStatus.Syncing,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.6f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = ChampagneGold),
                                modifier = Modifier.testTag("profile_sync_now_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Sync,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Sync")
                            }
                        }

                        HorizontalDivider(color = CharcoalBorder)

                        AccountDetailRow(
                            label = "Account ID",
                            value = profile.uid.takeIf { it.isNotBlank() }?.let { "${it.take(8)}…${it.takeLast(4)}" } ?: "Active"
                        )
                        if (profile.accountCreatedAtMillis > 0L) {
                            AccountDetailRow(
                                label = "Member Since",
                                value = formatDateOnly(profile.accountCreatedAtMillis)
                            )
                        }
                        if (profile.lastSyncedAtMillis > 0L) {
                            AccountDetailRow(
                                label = "Last Cloud Sync",
                                value = formatTimestampShort(profile.lastSyncedAtMillis)
                            )
                        }

                        TextButton(
                            onClick = {
                                val opened = openGoogleAccountRecovery(context)
                                if (!opened) {
                                    localErrorBanner = "Visit accounts.google.com/signin/recovery in a browser to reset your password."
                                }
                            },
                            modifier = Modifier
                                .align(Alignment.End)
                                .testTag("profile_password_recovery_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Security,
                                contentDescription = null,
                                tint = ChampagneGold,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Password & Security Recovery", color = ChampagneGold)
                        }
                    }
                }
            }

            // Backup & Recovery Section
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Backup & Recovery",
                    style = MaterialTheme.typography.titleMedium,
                    color = ChampagneGold
                )
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = DarkCharcoal),
                    border = BorderStroke(1.dp, CharcoalBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Backup,
                                contentDescription = null,
                                tint = MetallicGold
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Portable Story Archive",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = WarmWhite
                                )
                                Text(
                                    text = "Export all stories, playback progress, and media links as JSON or restore safely.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SoftGrey
                                )
                            }
                        }

                        val activeStatus = uiState.backupStatusMessage
                        val activeError = localErrorBanner ?: uiState.backupErrorMessage
                        if (activeStatus != null) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ElevatedCharcoal,
                                border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = activeStatus,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ChampagneGold,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                        if (activeError != null) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = CrimsonAlert.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = activeError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = WarmWhite,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    localErrorBanner = null
                                    onRequestBackupJson { res ->
                                        res.onSuccess { json ->
                                            pendingExportJson = json
                                            val fileStamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                                            createBackupLauncher.launch("ai_story_world_backup_$fileStamp.json")
                                        }.onFailure { err ->
                                            localErrorBanner = err.localizedMessage ?: "Failed to prepare backup."
                                        }
                                    }
                                },
                                enabled = !uiState.isBackupBusy,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("profile_export_backup_button"),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MetallicGold,
                                    contentColor = MatteBlack
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Export JSON", fontWeight = FontWeight.Bold)
                            }

                            OutlinedButton(
                                onClick = {
                                    localErrorBanner = null
                                    openBackupLauncher.launch(arrayOf("application/json", "text/plain"))
                                },
                                enabled = !uiState.isBackupBusy,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("profile_restore_backup_button"),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, CharcoalBorder),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = ChampagneGold)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Restore,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Restore", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            // Preferred Language Section
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.profile_preferred_language),
                    style = MaterialTheme.typography.titleMedium,
                    color = ChampagneGold
                )
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_language_selector")
                        .clickable { showLanguageDialog = true },
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = DarkCharcoal),
                    border = BorderStroke(1.dp, CharcoalBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Language,
                                contentDescription = null,
                                tint = MetallicGold
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = profile.preferredLanguage.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = WarmWhite
                                )
                                Text(
                                    text = "${profile.preferredLanguage.nativeLabel} • Default for Story Studio",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SoftGrey
                                )
                            }
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = SoftGrey
                        )
                    }
                }
            }

            // Preferred Narrator Voice Section
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.profile_preferred_voice),
                    style = MaterialTheme.typography.titleMedium,
                    color = ChampagneGold
                )
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_voice_selector")
                        .clickable { showVoiceDialog = true },
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = DarkCharcoal),
                    border = BorderStroke(1.dp, CharcoalBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.RecordVoiceOver,
                                contentDescription = stringResource(R.string.cd_voice_select),
                                tint = MetallicGold
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = "${selectedVoice.displayName} • ${selectedVoice.tone}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = WarmWhite
                                )
                                Text(
                                    text = "${selectedVoice.gender} AI Narrator • Tap to preview voices",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SoftGrey
                                )
                            }
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = SoftGrey
                        )
                    }
                }
            }

            // App Settings Section
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.profile_settings),
                    style = MaterialTheme.typography.titleMedium,
                    color = ChampagneGold
                )
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = DarkCharcoal),
                    border = BorderStroke(1.dp, CharcoalBorder)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        SettingsSwitchRow(
                            icon = Icons.Rounded.PlayCircle,
                            title = "Auto-Play Next Scene",
                            subtitle = "Seamlessly transition between story chapters",
                            checked = profile.autoPlayNextScene,
                            onCheckedChange = onToggleAutoPlay,
                            tag = "setting_autoplay_switch"
                        )
                        HorizontalDivider(color = CharcoalBorder, modifier = Modifier.padding(horizontal = 16.dp))
                        SettingsSwitchRow(
                            icon = Icons.Rounded.GraphicEq,
                            title = "Studio Spatial Audio",
                            subtitle = "High-bitrate cinematic narration profile",
                            checked = profile.highQualityAudio,
                            onCheckedChange = onToggleHighQuality,
                            tag = "setting_audio_switch"
                        )
                        HorizontalDivider(color = CharcoalBorder, modifier = Modifier.padding(horizontal = 16.dp))
                        SettingsSwitchRow(
                            icon = Icons.Rounded.MusicNote,
                            title = "Ambient Soundscape",
                            subtitle = "Subtle atmospheric score behind narration",
                            checked = profile.ambientSoundscape,
                            onCheckedChange = onToggleAmbient,
                            tag = "setting_ambient_switch"
                        )
                        HorizontalDivider(color = CharcoalBorder, modifier = Modifier.padding(horizontal = 16.dp))
                        SettingsSwitchRow(
                            icon = Icons.Rounded.Lock,
                            title = "Cinema Dimming Lock",
                            subtitle = "Keep screen dimmed in full-screen player",
                            checked = profile.cinemaLockMode,
                            onCheckedChange = onToggleCinemaLock,
                            tag = "setting_cinema_switch"
                        )
                    }
                }
            }

            // About Section
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.profile_about),
                    style = MaterialTheme.typography.titleMedium,
                    color = ChampagneGold
                )
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_about_card")
                        .clickable { showAboutDialog = true },
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = DarkCharcoal),
                    border = BorderStroke(1.dp, CharcoalBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = MetallicGold
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = "AI STORY WORLD",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = WarmWhite
                                )
                                Text(
                                    text = "Version 5.0 • Gemini AI, Voice, Visuals & Cloud Sync",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SoftGrey
                                )
                            }
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = SoftGrey
                        )
                    }
                }
            }

            OutlinedButton(
                onClick = onSignOutClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("profile_sign_out_button"),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, CharcoalBorder),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = ChampagneGold)
            ) {
                Text("Sign Out", fontWeight = FontWeight.SemiBold)
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    if (showLanguageDialog) {
        AlertDialog(
            onDismissRequest = { showLanguageDialog = false },
            containerColor = DarkCharcoal,
            title = {
                Text(
                    text = stringResource(R.string.profile_preferred_language),
                    style = MaterialTheme.typography.headlineSmall,
                    color = ChampagneGold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    StoryLanguage.entries.forEach { lang ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onLanguageSelected(lang)
                                    showLanguageDialog = false
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = lang == profile.preferredLanguage,
                                onClick = {
                                    onLanguageSelected(lang)
                                    showLanguageDialog = false
                                },
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = MetallicGold,
                                    unselectedColor = MutedGrey
                                )
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = lang.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = WarmWhite
                                )
                                Text(
                                    text = lang.nativeLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SoftGrey
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLanguageDialog = false }) {
                    Text("Close", color = ChampagneGold)
                }
            }
        )
    }

    if (showVoiceDialog) {
        VoiceSelectorDialog(
            selectedVoiceId = profile.preferredVoiceId,
            previewingVoiceId = uiState.playerState.previewingVoiceId,
            previewError = uiState.playerState.previewError,
            language = profile.preferredLanguage,
            onSelectVoice = onVoiceSelected,
            onPreviewVoice = onPreviewVoice,
            onStopPreview = onStopPreviewVoice,
            onDismiss = { showVoiceDialog = false }
        )
    }

    if (showEditNameDialog) {
        var draftName by remember(profile.storytellerName) { mutableStateOf(profile.storytellerName) }
        AlertDialog(
            onDismissRequest = { showEditNameDialog = false },
            containerColor = DarkCharcoal,
            title = {
                Text(
                    text = "Edit Storyteller Name",
                    style = MaterialTheme.typography.headlineSmall,
                    color = ChampagneGold
                )
            },
            text = {
                OutlinedTextField(
                    value = draftName,
                    onValueChange = { draftName = it },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = ElevatedCharcoal,
                        unfocusedContainerColor = ElevatedCharcoal,
                        focusedBorderColor = MetallicGold,
                        unfocusedBorderColor = CharcoalBorder,
                        focusedTextColor = WarmWhite,
                        unfocusedTextColor = WarmWhite,
                        cursorColor = MetallicGold
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdateName(draftName)
                        showEditNameDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MetallicGold,
                        contentColor = MatteBlack
                    )
                ) {
                    Text("Save", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditNameDialog = false }) {
                    Text("Cancel", color = SoftGrey)
                }
            }
        )
    }

    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            containerColor = DarkCharcoal,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MetallicGold,
                    modifier = Modifier.size(32.dp)
                )
            },
            title = {
                Text(
                    text = stringResource(R.string.app_brand_title),
                    style = MaterialTheme.typography.displayMedium,
                    color = ChampagneGold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.app_tagline),
                        style = MaterialTheme.typography.titleMedium,
                        color = WarmWhite
                    )
                    Text(
                        text = "AI Story World blends Gemini AI story crafting, expressive voice narration, consistent scene illustrations, AI video clips, and secure Firebase multi-device sync.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SoftGrey
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { showAboutDialog = false },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MetallicGold,
                        contentColor = MatteBlack
                    )
                ) {
                    Text("Done", fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

private fun compressAvatarUriToJpeg(context: Context, uri: Uri): ByteArray? {
    return runCatching {
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return@runCatching null
        val maxDim = 512f
        val scale = minOf(maxDim / decoded.width.coerceAtLeast(1), maxDim / decoded.height.coerceAtLeast(1), 1f)
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * scale).toInt().coerceAtLeast(1),
                (decoded.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else {
            decoded
        }
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
        if (scaled !== decoded) scaled.recycle()
        decoded.recycle()
        out.toByteArray()
    }.getOrNull()
}

private fun formatTimestampShort(millis: Long): String {
    if (millis <= 0L) return "Just now"
    return SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date(millis))
}

private fun formatDateOnly(millis: Long): String {
    if (millis <= 0L) return "Active"
    return SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(millis))
}

@Composable
private fun AccountDetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = SoftGrey
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = WarmWhite,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun ProfileStatColumn(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.headlineMedium,
            color = ChampagneGold
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = SoftGrey
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MetallicGold
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = WarmWhite
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = SoftGrey
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag),
            colors = SwitchDefaults.colors(
                checkedThumbColor = MatteBlack,
                checkedTrackColor = MetallicGold,
                uncheckedThumbColor = SoftGrey,
                uncheckedTrackColor = ElevatedCharcoal,
                uncheckedBorderColor = CharcoalBorder
            )
        )
    }
}
