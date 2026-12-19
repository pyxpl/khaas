package com.khaas.player.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.khaas.player.data.Track
import com.khaas.player.settings.homeShows
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sin

/** What a mini list shows. [load] runs off the main thread when the sheet opens. */
private class ListSpec(val title: String, val subtitle: String, val icon: ImageVector, val load: suspend () -> List<Track>)

/** Home's entrance animation plays once per app run; coming back to the tab never replays it. */
private object HomeIntro { var played = false }

/** True only while Home is on screen, the app is in front and nothing covers or drags it. Read inside small leaf composables only. */
private fun homeMotionOn() = AppState.foreground && !AppState.playerOpen && !AppState.pagerMoving && !AppState.gameOpen

/**
 * Home: today's picture is the backdrop of the top of the page (nothing sits on it), the now-playing card rises over its bottom edge,
 * then big cover cards, photo-collage mixes, artists and genres. Upcoming festivals are small chips at the very end.
 *
 * Smoothness: sections enter once (graphicsLayer, no recomposition), the backdrop's parallax is read in the layer only, every running
 * animation stops while the player covers the app or a page is dragged, and nothing re-queries the database while the player is open.
 */
@Composable fun HomeScreen(vm: PlayerVM, onLibrary: () -> Unit, onOpenPlayer: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val ink = MaterialTheme.colorScheme.onSurface
    val dim = ink.copy(alpha = 0.62f)
    val db = vm.db
    val x by rememberExtra()
    val favIds by vm.favIds.collectAsState()
    val hp by vm.prefs.collectAsState()
    fun on(id: String) = hp.homeShows(id)
    val genres by vm.genres.collectAsState(initial = emptyList())
    val tagMap by vm.tagMap.collectAsState()
    val greeting = rememberGreeting()
    var fullPicture by remember { mutableStateOf(false) }

    // The song id the lists were last built for. It only moves while the player is closed, so a track change under the open
    // player never makes Home redo its queries behind the scenes.
    var listsFor by remember { mutableStateOf(vm.now?.mediaId) }
    LaunchedEffect(Unit) {
        snapshotFlow { if (AppState.playerOpen) -2L else (vm.now?.mediaId ?: -1L) }.collect { id -> if (id != -2L) listsFor = if (id == -1L) null else id }
    }
    LaunchedEffect(Unit) { delay(1600); HomeIntro.played = true }

    val recent by produceState(HomeCache.recent, listsFor) { value = withContext(Dispatchers.IO) { HomeCache.recent(db) } }
    val most by produceState(HomeCache.most, listsFor) { value = withContext(Dispatchers.IO) { HomeCache.most(db) } }
    val added by produceState(HomeCache.added) { value = withContext(Dispatchers.IO) { HomeCache.added(db) } }
    val favs by produceState(HomeCache.favs, favIds) { value = withContext(Dispatchers.IO) { HomeCache.favs(db) } }
    val songCount by produceState(HomeCache.songCount) { value = withContext(Dispatchers.IO) { HomeCache.songCount(db) } }
    val musicCounts by produceState(HomeMusicCounts(), songCount, tagMap) {
        value = vm.homeMusicCounts()
    }
    val albumCount by produceState(HomeCache.albumCount, songCount) { value = withContext(Dispatchers.IO) { HomeCache.albumCount(db) } }
    val artistCount by produceState(HomeCache.artistCount, songCount) { value = withContext(Dispatchers.IO) { HomeCache.artistCount(db) } }
    val topArtists by produceState(HomeCache.topArtists, songCount) { value = withContext(Dispatchers.IO) { HomeCache.topArtists(db) } }
    val insights by produceState<PlayerVM.Insights?>(null) { value = runCatching { vm.insights(7) }.getOrNull() }

    var roll by remember { mutableIntStateOf(0) }
    val picks by produceState(emptyList<Track>(), roll, songCount) { value = withContext(Dispatchers.IO) { db.tracks().randomSongs(30) } }
    val rediscover by produceState(emptyList<Track>(), songCount, roll) { value = withContext(Dispatchers.IO) { db.tracks().neverPlayed(30) } }

    var showInsights by remember { mutableStateOf(false) }
    if (showInsights) InsightsDialog(vm) { showInsights = false }
    var sheet by remember { mutableStateOf<ListSpec?>(null) }
    val spec = sheet
    if (spec != null) TrackListSheet(vm, spec.title, spec.subtitle, spec.icon, spec.load) { sheet = null }
    if (fullPicture) GreetingFullView(greeting.info) { fullPicture = false }

    fun showList(title: String, sub: String, icon: ImageVector, load: suspend () -> List<Track>) { sheet = ListSpec(title, sub, icon, load) }
    fun openLoaded(title: String, sub: String, icon: ImageVector, l: List<Track>) = showList(title, sub, icon) { l }

    val scroll = rememberLazyListState()
    val pic = x.showGreeting
    val fg = if (pic) Color.White else ink
    val fgDim = if (pic) Color.White.copy(alpha = 0.78f) else dim
    val noRipple = remember { MutableInteractionSource() }

    Box(Modifier.fillMaxSize()) {
        if (pic) GreetingBackdrop(
            greeting.info.picture,
            { if (scroll.firstVisibleItemIndex == 0) scroll.firstVisibleItemScrollOffset else 100_000 },
            Modifier.fillMaxWidth().height(540.dp)
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize().springBounce(),
            state = scroll,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = lensInset() + 16.dp)
        ) {
            // Header + hero stay as the first lazy item; every remaining Home section is composed only near the viewport.
            item(key = "home-header-hero") {
                Column {
                    Reveal(0) {
                        Column {
                            HomeTop(fg, fgDim, pic, onShuffle = { vm.shuffleAll() }, onHide = { saveExtra(ctx) { it.copy(showGreeting = false) } },
                                onShow = { saveExtra(ctx) { it.copy(showGreeting = true) } })
                            if (pic) Column(Modifier.padding(top = 10.dp, start = 4.dp, end = 40.dp)) {
                                if (greeting.info.festival) {
                                    Text("TODAY", fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold, color = Color.White,
                                        modifier = Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.9f)).padding(horizontal = 10.dp, vertical = 3.dp))
                                    greeting.info.title?.let { Text(it, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, modifier = Modifier.padding(top = 8.dp), style = MaterialTheme.typography.headlineMedium.copy(shadow = Shadow(Color.Black.copy(alpha = 0.5f), Offset(0f, 2f), 10f))) }
                                }
                                Text(greeting.info.line, fontSize = 14.sp, color = Color.White.copy(alpha = 0.92f), modifier = Modifier.padding(top = 4.dp),
                                    style = MaterialTheme.typography.bodyMedium.copy(shadow = Shadow(Color.Black.copy(alpha = 0.5f), Offset(0f, 1f), 8f)))
                            }
                        }
                    }
                    Spacer(Modifier.height(if (pic) 190.dp else 6.dp).fillMaxWidth().then(
                        if (pic) Modifier.clickable(interactionSource = noRipple, indication = null) { fullPicture = true } else Modifier
                    ))
                    if (x.homeHero) Reveal(2) { HeroSlot(vm, recent, added, onOpenPlayer) }
                }
            }

            item(key = "home-actions") {
                Column {
                    Spacer(Modifier.height(16.dp))
                    if (on("pills")) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 2.dp)) {
                            item { ActionPill("Shuffle all", Icons.Default.Shuffle, filled = true) { vm.shuffleAll() } }
                            item { ActionPill("Favourites", Icons.Default.Favorite) { openLoaded("Favourites", "Songs you hearted", Icons.Default.Favorite, favs) } }
                            item { ActionPill("Recent", Icons.Default.History) { openLoaded("Recently played", "Latest first", Icons.Default.History, recent) } }
                            item { ActionPill("Top songs", Icons.Default.TrendingUp) { showList("Most played", "Your top songs", Icons.Default.TrendingUp) { db.stats().mostPlayed() } } }
                            item { ActionPill("All songs", Icons.Default.LibraryMusic) { showList("All songs", "Your whole library, A to Z", Icons.Default.LibraryMusic) { db.tracks().allSongs() } } }
                            item { ActionPill("Games", Icons.Default.SportsEsports) { com.khaas.player.games.Games.open = true } }
                        }
                    }
                    val ins = insights
                    if (on("week") && ins != null && ins.allMs > 0L) {
                        val min = ins.totalMs / 60_000L
                        val time = if (min >= 60) "${min / 60}h ${min % 60}m" else "${min}m"
                        Row(
                            Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(ink.copy(alpha = 0.06f)).clickable { showInsights = true }.padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.GraphicEq, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Text("This week  $time" + if (ins.streak > 1) "  ·  ${ins.streak} day streak" else "", Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Icon(Icons.Default.ChevronRight, null, Modifier.size(18.dp), tint = dim)
                        }
                    }
                }
            }

            if (on("jump")) item(key = "home-jump-back") {
                CoverRow("Jump back in", recent, vm) { openLoaded("Recently played", "Latest first", Icons.Default.History, recent) }
            }

            if (on("mixes")) item(key = "home-mixes") {
                Column {
                    SectionHead("Made for you", trailing = {
                        IconButton({ roll++ }, Modifier.size(30.dp)) { Icon(Icons.Default.Refresh, "Roll new picks", Modifier.size(18.dp), tint = dim) }
                    })
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(horizontal = 2.dp)) {
                        item { MixCard(vm, "Random picks", "30 songs, freshly rolled", Icons.Default.AutoAwesome, picks) { openLoaded("Random picks", "Tap refresh on Home for a new set", Icons.Default.AutoAwesome, picks) } }
                        item { MixCard(vm, "On repeat", "What you keep coming back to", Icons.Default.Repeat, most.take(20)) { openLoaded("On repeat", "Your most played songs", Icons.Default.Repeat, most.take(20)) } }
                        item { MixCard(vm, "Rediscover", "Songs you haven't played yet", Icons.Default.Explore, rediscover) { openLoaded("Rediscover", "Never played, or long forgotten", Icons.Default.Explore, rediscover) } }
                    }
                }
            }

            if (on("added")) item(key = "home-added") { CoverRow("Recently added", added, vm) { showList("Recently added", "Newest in your library", Icons.Default.NewReleases) { db.tracks().recentlyAdded() } } }
            if (on("repeat")) item(key = "home-repeat") { CoverRow("On repeat", most, vm) { showList("Most played", "Your top songs", Icons.Default.TrendingUp) { db.stats().mostPlayed() } } }
            if (on("favs")) item(key = "home-favourites") { CoverRow("Favourites", favs.take(30), vm) { openLoaded("Favourites", "Songs you hearted", Icons.Default.Favorite, favs) } }

            if (on("artists") && topArtists.isNotEmpty()) item(key = "home-artists") {
                Column {
                    SectionHead("Artists")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = 2.dp)) {
                        itemsIndexed(topArtists, key = { _, a -> "a-${a.name}" }) { _, a ->
                            Column(Modifier.width(92.dp).pressScale().clip(RoundedCornerShape(16.dp)).clickable {
                                showList(a.name, "${a.n} songs", Icons.Default.Person) { withContext(Dispatchers.IO) { db.tracks().byArtist(a.name) } }
                            }, horizontalAlignment = Alignment.CenterHorizontally) {
                                Thumb(vm, a.rep, Modifier.size(92.dp), 46.dp, label = a.name)
                                Text(a.name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 7.dp))
                            }
                        }
                    }
                }
            }

            if (on("genres") && genres.isNotEmpty()) item(key = "home-genres") {
                Column {
                    SectionHead("Genres")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 2.dp)) {
                        itemsIndexed(genres.take(16), key = { _, g -> "g-${g.name}" }) { i, g ->
                            val nice = g.name.replaceFirstChar { it.uppercase() }
                            GenrePill(nice, g.n, GENRE_COLORS[i % GENRE_COLORS.size]) { showList(nice, "Genre", Icons.Default.Album) { vm.genreTracks(g.name) } }
                        }
                    }
                }
            }

            if (on("genrechart") && genres.isNotEmpty()) item(key = "home-genre-chart") {
                Column {
                    SectionHead("Your music mix")
                    GenreDonut(genres, songCount, musicCounts) { raw ->
                        val nice = raw.replaceFirstChar { it.uppercase() }
                        showList(nice, "Genre", Icons.Default.Album) { vm.genreTracks(raw) }
                    }
                }
            }

            if (on("library") || (on("upcoming") && greeting.upcoming.isNotEmpty())) item(key = "home-library-upcoming") {
                Column {
                    if (on("library")) {
                        if (songCount == 0) {
                            Text("Your library is empty so far. Khaas scans your music when it opens; you can also rescan from Settings.", fontSize = 13.sp, color = dim, modifier = Modifier.padding(top = 24.dp, start = 6.dp, end = 6.dp))
                        } else {
                            val shape = RoundedCornerShape(18.dp)
                            Row(
                                Modifier.padding(top = 26.dp).fillMaxWidth().clip(shape).background(ink.copy(alpha = 0.06f)).clickable(onClick = onLibrary).padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("Your library", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    Text("$songCount songs · $albumCount albums · $artistCount artists", fontSize = 12.sp, color = dim)
                                }
                                Icon(Icons.Default.ChevronRight, null, tint = dim)
                            }
                        }
                    }
                    if (on("upcoming") && greeting.upcoming.isNotEmpty()) {
                        SectionHead("Coming up")
                        UpcomingChips(greeting.upcoming)
                    }
                }
            }
        }
    }

}

private val GENRE_COLORS = listOf(Color(0xFF6C8CFF), Color(0xFFFF7A9C), Color(0xFF4CD6A5), Color(0xFFFFC857), Color(0xFFB07CFF), Color(0xFF52C7E8))

// ───────────────────────────────────────────── small building blocks ─────────────────────────────────────────────

/** Fades and lifts a block in once, staggered by [index]. Runs through graphicsLayer, so nothing recomposes while it plays. */
@Composable private fun Reveal(index: Int, content: @Composable () -> Unit) {
    val first = remember { !HomeIntro.played }
    val a = remember { Animatable(if (first) 0f else 1f) }
    LaunchedEffect(Unit) { if (first) { delay(70L * index.coerceAtMost(8)); a.animateTo(1f, tween(560, easing = FastOutSlowInEasing)) } }
    Box(Modifier.graphicsLayer { alpha = a.value; translationY = (1f - a.value) * 26.dp.toPx() }) { content() }
}

@Composable private fun SectionHead(text: String, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 28.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f).fxHeadline().padding(bottom = if (LocalAppTheme.current.isFx) 7.dp else 0.dp), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
        trailing?.invoke()
    }
}

/** Date + greeting on the picture, with the shuffle button and the hide / show eye. */
@Composable private fun HomeTop(fg: Color, fgDim: Color, onPicture: Boolean, onShuffle: () -> Unit, onHide: () -> Unit, onShow: () -> Unit) {
    val hello = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; in 17..21 -> "Good evening"; else -> "Late night" }
    }
    val today = remember { SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(Date()) }
    val shadow = if (onPicture) Shadow(Color.Black.copy(alpha = 0.5f), Offset(0f, 2f), 10f) else null
    val chip = if (onPicture) Color.Black.copy(alpha = 0.32f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
    Row(Modifier.fillMaxWidth().padding(top = 18.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(today, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = fgDim, letterSpacing = 0.4.sp)
            Text(hello, color = fg, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.headlineLarge.let { if (shadow != null) it.copy(shadow = shadow) else it })
        }
        IconButton(if (onPicture) onHide else onShow, Modifier.size(40.dp).clip(CircleShape).background(chip)) {
            Icon(if (onPicture) Icons.Default.VisibilityOff else Icons.Default.Visibility, if (onPicture) "Hide greeting picture" else "Show greeting picture", Modifier.size(20.dp), tint = if (onPicture) Color.White else MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.width(8.dp))
        IconButton(onShuffle, Modifier.size(40.dp).clip(CircleShape).background(chip)) {
            Icon(Icons.Default.Shuffle, "Shuffle all songs", Modifier.size(20.dp), tint = if (onPicture) Color.White else MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable private fun ActionPill(label: String, icon: ImageVector, filled: Boolean = false, onClick: () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    val ink = MaterialTheme.colorScheme.onSurface
    val shape = themedShape(RoundedCornerShape(50), 9.dp)
    Row(
        Modifier.pressScale().fxFrame(shape, halftone = false, lift = 2.dp).clip(shape).background(if (filled) primary else ink.copy(alpha = 0.08f)).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, Modifier.size(17.dp), tint = if (filled) MaterialTheme.colorScheme.onPrimary else primary)
        Spacer(Modifier.width(8.dp))
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (filled) MaterialTheme.colorScheme.onPrimary else ink, maxLines = 1)
    }
}

// ───────────────────────────────────────────── now playing ─────────────────────────────────────────────

/**
 * Reads the playing song itself, so a track change recomposes only this block, never all of Home.
 * While the player covers the app it stops reading (the hero keeps its last look) and resumes when the player closes.
 */
@Composable private fun HeroSlot(vm: PlayerVM, recent: List<Track>, added: List<Track>, onOpenPlayer: () -> Unit) {
    val held = remember { arrayOfNulls<Now>(1) }
    val now = if (AppState.playerOpen) held[0] else vm.now.also { held[0] = it }
    if (now != null) NowHero(vm, now, onOpenPlayer)
    else {
        val first = recent.firstOrNull() ?: added.firstOrNull()
        ContinueCard(first, vm) { vm.playList(if (recent.isNotEmpty()) recent else added, 0) }
    }
}

/** The "now playing" deck: blurred cover glow, cover, title, an animated level meter and a ticked progress line. */
@Composable private fun NowHero(vm: PlayerVM, now: Now, onOpenPlayer: () -> Unit) {
    val shape = themedShape(RoundedCornerShape(26.dp), 24.dp, 22.dp)
    Box(Modifier.fillMaxWidth().fxFrame(shape).clip(shape).border(1.dp, Color.White.copy(alpha = 0.12f), shape).clickable(onClick = onOpenPlayer)) {
        val cachedBlur = now.bg
        // If the user disables the derived blur cache, downsample once instead of asking the GPU to blur a full-resolution cover on every draw.
        val fallbackBlur = remember(now.art) { now.art?.let { android.graphics.Bitmap.createScaledBitmap(it, 64, 64, true) } }
        val bg = cachedBlur ?: fallbackBlur
        if (bg != null) {
            val img = remember(bg) { bg.asImageBitmap() }
            Image(img, null, Modifier.matchParentSize().then(if (cachedBlur == null) Modifier.blur(36.dp) else Modifier), contentScale = ContentScale.Crop)
        } else Box(Modifier.matchParentSize().background(now.accent.copy(alpha = 0.5f)))
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.30f), Color.Black.copy(alpha = 0.68f)))))
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ArtBox(now.art, Modifier.size(92.dp), 20.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LevelMeter(vm, Modifier.size(width = 18.dp, height = 12.dp))
                        Spacer(Modifier.width(7.dp))
                        Text(if (vm.playing) "NOW PLAYING" else "PAUSED", fontWeight = FontWeight.Bold, fontSize = 10.sp, letterSpacing = 1.2.sp, color = Color.White.copy(alpha = 0.75f))
                    }
                    Text(now.title, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    Text(now.artist, fontSize = 13.sp, color = Color.White.copy(alpha = 0.72f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            HeroProgress(vm)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                if (LocalAppTheme.current.isFx) {
                    FxSkipButton(false, 48.dp, 28.dp, Color.White) { vm.prev() }
                    Spacer(Modifier.width(14.dp))
                    FxPlayButton(vm.playing, 56.dp, 32.dp) { vm.toggle() }
                    Spacer(Modifier.width(14.dp))
                    FxSkipButton(true, 48.dp, 28.dp, Color.White) { vm.next() }
                } else {
                IconButton({ vm.prev() }) { Icon(Icons.Default.SkipPrevious, "Previous", Modifier.size(30.dp), tint = Color.White) }
                Spacer(Modifier.width(10.dp))
                Box(Modifier.size(54.dp).pressScale().clip(CircleShape).background(Color.White).clickable { vm.toggle() }, contentAlignment = Alignment.Center) {
                    Icon(if (vm.playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", Modifier.size(32.dp), tint = Color.Black)
                }
                Spacer(Modifier.width(10.dp))
                IconButton({ vm.next() }) { Icon(Icons.Default.SkipNext, "Next", Modifier.size(30.dp), tint = Color.White) }
                }
            }
        }
    }
}

/** Four little bars that dance while music plays. One frame loop, only while Home is visible and playing; drawn, never recomposed. */
@Composable private fun LevelMeter(vm: PlayerVM, modifier: Modifier) {
    val t = remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        snapshotFlow { vm.playing && homeMotionOn() }.collectLatest { active ->
            if (active) while (true) withFrameNanos { t.longValue = it }
        }
    }
    Canvas(modifier) {
        val ms = t.longValue / 1_000_000f
        val bw = size.width / 7f
        for (i in 0 until 4) {
            val h = if (t.longValue == 0L) 0.3f else 0.25f + 0.75f * abs(sin(ms / (210f + i * 63f) + i * 1.9f))
            val bh = size.height * h
            drawRoundRect(Color.White.copy(alpha = 0.9f), Offset(i * bw * 2f, size.height - bh), Size(bw, bh), CornerRadius(bw / 2f))
        }
    }
}

/** A ticked progress line (48 marks). It reads the playback position only here; the cut-off while the player is open is the hero's. */
@Composable private fun HeroProgress(vm: PlayerVM) {
    val posLabel by produceState(fmtTime(vm.posMs), vm) {
        snapshotFlow { vm.playing }.collectLatest { isPlaying ->
            if (isPlaying) {
                while (true) {
                    value = fmtTime(vm.posMs)
                    delay(1000L)
                }
            } else {
                snapshotFlow { vm.posMs }.collect { value = fmtTime(it) }
            }
        }
    }
    val durationLabel = fmtTime(vm.durMs)
    Column(Modifier.padding(top = 14.dp, bottom = 2.dp)) {
        Canvas(Modifier.fillMaxWidth().height(14.dp)) {
            val n = 48
            val step = size.width / n
            val frac = (vm.posMs.toFloat() / vm.durMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
            val filled = (frac * n)
            for (i in 0 until n) {
                val on = i < filled
                val tall = if (i % 4 == 0) 1f else 0.62f
                val h = size.height * tall
                drawLine(
                    if (on) Color.White else Color.White.copy(alpha = 0.22f),
                    Offset(i * step + step / 2f, (size.height - h) / 2f), Offset(i * step + step / 2f, (size.height + h) / 2f),
                    strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(posLabel, fontSize = 10.sp, color = Color.White.copy(alpha = 0.65f))
            Text(durationLabel, fontSize = 10.sp, color = Color.White.copy(alpha = 0.65f))
        }
    }
}

/** Nothing is playing yet: offer the last thing you listened to. */
@Composable private fun ContinueCard(t: Track?, vm: PlayerVM, onPlay: () -> Unit) {
    val shape = themedShape(RoundedCornerShape(26.dp), 22.dp, 22.dp)
    val ink = MaterialTheme.colorScheme.onSurface
    val dim = ink.copy(alpha = 0.62f)
    Row(
        Modifier.fillMaxWidth().fxFrame(shape).clip(shape).border(1.dp, ink.copy(alpha = 0.12f), shape).background(ink.copy(alpha = 0.04f)).clickable(enabled = t != null, onClick = onPlay).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (t != null) Thumb(vm, t.mediaId, Modifier.size(80.dp), 20.dp, artist = t.artist, album = t.album, label = t.title)
        else Box(Modifier.size(80.dp).clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.MusicNote, null, tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(if (t != null) "PICK UP WHERE YOU LEFT OFF" else "READY WHEN YOU ARE", fontSize = 10.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Text(t?.title ?: "Nothing playing", fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(t?.artist ?: "Pick a list below", fontSize = 13.sp, color = dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (t != null) Box(Modifier.size(46.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.PlayArrow, "Play", tint = MaterialTheme.colorScheme.onPrimary)
        }
    }
}

// ───────────────────────────────────────────── covers, mixes, genres ─────────────────────────────────────────────

/** A big square cover with the title written on it. */
@Composable private fun BigCover(vm: PlayerVM, t: Track, size: Dp, onClick: () -> Unit) {
    val shape = themedShape(RoundedCornerShape(22.dp), 16.dp, 20.dp)
    Box(Modifier.size(size).pressScale().fxFrame(shape).clip(shape).clickable(onClick = onClick)) {
        Thumb(vm, t.mediaId, Modifier.fillMaxSize(), 0.dp, artist = t.artist, album = t.album, label = t.title)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.78f))))
        Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
            Text(t.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(t.artist, color = Color.White.copy(alpha = 0.72f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable private fun CoverRow(title: String, tracks: List<Track>, vm: PlayerVM, onSeeAll: () -> Unit) {
    if (tracks.isEmpty()) return
    SectionHead(title, trailing = {
        Text("See all", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onSeeAll).padding(horizontal = 10.dp, vertical = 4.dp))
    })
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(horizontal = 2.dp)) {
        itemsIndexed(tracks, key = { i, t -> "$title-${t.mediaId}-$i" }) { i, t -> BigCover(vm, t, 156.dp) { vm.playList(tracks, i) } }
    }
}

/** A mix card: a 2x2 collage of its own covers under the name. With fewer than four songs it falls back to a colour wash. */
@Composable private fun MixCard(vm: PlayerVM, title: String, sub: String, icon: ImageVector, tracks: List<Track>, onClick: () -> Unit) {
    val (c1, c2) = remember(title) { placeholderColors(title) }
    val shape = themedShape(RoundedCornerShape(24.dp), 18.dp, 22.dp)
    Box(Modifier.size(178.dp).pressScale().fxFrame(shape).clip(shape).background(Brush.linearGradient(listOf(c1, c2))).clickable(onClick = onClick)) {
        val pics = tracks.take(4)
        if (pics.size >= 4) Column(Modifier.fillMaxSize()) {
            for (r in 0..1) Row(Modifier.weight(1f).fillMaxWidth()) {
                for (c in 0..1) { val t = pics[r * 2 + c]; Thumb(vm, t.mediaId, Modifier.weight(1f).fillMaxHeight(), 0.dp, artist = t.artist, album = t.album, label = t.title) }
            }
        }
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.30f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.82f))))
        Box(Modifier.padding(10.dp).size(30.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.38f)).align(Alignment.TopStart), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(17.dp), tint = Color.White)
        }
        Column(Modifier.align(Alignment.BottomStart).padding(14.dp)) {
            Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
            Text(sub, color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable private fun GenrePill(name: String, n: Int, color: Color, onClick: () -> Unit) {
    val shape = themedShape(RoundedCornerShape(50), 9.dp)
    Row(
        Modifier.pressScale().fxFrame(shape, halftone = false, lift = 2.dp).clip(shape).background(color.copy(alpha = 0.16f)).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(8.dp))
        Text(name, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Spacer(Modifier.width(7.dp))
        Text("$n", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
    }
}

/**
 * The mini list: a bottom sheet with the songs of a list. Tapping a song plays it (with the rest of the list queued after it);
 * the sheet stays open so you can pick another. Long-press a song for Play next / Add to queue / Add to playlist.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun TrackListSheet(vm: PlayerVM, title: String, subtitle: String, icon: ImageVector, load: suspend () -> List<Track>, onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var rows by remember(title) { mutableStateOf<List<Track>?>(null) }
    LaunchedEffect(title) { rows = withContext(Dispatchers.IO) { runCatching { load() }.getOrDefault(emptyList()) } }
    val cur = vm.now?.mediaId
    val primary = MaterialTheme.colorScheme.primary
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f)
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = state,
        containerColor = if (LocalLens.current && LocalDark.current) Color(0xFF101014) else MaterialTheme.colorScheme.surface
    ) {
        val list = rows
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(primary.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = primary)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (list == null) "Loading…" else "$subtitle · ${list.size} ${if (list.size == 1) "song" else "songs"}", fontSize = 12.sp, color = dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val ready = !list.isNullOrEmpty()
            FilledTonalIconButton({ list?.let { vm.playList(it.shuffled(), 0) } }, enabled = ready) { Icon(Icons.Default.Shuffle, "Shuffle this list") }
            Spacer(Modifier.width(6.dp))
            FilledIconButton({ list?.let { vm.playList(it, 0) } }, enabled = ready) { Icon(Icons.Default.PlayArrow, "Play this list") }
        }
        Box(Modifier.fillMaxWidth().fillMaxHeight(0.72f)) {
            when {
                list == null -> CircularProgressIndicator(Modifier.align(Alignment.Center).size(28.dp), strokeWidth = 3.dp)
                list.isEmpty() -> Text("Nothing here yet.", Modifier.align(Alignment.Center).padding(24.dp), color = dim)
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    itemsIndexed(list, key = { i, t -> "${t.mediaId}-$i" }) { i, t ->
                        TrackRow(vm, t, t.mediaId == cur) { vm.playList(list, i) }
                    }
                }
            }
        }
    }
}


