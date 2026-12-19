package com.khaas.player.ui

import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.border
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import kotlin.math.PI
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.khaas.player.data.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun fmtTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

/** Coloured fallback for covers we can't find, so lists never look empty. */
fun placeholderColors(seed: String): Pair<Color, Color> {
    val h = ((seed.hashCode() and 0x7FFFFFFF) % 360).toFloat()
    fun c(hue: Float, s: Float, v: Float) = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue % 360f, s, v)))
    return c(h, 0.55f, 0.75f) to c(h + 40f, 0.65f, 0.5f)
}

@Composable fun Thumb(
    vm: PlayerVM, id: Long, modifier: Modifier = Modifier, radius: Dp = 10.dp,
    artist: String = "", album: String = "", label: String = "", small: Boolean = false
) {
    val bmp by produceState<Bitmap?>(vm.art.cached(id, small), id, vm.artVersion) {
        if (value == null) {
            if (small) delay(40)   // rows that flash past during a fling are cancelled here, so they never load
            value = vm.art.thumb(id, artist, album, small)
        }
    }
    Box(modifier.clip(RoundedCornerShape(radius)), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) {
            val img = remember(b) { b.asImageBitmap() }
            Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            val (c1, c2) = remember(label, id) { placeholderColors(label.ifBlank { id.toString() }) }
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(c1, c2))), contentAlignment = Alignment.Center) {
                if (label.isNotBlank()) Text(label.trim().take(1).uppercase(), color = Color.White.copy(alpha = 0.92f), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                else Icon(Icons.Default.MusicNote, null, Modifier.size(22.dp), tint = Color.White.copy(alpha = 0.8f))
            }
        }
    }
}

@Composable fun ArtBox(bmp: Bitmap?, modifier: Modifier, radius: Dp) {
    Box(modifier.clip(RoundedCornerShape(radius)).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
        if (bmp != null) {
            val img = remember(bmp) { bmp.asImageBitmap() }
            Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else Icon(Icons.Default.MusicNote, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f))
    }
}

@Composable fun LibraryScreen(vm: PlayerVM, locateRequest: Int = 0) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var q by rememberSaveable { mutableStateOf("") }
    var detail by remember { mutableStateOf<Detail?>(null) }
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var locateSongsRequest by remember { mutableIntStateOf(0) }
    LaunchedEffect(locateRequest) {
        if (locateRequest > 0) {
            // The target must be found in the complete Songs list, not the old search result or a detail page.
            tab = 0
            detail = null
            searching = false
            q = ""
            vm.query.value = ""
            // The search flow is debounced; let its new unfiltered PagingSource become active first.
            delay(220)
            locateSongsRequest = locateRequest
        }
    }
    LaunchedEffect(vm.scrollTopRequest) {
        if (vm.scrollTopPending) { detail = null; tab = 0 }
    }
    LaunchedEffect(vm.pendingDetail) {
        val pd = vm.pendingDetail
        if (pd != null) { searching = false; q = ""; vm.query.value = ""; selectionMode = false; selectedIds = emptySet(); detail = pd; vm.consumePendingDetail() }
    }
    BackHandler(enabled = detail != null) { detail = null }
    BackHandler(enabled = detail == null && selectionMode) { selectionMode = false; selectedIds = emptySet() }
    val d = detail
    if (d != null) { DetailScreen(vm, d) { detail = null }; return }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (selectionMode && tab == 0) "${selectedIds.size} selected" else "Library", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (tab == 0 && !selectionMode) {
                IconButton({ selectionMode = true }) { Icon(Icons.Default.Checklist, "Select multiple songs") }
                SortButton(vm)
            } else if (selectionMode && tab == 0) {
                IconButton({ selectionMode = false; selectedIds = emptySet() }) { Icon(Icons.Default.Close, "Exit selection") }
            }
            IconButton({ searching = !searching; if (!searching) { q = ""; vm.query.value = "" } }) {
                Icon(if (searching) Icons.Default.Close else Icons.Default.Search, null)
            }
            IconButton({ vm.shuffleAll() }) { Icon(Icons.Default.Shuffle, null) }
        }
        if (searching) {
            TextField(
                value = q, onValueChange = { q = it; vm.query.value = it }, singleLine = true,
                placeholder = { Text("Search songs, artists, albums") },
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).glass(RoundedCornerShape(16.dp)),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Songs", "Genres", "Albums", "Artists", "Playlists").forEachIndexed { i, s ->
                GlassChip(selected = tab == i, onClick = {
                    tab = i
                    if (i != 0) { selectionMode = false; selectedIds = emptySet() }
                }, label = { Text(s) })
            }
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.weight(1f).fillMaxWidth().glass(RoundedCornerShape(24.dp))) {
            when (tab) {
                0 -> SongsList(
                    vm, locateSongsRequest, selectionMode, selectedIds,
                    onSelectionMode = { selectionMode = it; if (!it) selectedIds = emptySet() },
                    onSelectedIds = { selectedIds = it }
                )
                1 -> GenrePanel(vm) { detail = Detail(4, it) }
                2 -> AlbumGrid(vm) { detail = Detail(0, it) }
                3 -> ArtistList(vm) { detail = Detail(1, it) }
                else -> PlaylistsScreen(vm) { detail = it }
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable fun SongsList(
    vm: PlayerVM, locateRequest: Int = 0, selectionMode: Boolean = false, selectedIds: Set<Long> = emptySet(),
    onSelectionMode: (Boolean) -> Unit = {}, onSelectedIds: (Set<Long>) -> Unit = {}
) {
    val paged = vm.songs.collectAsLazyPagingItems()
    val listState = rememberLazyListState()
    var locatePulse by remember { mutableIntStateOf(0) }
    var scrubbing by remember { mutableStateOf(false) }      // a finger is on the A-Z strip
    val cur = vm.now?.mediaId
    var addSelectedToPlaylist by remember { mutableStateOf(false) }
    var tagSelected by remember { mutableStateOf(false) }
    if (addSelectedToPlaylist && selectedIds.isNotEmpty()) AddToPlaylistDialog(vm, selectedIds.toList()) { addSelectedToPlaylist = false }
    if (tagSelected && selectedIds.isNotEmpty()) TagSongsDialog(vm, selectedIds.toList()) { tagSelected = false }
    val dockOn = selectionMode && selectedIds.isNotEmpty()
    val favSet by vm.favIds.collectAsState()
    SideEffect {
        SelectionDock.actions = if (!dockOn) emptyList() else listOf(
            DockAction(Icons.Default.SkipNext, "Play next") { vm.playNextIds(selectedIds.toList()); onSelectedIds(emptySet()); onSelectionMode(false) },
            DockAction(Icons.Default.PlaylistAdd, "Playlist") { addSelectedToPlaylist = true },
            DockAction(Icons.Default.Label, "Tags") { tagSelected = true },
            DockAction(Icons.Default.Favorite, "Favourite") {
                val missing = selectedIds.filter { it !in favSet }      // all hearted already: remove the hearts instead
                (if (missing.isEmpty()) selectedIds.toList() else missing).forEach { vm.toggleFav(it) }
                onSelectedIds(emptySet()); onSelectionMode(false)
            }
        )
    }
    DisposableEffect(Unit) { onDispose { SelectionDock.actions = emptyList() } }

    LaunchedEffect(vm.scrollTopRequest) {
        if (vm.scrollTopPending) {
            vm.consumeScrollTop()
            if (listState.firstVisibleItemIndex > 12) listState.scrollToItem(8)
            listState.animateScrollToItem(0)
        }
    }

    LaunchedEffect(locateRequest) {
        val targetId = vm.now?.mediaId
        if (locateRequest <= 0 || targetId == null) return@LaunchedEffect
        // With placeholders enabled, the Paging list represents the full result count and supports distant jumps.
        snapshotFlow { paged.loadState.refresh to paged.itemCount }
            .first { (load, count) -> load is LoadState.NotLoading && count > 0 }
        val index = vm.songPositionInLibrary(targetId)
        if (index >= 0 && index < paged.itemCount) {
            // Gliding through thousands of rows was the lag: jump close in one frame, then ease the last few rows.
            if (listState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
                if (kotlin.math.abs(index - listState.firstVisibleItemIndex) > 10) listState.scrollToItem((index - 5).coerceAtLeast(0))
                listState.animateScrollToItem(index)
            }
            // Accessing the index asks Paging for that page; wait until its row is actually bound before nudging it.
            snapshotFlow { paged[index] }.first { it != null }
            locatePulse = locateRequest
        }
    }

    if (paged.itemCount == 0) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(if (vm.scanning) "Scanning your music…" else "No songs here yet.\nAllow audio access, or check the Folders tab filters.",
                textAlign = TextAlign.Center)
        }
    }
    // A-Z fast scroller: where each letter starts depends on the search text and the sort, so it is recomputed when they change.
    val sortSpec by remember(vm) { vm.rawPrefs.map { it.sortKey to it.sortAsc }.distinctUntilChanged() }
        .collectAsState(vm.rawPrefs.value.let { it.sortKey to it.sortAsc })
    val searchText by vm.query.collectAsState()
    val letters by produceState<PlayerVM.LetterIndex?>(null, sortSpec, searchText, paged.itemCount) {
        delay(250)                                   // the list's own (debounced) search finishes first
        value = vm.songLetters()
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().springBounce(),
            contentPadding = PaddingValues(top = 6.dp, bottom = 6.dp + lensInset() + if (selectionMode && selectedIds.isNotEmpty()) 64.dp else 0.dp)
        ) {
            items(count = paged.itemCount, key = paged.itemKey { it.mediaId }) { i ->
                // no fade/slide animation while jumping with the A-Z strip: rows swap in bulk and the animation made it flicker
                androidx.compose.foundation.layout.Column(if (scrubbing) Modifier else Modifier.animateItem()) {
                val t = paged[i]
                if (t != null) TrackRow(
                    vm, t, t.mediaId == cur,
                    locatePulse = if (t.mediaId == cur) locatePulse else 0,
                    selectionMode = selectionMode,
                    selected = t.mediaId in selectedIds,
                    onToggleSelected = {
                        if (!selectionMode) onSelectionMode(true)
                        onSelectedIds(if (t.mediaId in selectedIds) selectedIds - t.mediaId else selectedIds + t.mediaId)
                    },
                    onLongSelect = {
                        onSelectionMode(true)
                        onSelectedIds(selectedIds + t.mediaId)
                    },
                    onClick = { if (selectionMode) onSelectedIds(if (t.mediaId in selectedIds) selectedIds - t.mediaId else selectedIds + t.mediaId) else vm.playFromLibrary(t) }
                )
            }
            }
        }
        // judged by the letter table's own total, not the live row count, which dips while Paging reloads and would remove the strip mid-drag
        letters?.let { if (it.total >= 30) AlphaScroller(it, listState, paged.itemCount) { s -> scrubbing = s } }
    }
}

/** One button of the selection dock. */
class DockAction(val icon: androidx.compose.ui.graphics.vector.ImageVector, val label: String, val onClick: () -> Unit)

/** What the Songs list wants in the dock right now (empty = no dock). Written by the list, drawn by the main screen above the capsule. */
object SelectionDock {
    var actions by mutableStateOf<List<DockAction>>(emptyList())
}

/** The selection actions in a glass capsule that is a copy of the bottom bar: real lens glass in Lens, the theme's own glass elsewhere. */
@Composable fun SelectionDockBar(modifier: Modifier = Modifier) {
    val actions = SelectionDock.actions
    if (actions.isEmpty()) return
    val ink = MaterialTheme.colorScheme.onSurface
    Row(Modifier.fillMaxWidth().then(modifier).padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.Center) {
        Row(
            Modifier.floatingGlass(RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            actions.forEach { a ->
                Column(
                    Modifier.clip(RoundedCornerShape(50)).clickable(onClick = a.onClick).padding(horizontal = 14.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(a.icon, a.label, Modifier.size(20.dp), tint = ink.copy(alpha = 0.9f))
                    Text(a.label, fontSize = 10.sp, maxLines = 1, color = ink.copy(alpha = 0.75f))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
/** Set once near the top of the app from Settings > Song tags. */
val LocalShowSongTags = compositionLocalOf { true }

@Composable fun TrackRow(
    vm: PlayerVM, t: Track, current: Boolean, onRemove: (() -> Unit)? = null,
    locatePulse: Int = 0, selectionMode: Boolean = false, selected: Boolean = false,
    onToggleSelected: (() -> Unit)? = null, onLongSelect: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    val favs by vm.favIds.collectAsState()
    val tagMap by vm.tagMap.collectAsState()
    val songTags = if (LocalShowSongTags.current) tagMap[t.mediaId].orEmpty() else emptyList()
    val nudgeX = remember(t.mediaId) { Animatable(0f) }
    val density = LocalDensity.current.density
    LaunchedEffect(locatePulse) {
        if (current && locatePulse > 0) {
            nudgeX.snapTo(0f)
            nudgeX.animateTo(8f, tween(durationMillis = 100))
            nudgeX.animateTo(-2f, spring(dampingRatio = 0.35f, stiffness = 750f))
            nudgeX.animateTo(0f, spring(dampingRatio = 0.62f, stiffness = 480f))
        }
    }
    var menu by remember { mutableStateOf(false) }
    var addDlg by remember { mutableStateOf(false) }
    var sceneDlg by remember { mutableStateOf(false) }
    if (addDlg) AddToPlaylistDialog(vm, listOf(t.mediaId)) { addDlg = false }
    if (sceneDlg) SceneChoiceDialog(vm, t.mediaId, t.title, t.artist) { sceneDlg = false }
    val reveal = rememberSwipeRevealState(t.mediaId)
    Box {
        SwipeRevealRow(
            reveal, enabled = !selectionMode, panelWidth = 184.dp,
            actions = {
                RevealAction(Icons.Default.SkipNext, "Play next") { reveal.close(); vm.playNext(t) }
                RevealAction(Icons.Default.QueueMusic, "Add to queue") { reveal.close(); vm.addToQueue(t) }
                RevealAction(if (t.mediaId in favs) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    if (t.mediaId in favs) "Remove from favourites" else "Add to favourites") { reveal.close(); vm.toggleFav(t.mediaId) }
                RevealAction(Icons.Default.MoreVert, "More options") { reveal.close(); menu = true }
            }
        ) {
            Row(
                Modifier.fillMaxWidth().graphicsLayer { translationX = nudgeX.value * density }
                    .combinedClickable(onClick = { if (reveal.isOpen) reveal.close() else if (selectionMode) onToggleSelected?.invoke() else onClick() },
                        onLongClick = { if (onLongSelect != null) onLongSelect() else menu = true })
                    .songFill(t.mediaId, current)
                    .background(if (current) primary.copy(alpha = 0.14f) else Color.Transparent)
                    .themeRowFx(current)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Thumb(vm, t.mediaId, Modifier.size(48.dp), artist = t.artist, album = t.album, label = t.album.ifBlank { t.title }, small = true)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    // The title may wrap to two lines.
                    Text(t.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium,
                        color = if (current) primary else MaterialTheme.colorScheme.onSurface, lineHeight = 17.sp)
                    // tags sit on the artist line itself (tiny), so a tagged song is exactly as tall as an untagged one
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${t.artist} • ${t.album}", maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f), modifier = Modifier.weight(1f, fill = false))
                        if (songTags.isNotEmpty()) { Spacer(Modifier.width(6.dp)); CompactTags(songTags) { vm.openTag(it) } }
                    }
                }
                if (selectionMode) {
                    Icon(if (selected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                        if (selected) "Selected" else "Select song", Modifier.padding(start = 6.dp).size(21.dp),
                        tint = if (selected) primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f))
                }
                if (t.mediaId in favs) { Icon(Icons.Default.Favorite, null, Modifier.size(14.dp), tint = primary); Spacer(Modifier.width(6.dp)) }
                Text(fmtTime(t.durationMs), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
            }
        }
        DropdownMenu(menu && !selectionMode, { menu = false }) {
            DropdownMenuItem({ Text("Play next") }, { menu = false; vm.playNext(t) })
            DropdownMenuItem({ Text("Add to queue") }, { menu = false; vm.addToQueue(t) })
            DropdownMenuItem({ Text("Add to playlist…") }, { menu = false; addDlg = true })
            DropdownMenuItem({ Text("Animation for this song…") }, { menu = false; sceneDlg = true })
            DropdownMenuItem({ Text(if (t.mediaId in favs) "Remove from favourites" else "Add to favourites") }, { menu = false; vm.toggleFav(t.mediaId) })
            if (onRemove != null) DropdownMenuItem({ Text("Remove from this playlist") }, { menu = false; onRemove() })
        }
    }
}


@Composable fun GenrePanel(vm: PlayerVM, onOpen: (String) -> Unit) {
    val genres by vm.genres.collectAsState()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Your music, sorted by genre", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(
                    if (vm.genreScanStatus.isBlank()) "Uses local tags plus multiple online sources when needed." else vm.genreScanStatus,
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f)
                )
            }
            FilledTonalButton(onClick = { vm.improveGenres() }, enabled = !vm.genreScanRunning) {
                if (vm.genreScanRunning) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.AutoAwesome, null, Modifier.size(17.dp))
                }
                Spacer(Modifier.width(6.dp))
                Text(if (vm.genreScanRunning) "Checking…" else "Improve genres")
            }
        }
        if (genres.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text("No genre data yet. Tap Improve genres to classify the library.", textAlign = TextAlign.Center)
            }
        } else {
            LazyVerticalGrid(
                GridCells.Adaptive(145.dp), Modifier.fillMaxSize().springBounce(),
                contentPadding = PaddingValues(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 12.dp + lensInset()), horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(genres, key = { it.name }) { g ->
                androidx.compose.foundation.layout.Column(Modifier.animateItem()) {
                    Column(
                        Modifier.pressScale().clip(RoundedCornerShape(18.dp)).glass(RoundedCornerShape(18.dp))
                            .clickable { onOpen(g.name) }.padding(10.dp)
                    ) {
                        Thumb(vm, g.rep, Modifier.fillMaxWidth().aspectRatio(1.12f), 13.dp, label = g.name)
                        Text(g.name.replaceFirstChar { it.uppercase() }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 7.dp))
                        Text("${g.n} ${if (g.n == 1) "song" else "songs"}", fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f))
                    }
                }
            }
            }
        }
    }
}

@Composable fun AlbumGrid(vm: PlayerVM, onOpen: (String) -> Unit) {
    val albums by vm.albums.collectAsState(initial = emptyList())
    LazyVerticalGrid(
        GridCells.Adaptive(140.dp), Modifier.fillMaxSize().springBounce(), contentPadding = PaddingValues(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 12.dp + lensInset()),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(albums, key = { it.name }) { g ->
                androidx.compose.foundation.layout.Column(Modifier.animateItem()) {
            Column(Modifier.pressScale().clip(RoundedCornerShape(14.dp)).clickable { onOpen(g.name) }) {
                Thumb(vm, g.rep, Modifier.fillMaxWidth().aspectRatio(1f), 14.dp, artist = g.sub, album = g.name, label = g.name)
                Text(g.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 6.dp))
                Text(g.sub, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
            }
        }
            }
    }
}

@Composable fun ArtistList(vm: PlayerVM, onOpen: (String) -> Unit) {
    val artists by vm.artists.collectAsState(initial = emptyList())
    LazyColumn(Modifier.fillMaxSize().springBounce(), contentPadding = PaddingValues(top = 6.dp, bottom = 6.dp + lensInset())) {
        items(artists, key = { it.name }) { g ->
                androidx.compose.foundation.layout.Column(Modifier.animateItem()) {
            Row(Modifier.fillMaxWidth().clickable { onOpen(g.name) }.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Thumb(vm, g.rep, Modifier.size(48.dp), 24.dp, label = g.name, small = true)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(g.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                    Text("${g.n} songs", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
                }
            }
        }
            }
    }
}

@Composable fun DetailScreen(vm: PlayerVM, d: Detail, onBack: () -> Unit) {
    var rows by remember(d) { mutableStateOf<List<Track>>(emptyList()) }
    LaunchedEffect(d) {
        rows = when (d.kind) {
            0 -> withContext(Dispatchers.IO) { vm.db.tracks().byAlbum(d.name) }
            1 -> withContext(Dispatchers.IO) { vm.db.tracks().byArtist(d.name) }
            2 -> vm.smartList(d.name)
            4 -> vm.genreTracks(d.name)
            5 -> withContext(Dispatchers.IO) { vm.db.tags().tracksWith(d.id) }
            else -> vm.playlistTracks(d.id)
        }
    }
    val isPlaylist = d.kind == 3
    val isGenre = d.kind == 4
    var editing by remember(d) { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val cur = vm.now?.mediaId
    if (renaming) NameDialog("Rename playlist", d.name, "Rename", { vm.renamePlaylist(d.id, it); onBack() }, { renaming = false })
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text("Delete playlist?") }, text = { Text("\"${d.name}\" will be deleted. Your songs are not touched.") },
        confirmButton = { TextButton({ vm.deletePlaylist(d.id); deleting = false; onBack() }) { Text("Delete") } },
        dismissButton = { TextButton({ deleting = false }) { Text("Cancel") } })
    fun move(i: Int, delta: Int) {
        val j = i + delta
        if (j !in rows.indices) return
        val m = rows.toMutableList(); val x = m.removeAt(i); m.add(j, x)
        rows = m; vm.reorderPlaylist(d.id, m.map { it.mediaId })
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.Default.KeyboardArrowDown, null, Modifier.size(30.dp)) }
            Text(if (isGenre) "Genre · ${d.name}" else if (d.kind == 5) "Tag · ${d.name}" else d.title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (isPlaylist) Box {
                IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "Playlist options") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text(if (editing) "Done reordering" else "Reorder / remove") }, { menu = false; editing = !editing })
                    DropdownMenuItem({ Text("Rename") }, { menu = false; renaming = true })
                    DropdownMenuItem({ Text("Delete playlist") }, { menu = false; deleting = true })
                }
            }
        }
        Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button({ vm.playList(rows, 0) }, enabled = rows.isNotEmpty()) { Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text("Play") }
            FilledTonalButton({ vm.playList(rows.shuffled(), 0) }, enabled = rows.isNotEmpty()) { Icon(Icons.Default.Shuffle, null); Spacer(Modifier.width(6.dp)); Text("Shuffle") }
        }
        Box(Modifier.weight(1f).fillMaxWidth().glass(RoundedCornerShape(24.dp))) {
            if (rows.isEmpty()) Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(when (d.kind) { 2 -> "Nothing here yet."; 3 -> "Empty playlist.\nLong-press any song and choose Add to playlist."; 4 -> "No songs in this genre."; 5 -> "No songs have this tag."; else -> "No songs." }, textAlign = TextAlign.Center)
            }
            LazyColumn(Modifier.fillMaxSize().springBounce(), contentPadding = PaddingValues(top = 6.dp, bottom = 6.dp + lensInset())) {
                items(rows.size, key = { rows[it].mediaId }) { i ->
                androidx.compose.foundation.layout.Column(Modifier.animateItem()) {
                    val t = rows[i]
                    if (isPlaylist && editing) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                Text(t.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
                            }
                            IconButton({ move(i, -1) }, enabled = i > 0) { Icon(Icons.Default.KeyboardArrowUp, "Move up") }
                            IconButton({ move(i, 1) }, enabled = i < rows.size - 1) { Icon(Icons.Default.KeyboardArrowDown, "Move down") }
                            IconButton({ rows = rows.filter { it.mediaId != t.mediaId }; vm.removeFromPlaylist(d.id, t.mediaId) }) { Icon(Icons.Default.Close, "Remove") }
                        }
                    } else {
                        TrackRow(vm, t, t.mediaId == cur,
                            onRemove = if (isPlaylist) ({ rows = rows.filter { it.mediaId != t.mediaId }; vm.removeFromPlaylist(d.id, t.mediaId) }) else null
                        ) { vm.playList(rows, i) }
                    }
                }
            }
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable fun MiniPlayer(vm: PlayerVM, now: Now, onOpen: () -> Unit, onDismiss: () -> Unit = {}) {
    val density = LocalDensity.current.density
    val prefs by vm.prefs.collectAsState()
    val gestures = prefs.gestures
    val verticalDrag = remember { Animatable(0f) }
    val dragScope = rememberCoroutineScope()
    val sideDrag = remember { Animatable(0f) }
    // Lens: the long slab is the SAME glass as the tab capsule (full pill, same refraction zone, same rim). Before, it was a
    // 20 dp rounded box whose rim was covered by a flat progress strip, so it looked like a different material.
    val lens = LocalLens.current
    val reduce = LocalReduceMotion.current
    val fxMini = LocalAppTheme.current.isFx
    Column(
        Modifier.padding(horizontal = 14.dp, vertical = 3.dp).fillMaxWidth()
            .graphicsLayer { translationY = verticalDrag.value }
            .then(if (fxMini) Modifier.fxPanel() else Modifier.floatingGlass(if (lens) RoundedCornerShape(50) else RoundedCornerShape(20.dp), if (lens) 999f else 20f))
            .pointerInput(gestures) {
                var acc = 0f
                detectVerticalDragGestures(
                    onDragStart = { acc = 0f },
                    onDragEnd = {
                        if (gestures) {
                            if (acc < -56f * density) onOpen()
                            else if (acc > 56f * density) onDismiss() // tuck away only; audio keeps playing
                        }
                        dragScope.launch { verticalDrag.animateTo(0f, spring(dampingRatio = 0.7f, stiffness = 400f)) }
                    },
                    onDragCancel = { dragScope.launch { verticalDrag.animateTo(0f, spring(dampingRatio = 0.7f, stiffness = 400f)) } }
                ) { change, dy ->
                    acc += dy
                    if (gestures) dragScope.launch { verticalDrag.snapTo((verticalDrag.value + dy).coerceIn(-36f * density, 72f * density)) }
                    change.consume()
                }
            }
            .pointerInput(gestures) {
                var acc = 0f
                detectHorizontalDragGestures(
                    onDragStart = { acc = 0f },
                    onDragEnd = {
                        if (gestures) { if (acc > 110f) vm.prev() else if (acc < -110f) vm.next() }
                        dragScope.launch { sideDrag.animateTo(0f, spring(dampingRatio = 0.7f, stiffness = 400f)) }
                    },
                    onDragCancel = { dragScope.launch { sideDrag.animateTo(0f) } }
                ) { change, d ->
                    acc += d
                    if (gestures) dragScope.launch { sideDrag.snapTo(acc.coerceIn(-220f, 220f)) }
                    change.consume()
                }
            }
            .clickable(onClick = onOpen)
    ) {
        Row(Modifier.padding(horizontal = if (lens) 12.dp else 8.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            AnimatedContent(
                targetState = now.mediaId,
                transitionSpec = {
                    if (reduce) (androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None)
                    else (slideInHorizontally { w -> w } + fadeIn()) togetherWith (slideOutHorizontally { w -> -w } + fadeOut())
                },
                label = "miniSong",
                modifier = Modifier.weight(1f).graphicsLayer { translationX = sideDrag.value }
            ) { id ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    ArtBox(now.art, (if (id == now.mediaId) Modifier.morph("art", false) else Modifier).size(38.dp), 10.dp)
                    Spacer(Modifier.width(10.dp))
                    Column((if (id == now.mediaId) Modifier.morph("title", false) else Modifier).weight(1f)) {
                        Text(now.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text(now.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
                    }
                }
            }
            IconButton({ vm.toggle() }, Modifier.size(40.dp).pressScale()) { PlayPauseIcon(vm.playing, Modifier.size(24.dp), androidx.compose.material3.LocalContentColor.current) }
            IconButton({ vm.next() }, Modifier.size(40.dp).pressScale()) { Icon(Icons.Default.SkipNext, null, Modifier.size(22.dp)) }
        }
        MiniProgress(vm)
    }
}

@Composable fun MiniProgress(vm: PlayerVM) {
    if (LocalAppTheme.current.isFx) {
        FxMiniProgress({ (vm.posMs.toFloat() / vm.durMs.coerceAtLeast(1L)).coerceIn(0f, 1f) }, vm.playing)
        return
    }
    val lens = LocalLens.current
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = if (lens) 0.10f else 0.12f)
    val primary = MaterialTheme.colorScheme.primary
    val aurora = remember { Brush.horizontalGradient(listOf(Color(0xFF3E7BFF), Color(0xFF8A5CFF), Color(0xFF19D3C5))) }
    val modifier = if (lens) Modifier.padding(start = 24.dp, end = 24.dp, bottom = 7.dp).fillMaxWidth().height(3.dp)
        else Modifier.fillMaxWidth().height(2.dp)
    Box(modifier.drawBehind {
        val radius = androidx.compose.ui.geometry.CornerRadius(size.height / 2f)
        drawRoundRect(track, cornerRadius = radius)
        val fraction = (vm.posMs.toFloat() / vm.durMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
        if (fraction > 0f) {
            val progressSize = Size(size.width * fraction, size.height)
            if (lens) drawRoundRect(brush = aurora, size = progressSize, cornerRadius = radius)
            else drawRoundRect(color = primary, size = progressSize, cornerRadius = radius)
        }
    })
}

/**
 * Small floating glass pill. Only the selected tab shows its name.
 * A glass bubble slides (and stretches) from tab to tab with a spring, instead of the highlight just switching on.
 */
@Composable fun BottomBar(sel: Int, showHome: Boolean = true, trailing: (@Composable () -> Unit)? = null, onSel: (Int) -> Unit) {
    // tab numbers never change (0 Home · 1 Library · 2 EQ · 3 Settings); switching Home off only hides its button
    val all = listOf("Home" to Icons.Default.Home, "Library" to Icons.Default.LibraryMusic,
        "EQ" to Icons.Default.Equalizer, "Settings" to Icons.Default.Settings)
    val accent = MaterialTheme.colorScheme.primary
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
    val density = LocalDensity.current
    val xs = remember { mutableStateListOf(0f, 0f, 0f, 0f) }       // where each tab is inside the row (px)
    val ws = remember { mutableStateListOf(0f, 0f, 0f, 0f) }       // how wide each tab is right now (px, animates open/closed)
    val still = LocalReduceMotion.current
    // Kept as State (not read by delegate): the glide is read only in layout / draw, so a tab switch never recomposes the bar 60 times a second.
    val bubbleX = animateFloatAsState(xs[sel], if (still) snap() else spring(dampingRatio = 0.62f, stiffness = 420f), label = "bubbleX")
    val bubbleW = animateFloatAsState(ws[sel], if (still) snap() else spring(dampingRatio = 0.7f, stiffness = 380f), label = "bubbleW")
    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(top = 2.dp, bottom = 6.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.floatingGlass(RoundedCornerShape(50)).padding(horizontal = 6.dp, vertical = 4.dp)) {
            if (ws[sel] > 0f) Box(
                Modifier.offset { IntOffset(bubbleX.value.roundToInt(), 0) }
                    .layout { measurable, _ ->
                        val bw = bubbleW.value.roundToInt().coerceAtLeast(0); val bh = 36.dp.roundToPx()
                        val pl = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(bw, bh))
                        layout(bw, bh) { pl.place(0, 0) }
                    }
                    .clip(RoundedCornerShape(50))
                    .background(accent.copy(alpha = 0.22f))
                    .border(1.dp, Color.White.copy(alpha = 0.26f), RoundedCornerShape(50))
            )
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                all.forEachIndexed { i, (label, icon) ->
                    if (i == 0 && !showHome) return@forEachIndexed
                    val on = i == sel
                    val bounce by animateFloatAsState(if (on && !still) 1.18f else 1f, spring(dampingRatio = 0.35f, stiffness = 400f), label = "tabBounce")
                    Row(Modifier
                        .onGloballyPositioned { c ->
                            val x = c.positionInParent().x; val w = c.size.width.toFloat()
                            if (xs[i] != x) xs[i] = x
                            if (ws[i] != w) ws[i] = w
                        }
                        .pressScale().clip(RoundedCornerShape(50)).then(if (still) Modifier else Modifier.animateContentSize(spring(dampingRatio = 0.5f, stiffness = 500f)))
                        .clickable { onSel(i) }
                        .padding(horizontal = if (on) 13.dp else 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (LocalAppTheme.current.isFx) FxTabIcon(i, if (on) accent else dim, on, Modifier.graphicsLayer { scaleX = bounce; scaleY = bounce })
                        else Icon(icon, null, Modifier.size(20.dp).graphicsLayer { scaleX = bounce; scaleY = bounce }, tint = if (on) accent else dim)
                        if (on) { Spacer(Modifier.width(6.dp)); Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = accent) }
                    }
                }
            }
        }
        trailing?.invoke()
    }
}


/** Heart silhouette used by the Magenta Doodle mini player. */
private object DoodleMiniShape : androidx.compose.ui.graphics.Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
        density: androidx.compose.ui.unit.Density
    ): androidx.compose.ui.graphics.Outline {
        val w = size.width
        val h = size.height
        val path = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * 0.5f, h * 0.92f)
            cubicTo(w * 0.31f, h * 0.78f, w * 0.04f, h * 0.57f, w * 0.08f, h * 0.31f)
            cubicTo(w * 0.11f, h * 0.08f, w * 0.39f, h * 0.02f, w * 0.5f, h * 0.25f)
            cubicTo(w * 0.61f, h * 0.02f, w * 0.89f, h * 0.08f, w * 0.92f, h * 0.31f)
            cubicTo(w * 0.96f, h * 0.57f, w * 0.69f, h * 0.78f, w * 0.5f, h * 0.92f)
            close()
        }
        return androidx.compose.ui.graphics.Outline.Generic(path)
    }
}

/** Cut-corner web badge: the mesh is drawn over the cover so the orb reads as a spider web, not a plain circle. */
private object SpiderMiniShape : androidx.compose.ui.graphics.Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
        density: androidx.compose.ui.unit.Density
    ): androidx.compose.ui.graphics.Outline {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h / 2f
        val radius = minOf(w, h) * 0.49f
        val path = androidx.compose.ui.graphics.Path()
        for (i in 0 until 8) {
            val a = (-PI / 8.0 + i * PI / 4.0)
            val x = cx + kotlin.math.cos(a).toFloat() * radius
            val y = cy + kotlin.math.sin(a).toFloat() * radius
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return androidx.compose.ui.graphics.Outline.Generic(path)
    }
}

/**
 * The mini player as a clear liquid-glass circle that sits in the same row as the tab capsule.
 * Cover art inside, a thin white ring around it fills with the song's progress.
 * Tap = open the player · double tap = play / pause · swipe up = open · swipe down = tuck away (music keeps playing) ·
 * swipe left / right = next / previous. A small play mark shows on the cover while paused.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable fun MiniOrb(vm: PlayerVM, now: Now, onOpen: () -> Unit, onDismiss: () -> Unit) {
    val density = LocalDensity.current.density
    val drag = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val prefs by vm.prefs.collectAsState()
    val gestures = prefs.gestures
    val reduceOrb = LocalReduceMotion.current
    val theme = LocalAppTheme.current
    val doodleOrb = theme == AppTheme.DOODLE
    val spiderOrb = theme == AppTheme.SPIDER
    val badgeShape: androidx.compose.ui.graphics.Shape = when {
        doodleOrb -> DoodleMiniShape
        spiderOrb -> SpiderMiniShape
        else -> CircleShape
    }
    val themedModifier = when {
        doodleOrb -> Modifier
            .clip(badgeShape)
            .background(Brush.verticalGradient(listOf(Color(0xFFFFB4E0), Color(0xFFD1127F))))
            .border(1.8.dp, Brush.linearGradient(listOf(DoodlePink, DoodleMagentaBright, DoodlePurple)), badgeShape)
        spiderOrb -> Modifier
            .clip(badgeShape)
            .background(SpiderInk)
            .border(1.8.dp, Brush.linearGradient(listOf(SpiderCyan, SpiderRed, SpiderPink)), badgeShape)
        theme.isPack -> {
            val op = packPal(theme, LocalDark.current)
            Modifier.clip(CircleShape)
                .background(Brush.verticalGradient(listOf(op.surface, op.bg)))
                .border(1.8.dp, Brush.linearGradient(listOf(op.a, op.b, op.c)), CircleShape)
        }
        else -> Modifier.floatingGlass(CircleShape, 23f)
    }
    Box(
        Modifier.padding(start = 10.dp).size(50.dp)
            .graphicsLayer { translationY = drag.value }
            .then(themedModifier)
            .pointerInput(gestures) {
                var acc = 0f
                detectVerticalDragGestures(
                    onDragStart = { acc = 0f },
                    onDragEnd = {
                        if (gestures) { if (acc < -40f * density) onOpen() else if (acc > 40f * density) onDismiss() }
                        scope.launch { drag.animateTo(0f, spring(dampingRatio = 0.7f, stiffness = 400f)) }
                    },
                    onDragCancel = { scope.launch { drag.animateTo(0f, spring(dampingRatio = 0.7f, stiffness = 400f)) } }
                ) { change, dy ->
                    acc += dy
                    if (gestures) scope.launch { drag.snapTo((drag.value + dy).coerceIn(-30f * density, 60f * density)) }
                    change.consume()
                }
            }
            .pointerInput(gestures) {
                var acc = 0f
                detectHorizontalDragGestures(
                    onDragStart = { acc = 0f },
                    onDragEnd = { if (gestures) { if (acc > 60f * density) vm.prev() else if (acc < -60f * density) vm.next() } }
                ) { change, d -> acc += d; change.consume() }
            }
            .combinedClickable(onClick = onOpen, onDoubleClick = { vm.toggle() })
            .drawBehind {
                val frac = (vm.posMs.toFloat() / vm.durMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
                val sw = 2.2.dp.toPx()
                val inset = sw / 2f + 2.dp.toPx()
                if (!doodleOrb && !spiderOrb) {
                    val tl = Offset(inset, inset)
                    val sz = Size(size.width - 2 * inset, size.height - 2 * inset)
                    drawArc(Color.White.copy(alpha = 0.14f), 0f, 360f, false, tl, sz, style = Stroke(sw))
                    if (frac > 0f) drawArc(Color.White.copy(alpha = 0.92f), -90f, 360f * frac, false, tl, sz, style = Stroke(sw, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                } else if (doodleOrb) {
                    // The heart gets its progress halo as an overlay after the cover art is drawn.
                } else {
                    // Eight radial strands and curved web rings; progress follows the outer web rim.
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val radius = size.minDimension * 0.46f
                    for (i in 0 until 8) {
                        val angle = -PI.toFloat() / 8f + i * PI.toFloat() / 4f
                        drawLine(SpiderCyan.copy(alpha = 0.52f), c, Offset(c.x + kotlin.math.cos(angle) * radius, c.y + kotlin.math.sin(angle) * radius), 0.85.dp.toPx())
                    }
                    for (ring in 1..4) {
                        val r = radius * ring / 4f
                        val path = androidx.compose.ui.graphics.Path()
                        for (i in 0..8) {
                            val a = -PI.toFloat() / 8f + i * PI.toFloat() / 4f
                            val point = Offset(c.x + kotlin.math.cos(a) * r, c.y + kotlin.math.sin(a) * r)
                            if (i == 0) path.moveTo(point.x, point.y) else path.quadraticBezierTo(
                                c.x + kotlin.math.cos(a - PI.toFloat() / 8f) * r * 0.88f,
                                c.y + kotlin.math.sin(a - PI.toFloat() / 8f) * r * 0.88f,
                                point.x, point.y
                            )
                        }
                        drawPath(path, if (ring % 2 == 0) SpiderPink.copy(alpha = 0.58f) else Color.White.copy(alpha = 0.38f), style = Stroke(0.75.dp.toPx()))
                    }
                    drawArc(Color.White.copy(alpha = 0.16f), 0f, 360f, false, Offset(inset, inset), Size(size.width - 2 * inset, size.height - 2 * inset), style = Stroke(sw))
                    if (frac > 0f) drawArc(SpiderRedBright, -90f, 360f * frac, false, Offset(inset, inset), Size(size.width - 2 * inset, size.height - 2 * inset), style = Stroke(sw, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                }
            },
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = now.mediaId,
            transitionSpec = {
                if (reduceOrb) (androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None)
                else (fadeIn(tween(220)) togetherWith fadeOut(tween(160)))
            },
            label = "orbArt"
        ) { _ ->
            when {
                doodleOrb -> {
                    val art = now.art
                    if (art != null) {
                        val image = remember(art) { art.asImageBitmap() }
                        Image(image, null, Modifier.fillMaxSize().padding(5.dp).clip(DoodleMiniShape), contentScale = ContentScale.Crop)
                    } else {
                        Box(Modifier.fillMaxSize().padding(5.dp).clip(DoodleMiniShape), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Favorite, null, Modifier.size(19.dp), tint = Color.White.copy(alpha = 0.88f))
                        }
                    }
                }
                spiderOrb -> ArtBox(now.art, Modifier.size(23.dp).clip(CircleShape).border(1.dp, Color.White.copy(alpha = 0.72f), CircleShape), 50.dp)
                else -> ArtBox(now.art, Modifier.size(34.dp), 17.dp)
            }
        }
        if (doodleOrb) Canvas(Modifier.fillMaxSize()) {
            val frac = (vm.posMs.toFloat() / vm.durMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
            val tl = Offset(size.width * 0.22f, size.height * 0.20f)
            val sz = Size(size.width * 0.56f, size.height * 0.56f)
            drawArc(Color.White.copy(alpha = 0.28f), 0f, 360f, false, tl, sz, style = Stroke(1.dp.toPx()))
            if (frac > 0f) drawArc(Color.White.copy(alpha = 0.96f), -90f, 360f * frac, false, tl, sz, style = Stroke(1.8.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
        }
        if (!vm.playing) {
            val overlayShape = when {
                doodleOrb -> DoodleMiniShape
                spiderOrb -> SpiderMiniShape
                else -> CircleShape
            }
            Box(Modifier.fillMaxSize().clip(overlayShape).background(Color.Black.copy(alpha = if (spiderOrb) 0.30f else 0.24f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.PlayArrow, null, Modifier.size(if (doodleOrb) 19.dp else 20.dp), tint = Color.White)
            }
        }
    }
}


/** Tiny song tags: up to 3 small clickable labels (+n for the rest). Tapping one opens all songs with that tag. Fixed small height. */
@Composable fun CompactTags(tags: List<com.khaas.player.data.Tag>, onTag: (com.khaas.player.data.Tag) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        tags.take(3).forEach { tg ->
            val c = Color(tg.color)
            Text(tg.name, fontSize = 8.sp, lineHeight = 9.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (c.luminance() < 0.48f) Color.White else Color(0xFF171717),
                modifier = Modifier.widthIn(max = 54.dp).clip(RoundedCornerShape(50)).background(c)
                    .clickable { onTag(tg) }.padding(horizontal = 5.dp, vertical = 2.dp))
        }
        if (tags.size > 3) Text("+${tags.size - 3}", fontSize = 8.sp, lineHeight = 9.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
    }
}
