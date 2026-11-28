package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.audio.NarratorVoice
import com.example.audio.VoiceCatalog
import com.example.model.StoryLanguage
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.DarkCharcoal
import com.example.ui.theme.ElevatedCharcoal
import com.example.ui.theme.GoldBorderGlow
import com.example.ui.theme.MatteBlack
import com.example.ui.theme.MetallicGold
import com.example.ui.theme.SoftGrey
import com.example.ui.theme.SubtleGoldTint
import com.example.ui.theme.WarmWhite

@Composable
fun VoiceSelectorDialog(
    selectedVoiceId: String,
    previewingVoiceId: String?,
    previewError: String?,
    language: StoryLanguage,
    onSelectVoice: (String) -> Unit,
    onPreviewVoice: (String) -> Unit,
    onStopPreview: () -> Unit,
    onDismiss: () -> Unit
) {
    val closeAndStop = {
        onStopPreview()
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = closeAndStop,
        containerColor = DarkCharcoal,
        icon = {
            Icon(
                imageVector = Icons.Rounded.RecordVoiceOver,
                contentDescription = null,
                tint = MetallicGold,
                modifier = Modifier.size(28.dp)
            )
        },
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Select AI Narrator Voice",
                    style = MaterialTheme.typography.headlineSmall,
                    color = ChampagneGold
                )
                Text(
                    text = "Preview in ${language.displayName} (${language.nativeLabel}) before selecting",
                    style = MaterialTheme.typography.bodySmall,
                    color = SoftGrey
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!previewError.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ElevatedCharcoal,
                        border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.6f))
                    ) {
                        Text(
                            text = previewError,
                            style = MaterialTheme.typography.bodySmall,
                            color = ChampagneGold,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .testTag("voice_selector_list"),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(VoiceCatalog.voices, key = { it.id }) { voice ->
                        VoiceOptionCard(
                            voice = voice,
                            isSelected = voice.id.equals(selectedVoiceId, ignoreCase = true),
                            isPreviewing = voice.id.equals(previewingVoiceId, ignoreCase = true),
                            onSelect = {
                                onStopPreview()
                                onSelectVoice(voice.id)
                                onDismiss()
                            },
                            onTogglePreview = {
                                onPreviewVoice(voice.id)
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = closeAndStop,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MetallicGold,
                    contentColor = MatteBlack
                ),
                modifier = Modifier.testTag("voice_dialog_done_button")
            ) {
                Text("Done", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = if (previewingVoiceId != null) {
            {
                TextButton(onClick = onStopPreview) {
                    Text("Stop Preview", color = ChampagneGold)
                }
            }
        } else {
            null
        }
    )
}

@Composable
private fun VoiceOptionCard(
    voice: NarratorVoice,
    isSelected: Boolean,
    isPreviewing: Boolean,
    onSelect: () -> Unit,
    onTogglePreview: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
            .testTag("voice_option_${voice.id}"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) SubtleGoldTint else ElevatedCharcoal
        ),
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) GoldBorderGlow else CharcoalBorder
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = voice.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (isSelected) ChampagneGold else WarmWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Selected voice",
                            tint = MetallicGold,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    VoiceMetaPill(text = voice.tone)
                    VoiceMetaPill(text = voice.gender)
                }
                Text(
                    text = voice.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = SoftGrey,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(
                onClick = onTogglePreview,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .background(if (isPreviewing) MetallicGold else DarkCharcoal)
                    .testTag("voice_preview_${voice.id}")
            ) {
                Icon(
                    imageVector = if (isPreviewing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPreviewing) {
                        "Stop ${voice.displayName} preview"
                    } else {
                        "${stringResource(R.string.cd_voice_select)}: preview ${voice.displayName}"
                    },
                    tint = if (isPreviewing) MatteBlack else ChampagneGold
                )
            }
        }
    }
}

@Composable
private fun VoiceMetaPill(text: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MatteBlack.copy(alpha = 0.7f),
        border = BorderStroke(0.8.dp, CharcoalBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.GraphicEq,
                contentDescription = null,
                tint = MetallicGold,
                modifier = Modifier.size(10.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = ChampagneGold
            )
        }
    }
}
