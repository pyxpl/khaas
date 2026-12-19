package com.khaas.player.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.khaas.player.data.SortKey
import com.khaas.player.data.Track
import kotlin.math.roundToInt

/** What a detail page shows. kind: 0 album, 1 artist, 2 smart list (name = fav | most | recent | added), 3 playlist (id), 4 genre (name = normalized genre), 5 tag (id = tag id). */
class Detail(val kind: Int, val name: String, val id: Long = 0L) {
    val title: String get() = when (kind) {
        2 -> smartTitle(name)
        else -> name
    }
    companion object {
        fun smartTitle(key: String) = when (key) {
            "fav" -> "Favourites"; "most" -> "Most played"; "recent" -> "Recently played"; else -> "Recently added"
        }
    }
}

@Composable fun NameDialog(title: String, initial: String, okLabel: String, onOk: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(text, { text = it }, singleLine = true, placeholder = { Text("Name") }) },
        confirmButton = { TextButton({ if (text.isNotBlank()) { onOk(text); onDismiss() } }) { Text(okLabel) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } }
    )
}

@Composable fun AddToPlaylistDialog(vm: PlayerVM, ids: List<Long>, onDismiss: () -> Unit) {
    val lists by vm.playlists.collectAsState(initial = emptyList())
    var creating by remember { mutableStateOf(false) }
    if (creating) { NameDialog("New playlist", "", "Create", { vm.createPlaylist(it, ids) }, onDismiss); return }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to playlist") },
        text = {
            LazyColumn {
                item { ListRow(Icons.Default.Add, "New playlist…", null) { creating = true } }
                items(lists, key = { it.id }) { pl ->
                    ListRow(Icons.Default.QueueMusic, pl.name, "${pl.n} songs") { vm.addToPlaylist(pl.id, ids); onDismiss() }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } }
    )
}

@Composable private fun ListRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
            if (sub != null) Text(sub, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
        }
    }
}

/** Library > Playlists tab: smart lists on top, then the user's own playlists. */
@Composable fun PlaylistsScreen(vm: PlayerVM, onOpen: (Detail) -> Unit) {
    val lists by vm.playlists.collectAsState(initial = emptyList())
    var creating by remember { mutableStateOf(false) }
    if (creating) NameDialog("New playlist", "", "Create", { vm.createPlaylist(it) }, { creating = false })
    LazyColumn(Modifier.fillMaxSize().springBounce(), contentPadding = PaddingValues(start = 12.dp, top = 8.dp, end = 12.dp, bottom = 8.dp + lensInset())) {
        item { ListRow(Icons.Default.Favorite, "Favourites", "Songs you hearted") { onOpen(Detail(2, "fav")) } }
        item { ListRow(Icons.Default.TrendingUp, "Most played", "Your top 100") { onOpen(Detail(2, "most")) } }
        item { ListRow(Icons.Default.History, "Recently played", null) { onOpen(Detail(2, "recent")) } }
        item { ListRow(Icons.Default.NewReleases, "Recently added", "Newest 100 songs") { onOpen(Detail(2, "added")) } }
        item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
        item { ListRow(Icons.Default.Add, "New playlist", null) { creating = true } }
        items(lists, key = { it.id }) { pl ->
            ListRow(Icons.Default.QueueMusic, pl.name, "${pl.n} songs") { onOpen(Detail(3, pl.name, pl.id)) }
        }
    }
}

/** Sort button + menu for the songs list. Tapping the active sort again flips ascending/descending. */
@Composable fun SortButton(vm: PlayerVM) {
    val p by vm.rawPrefs.collectAsState()
    var open by remember { mutableStateOf(false) }
    Box {
        Box(Modifier.size(40.dp).glass(CircleShape, 0.75f), contentAlignment = Alignment.Center) {
            IconButton({ open = true }) { Icon(Icons.Default.SwapVert, "Sort") }
        }
        DropdownMenu(open, { open = false }) {
            SortKey.values().forEach { k ->
                val on = p.sortKey == k.name
                DropdownMenuItem(
                    text = { Text(k.label + if (on) (if (p.sortAsc) "  ↑" else "  ↓") else "", fontWeight = if (on) FontWeight.Bold else FontWeight.Normal) },
                    onClick = { vm.setSort(k, if (on) !p.sortAsc else true); open = false }
                )
            }
        }
    }
}

/** Heart / add-to-playlist / speed / sleep timer, shown under the player controls. */
@Composable fun ExtraControls(vm: PlayerVM) {
    val favs by vm.favIds.collectAsState()
    val p by vm.rawPrefs.collectAsState()
    val id = vm.now?.mediaId
    val fav = id != null && id in favs
    val accent = MaterialTheme.colorScheme.primary
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
    var sleepDlg by remember { mutableStateOf(false) }
    var speedDlg by remember { mutableStateOf(false) }
    var addDlg by remember { mutableStateOf(false) }
    if (addDlg && id != null) AddToPlaylistDialog(vm, listOf(id)) { addDlg = false }
    if (sleepDlg) SleepDialog(vm) { sleepDlg = false }
    if (speedDlg) SpeedDialog(vm) { speedDlg = false }
    Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ vm.cycleLoop() }, Modifier.size(34.dp).pressScale()) {
            Text(when { vm.loopA < 0 -> "A-B"; vm.loopB < 0 -> "A..."; else -> "A-B" }, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                color = if (vm.loopA >= 0) accent else dim)
        }
        IconButton({ vm.toggleFavNow() }, Modifier.size(34.dp).pressScale()) {
            Icon(if (fav) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Favourite", tint = if (fav) accent else dim)
        }
        IconButton({ addDlg = true }, Modifier.size(34.dp).pressScale()) { Icon(Icons.Default.PlaylistAdd, "Add to playlist", tint = dim) }
        TextButton(onClick = { speedDlg = true }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
            val changed = p.speed != 1f || p.pitch != 1f
            Text(if (changed) String.format(java.util.Locale.US, "%.2f×", p.speed) else "1×", color = if (changed) accent else dim)
        }
        IconButton({ vm.update { it.copy(keepScreenAwake = !it.keepScreenAwake) } }, Modifier.size(34.dp).pressScale()) {
            Icon(Icons.Default.Coffee, "Keep screen awake", tint = if (p.keepScreenAwake) Color(0xFFD69B42) else dim)
        }
        TextButton(onClick = { sleepDlg = true }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
            Icon(Icons.Default.Timer, "Sleep timer", Modifier.size(20.dp), tint = if (vm.sleepLabel.isNotEmpty()) accent else dim)
            if (vm.sleepLabel.isNotEmpty()) { Spacer(Modifier.width(4.dp)); Text(vm.sleepLabel, fontSize = 12.sp, color = accent) }
        }
    }
}

@Composable fun SleepDialog(vm: PlayerVM, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sleep timer") },
        text = {
            Column {
                listOf(15 to "15 minutes", 30 to "30 minutes", 45 to "45 minutes", 60 to "1 hour", -1 to "End of this song").forEach { (m, label) ->
                    ListRow(Icons.Default.Timer, label, null) { vm.setSleepTimer(m); onDismiss() }
                }
                if (vm.sleepLabel.isNotEmpty()) ListRow(Icons.Default.Close, "Cancel timer (${vm.sleepLabel})", null) { vm.setSleepTimer(0); onDismiss() }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onDismiss) { Text("Close") } }
    )
}

@Composable fun SpeedDialog(vm: PlayerVM, onDismiss: () -> Unit) {
    val p by vm.rawPrefs.collectAsState()
    var speed by remember { mutableFloatStateOf(p.speed) }
    var pitch by remember { mutableFloatStateOf(p.pitch) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Speed & pitch") },
        text = {
            Column {
                Text(String.format(java.util.Locale.US, "Speed: %.2f×", speed))
                GlassSlider(speed, { speed = (it * 20f).roundToInt() / 20f }, onValueChangeFinished = { vm.setSpeed(speed, pitch) }, valueRange = 0.5f..2f)
                Text(String.format(java.util.Locale.US, "Pitch: %.2f×", pitch), modifier = Modifier.padding(top = 8.dp))
                GlassSlider(pitch, { pitch = (it * 20f).roundToInt() / 20f }, onValueChangeFinished = { vm.setSpeed(speed, pitch) }, valueRange = 0.5f..2f)
                if (p.bitPerfect) Text("Direct output mode is on. If the speed does not change, switch it off in Settings > Audio.", fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
            }
        },
        confirmButton = { TextButton({ speed = 1f; pitch = 1f; vm.setSpeed(1f, 1f) }) { Text("Reset") } },
        dismissButton = { TextButton(onDismiss) { Text("Close") } }
    )
}


private val USER_TAG_COLORS = listOf(
    0xFFFF858C.toInt(), 0xFF6C8CFF.toInt(), 0xFF4CD6A5.toInt(), 0xFFFFC857.toInt(),
    0xFFB07CFF.toInt(), 0xFF52C7E8.toInt(), 0xFFFF9F5A.toInt(), 0xFF8BA7A0.toInt(),
    0xFFE47CB8.toInt(), 0xFFB0B7C3.toInt()
)

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable fun TagSongsDialog(vm: PlayerVM, ids: List<Long>, onDismiss: () -> Unit) {
    val tags by vm.tags.collectAsState()
    val songTags by vm.tagMap.collectAsState()
    var selected by remember(ids) { mutableStateOf<Set<Long>>(emptySet()) }
    var touched by remember(ids) { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<com.khaas.player.data.Tag?>(null) }
    LaunchedEffect(ids, songTags, tags) {
        if (!touched) selected = tags.filter { tag -> ids.any { id -> songTags[id].orEmpty().any { it.id == tag.id } } }.map { it.id }.toSet()
    }
    if (creating) {
        UserTagEditorDialog("Create tag", null, onDismiss = { creating = false }, onSave = { name, color ->
            touched = false
            vm.createTag(name, color, ids)
            creating = false
        })
    }
    editing?.let { tag ->
        UserTagEditorDialog("Edit tag", tag, onDismiss = { editing = null }, onSave = { name, color ->
            vm.updateTag(tag.copy(name = name, color = color)); editing = null
        }, onDelete = { vm.deleteTag(tag.id); editing = null })
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tag ${ids.size} songs") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text("Choose one or more tags. Songs without tags remain unlabelled.", fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f), modifier = Modifier.padding(bottom = 10.dp))
                if (tags.isEmpty()) Text("No tags yet. Create your first tag below.", modifier = Modifier.padding(vertical = 12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    tags.forEach { tag ->
                        val on = tag.id in selected
                        val c = Color(tag.color)
                        val inkOn = if (c.luminance() < 0.48f) Color.White else Color(0xFF171717)
                        Row(
                            Modifier.clip(RoundedCornerShape(50))
                                .background(if (on) c else c.copy(alpha = 0.16f))
                                .combinedClickable(
                                    onClick = { touched = true; selected = if (on) selected - tag.id else selected + tag.id },
                                    onLongClick = { editing = tag })
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (on) Icon(Icons.Default.Check, null, Modifier.size(12.dp), tint = inkOn)
                            Text(tag.name, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1,
                                modifier = Modifier.padding(start = if (on) 3.dp else 0.dp),
                                color = if (on) inkOn else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
                Text("Tap to choose · long-press a tag to edit", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f), modifier = Modifier.padding(top = 6.dp))
                TextButton(onClick = { creating = true }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text("Create a coloured tag")
                }
            }
        },
        confirmButton = { TextButton(onClick = {
            tags.forEach { tag -> vm.tagSongs(tag.id, ids, tag.id in selected) }
            onDismiss()
        }) { Text("Apply tags") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable private fun UserTagEditorDialog(
    title: String, initial: com.khaas.player.data.Tag?, onDismiss: () -> Unit,
    onSave: (String, Int) -> Unit, onDelete: (() -> Unit)? = null
) {
    var name by remember(initial?.id) { mutableStateOf(initial?.name.orEmpty()) }
    var color by remember(initial?.id) { mutableIntStateOf(initial?.color ?: USER_TAG_COLORS.first()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(value = name, onValueChange = { name = it.take(24) }, singleLine = true,
                    label = { Text("Tag name") }, placeholder = { Text("e.g. Rajasthani") })
                Text("Choose colour", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    USER_TAG_COLORS.chunked(5).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            row.forEach { c ->
                                Box(Modifier.size(36.dp).clip(CircleShape).background(Color(c))
                                    .then(if (c == color) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                                    .clickable { color = c }, contentAlignment = Alignment.Center) {
                                    if (c == color) Icon(Icons.Default.Check, null, tint = if (Color(c).luminance() < 0.48f) Color.White else Color.Black)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { if (name.isNotBlank()) onSave(name.trim(), color) }) { Text("Save") } },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Delete") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}
