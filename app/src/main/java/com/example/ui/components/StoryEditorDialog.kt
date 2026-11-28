package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.Story
import com.example.model.StoryScene
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.DarkCharcoal
import com.example.ui.theme.ElevatedCharcoal
import com.example.ui.theme.MatteBlack
import com.example.ui.theme.MetallicGold
import com.example.ui.theme.SoftGrey
import com.example.ui.theme.WarmWhite

@Composable
fun StoryEditorDialog(
    story: Story,
    onDismiss: () -> Unit,
    onSaveEdits: (
        title: String,
        introduction: String,
        plotSummary: String,
        scenes: List<StoryScene>,
        ending: String
    ) -> Unit
) {
    var title by remember(story.id) { mutableStateOf(story.title) }
    var introduction by remember(story.id) {
        mutableStateOf(story.introduction.ifBlank { story.description })
    }
    var plotSummary by remember(story.id) {
        mutableStateOf(story.plotSummary.ifBlank { story.description })
    }
    var ending by remember(story.id) {
        mutableStateOf(story.ending.ifBlank { story.scenes.lastOrNull()?.narrativeText.orEmpty() })
    }
    val sceneTexts = remember(story.id) {
        mutableStateListOf<String>().apply {
            addAll(story.scenes.map { it.narrativeText })
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = ElevatedCharcoal,
        unfocusedContainerColor = ElevatedCharcoal,
        focusedBorderColor = MetallicGold,
        unfocusedBorderColor = CharcoalBorder,
        focusedTextColor = WarmWhite,
        unfocusedTextColor = WarmWhite,
        cursorColor = MetallicGold
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DarkCharcoal,
        title = {
            Text(
                text = "Edit Story",
                style = MaterialTheme.typography.headlineSmall,
                color = ChampagneGold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title", color = ChampagneGold) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_story_title_input")
                )
                OutlinedTextField(
                    value = introduction,
                    onValueChange = { introduction = it },
                    label = { Text("Introduction", color = ChampagneGold) },
                    minLines = 2,
                    maxLines = 4,
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_story_intro_input")
                )
                OutlinedTextField(
                    value = plotSummary,
                    onValueChange = { plotSummary = it },
                    label = { Text("Plot Summary", color = ChampagneGold) },
                    minLines = 2,
                    maxLines = 4,
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                story.scenes.forEachIndexed { index, scene ->
                    OutlinedTextField(
                        value = sceneTexts.getOrElse(index) { scene.narrativeText },
                        onValueChange = { updated ->
                            if (index < sceneTexts.size) sceneTexts[index] = updated
                        },
                        label = {
                            Text(
                                text = "Chapter ${scene.sceneNumber}: ${scene.title}",
                                color = ChampagneGold
                            )
                        },
                        minLines = 3,
                        maxLines = 6,
                        shape = RoundedCornerShape(12.dp),
                        colors = fieldColors,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_story_scene_$index")
                    )
                }
                OutlinedTextField(
                    value = ending,
                    onValueChange = { ending = it },
                    label = { Text("Ending", color = ChampagneGold) },
                    minLines = 2,
                    maxLines = 4,
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_story_ending_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val updatedScenes = story.scenes.mapIndexed { index, scene ->
                        val updatedText = sceneTexts.getOrElse(index) { scene.narrativeText }.trim()
                        scene.copy(
                            narrativeText = updatedText.ifEmpty { scene.narrativeText }
                        )
                    }
                    onSaveEdits(
                        title.trim().ifEmpty { story.title },
                        introduction.trim().ifEmpty { story.introduction },
                        plotSummary.trim().ifEmpty { story.plotSummary },
                        updatedScenes,
                        ending.trim().ifEmpty { story.ending }
                    )
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MetallicGold,
                    contentColor = MatteBlack
                ),
                modifier = Modifier.testTag("edit_story_save_button")
            ) {
                Text("Save Changes", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = SoftGrey)
            }
        }
    )
}
