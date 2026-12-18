package com.khaas.player.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.khaas.player.lyrics.lyricsFromText
import com.khaas.player.lyrics.shiftLrc
import com.khaas.player.lyrics.stamp

/** Pencil editor: type or paste lyrics. LRC lines like [01:23.45]words make them synced. "Stamp" inserts the current song time at the cursor. */
@Composable fun LyricsEditor(vm: PlayerVM) {
    if (!vm.editorOpen) return
    val editingMediaId = vm.now?.mediaId
    var tf by remember(editingMediaId) { mutableStateOf(TextFieldValue(vm.lyricsAsText())) }
    Dialog(onDismissRequest = { vm.closeEditor() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(0.96f).fillMaxHeight(0.88f), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(16.dp)) {
                // what the text is right now: plain / LRC (line sync) / ELRC (word sync), worked out from the text as it is typed
                val kind = remember(tf.text) { lyricsFromText(tf.text, "Edited").let { if (it.wordSynced) "ELRC · word sync" else if (it.synced) "LRC · line sync" else "Plain text" } }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Edit lyrics", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    Text(kind, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                }
                Text("Plain text, lines like [01:23.45]words for line sync, or [01:23.45]<01:23.45>word <01:23.90>word for word sync (ELRC). While the song plays, put the cursor where a line or a word starts and tap Stamp or Word stamp.",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f), modifier = Modifier.padding(vertical = 4.dp))
                OutlinedTextField(
                    value = tf, onValueChange = { tf = it },
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 6.dp),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({
                        val pos = tf.selection.start.coerceIn(0, tf.text.length)
                        val st = "[" + stamp(vm.posMs) + "]"
                        tf = TextFieldValue(tf.text.substring(0, pos) + st + tf.text.substring(pos), TextRange(pos + st.length))
                    }) { Text("Stamp") }
                    OutlinedButton({
                        val pos = tf.selection.start.coerceIn(0, tf.text.length)
                        val st = "<" + stamp(vm.posMs) + ">"
                        tf = TextFieldValue(tf.text.substring(0, pos) + st + tf.text.substring(pos), TextRange(pos + st.length))
                    }) { Text("Word stamp") }
                    OutlinedButton({ tf = tf.copy(text = shiftLrc(tf.text, -500)) }) { Text("−0.5 s") }
                    OutlinedButton({ tf = tf.copy(text = shiftLrc(tf.text, 500)) }) { Text("+0.5 s") }
                    OutlinedButton({ vm.resetLyrics(); vm.closeEditor() }) { Text("Reset") }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ vm.closeEditor() }) { Text("Cancel") }
                    Spacer(Modifier.width(8.dp))
                    Button({ if (vm.now?.mediaId == editingMediaId) vm.saveLyricsText(tf.text); vm.closeEditor() }) { Text("Save") }
                }
            }
        }
    }
}
