package com.khaas.player.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

private fun prettySceneName(value: String): String =
    value.lowercase(Locale.ROOT).replaceFirstChar { it.uppercase() }

@Composable fun SceneChoiceDialog(vm: PlayerVM, now: Now, onDismiss: () -> Unit) =
    SceneChoiceDialog(vm, now.mediaId, now.title, now.artist, onDismiss)

@Composable fun SceneChoiceDialog(vm: PlayerVM, trackId: Long, title: String, artist: String, onDismiss: () -> Unit) {
    var selected by remember(trackId) { mutableStateOf(vm.sceneChoiceFor(trackId)) }
    val choices = listOf("AUTO", "NONE", "RANDOM") + StickKind.values().map { it.name }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Animation for this song") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("$title · $artist", fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
                Text("Auto follows the global default. Choose a scene to override it for this track.", fontSize = 12.sp)
                choices.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { choice ->
                            val label = when (choice) { "AUTO" -> "Auto"; "NONE" -> "None"; "RANDOM" -> "Random"; "MISHAP" -> "Silly Beans"; else -> prettySceneName(choice) }
                            GlassChip(
                                selected = selected == choice,
                                onClick = { selected = choice; vm.setSceneChoice(trackId, choice) },
                                label = { Text(label, fontSize = 12.sp) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}
