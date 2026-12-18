package com.khaas.player.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.khaas.player.data.WaveformRepo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val shareTintOptions = listOf(
    "AUTO" to "Album",
    "VIOLET" to "Violet",
    "BLUE" to "Blue",
    "ROSE" to "Rose",
    "AMBER" to "Amber",
    "MINT" to "Mint",
    "WHITE" to "White"
)

private fun shareTintColor(key: String, original: Int): Int = when (key) {
    "VIOLET" -> 0xFF9B8CFF.toInt()
    "BLUE" -> 0xFF65A8FF.toInt()
    "ROSE" -> 0xFFFF789D.toInt()
    "AMBER" -> 0xFFFFBE62.toInt()
    "MINT" -> 0xFF65D6B2.toInt()
    "WHITE" -> 0xFFE8EAF0.toInt()
    else -> original
}

/** Full-screen share-card studio. Preview and export use the same CardSpec and renderer. */
@OptIn(ExperimentalLayoutApi::class)
@Composable fun ShareCardDialog(vm: PlayerVM, now: Now, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val extra by rememberExtra()
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f)
    val lyricsUi = now.lyrics

    val lines = remember(now.mediaId, lyricsUi) {
        ((lyricsUi as? LyricsUi.Ready)?.lyrics?.lines ?: emptyList()).map { it.text.trim() }.filter { it.isNotEmpty() }
    }
    var start by remember(now.mediaId, lines.size) {
        val ready = (lyricsUi as? LyricsUi.Ready)?.lyrics
        val current = if (ready != null && ready.synced) ready.lines.getOrNull(currentIndex(ready.lines, vm.posMs))?.text?.trim().orEmpty() else ""
        mutableIntStateOf(if (current.isNotEmpty()) lines.indexOf(current).coerceAtLeast(0) else 0)
    }
    var count by remember(now.mediaId) { mutableIntStateOf(2) }
    var note by remember(now.mediaId) { mutableStateOf("") }
    var noLyric by remember { mutableStateOf(false) }
    var activeTab by remember { mutableIntStateOf(0) }
    val posAtOpen = remember(now.mediaId) { vm.posMs }
    val durAtOpen = remember(now.mediaId) { vm.durMs }
    var wave by remember { mutableStateOf<FloatArray?>(null) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    var photo by remember { mutableStateOf(ShareCardPhoto.load(ctx)) }
    var usePhoto by remember { mutableStateOf(photo != null) }
    var textScale by remember(extra.shareTextScale) { mutableFloatStateOf(extra.shareTextScale) }
    var lyricScale by remember(extra.shareLyricScale) { mutableFloatStateOf(extra.shareLyricScale) }
    var coverScale by remember(extra.shareCoverScale) { mutableFloatStateOf(extra.shareCoverScale) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val image = withContext(Dispatchers.IO) { ShareCardPhoto.import(ctx.applicationContext, uri) }
            if (image != null) { photo = image; usePhoto = true }
            else Toast.makeText(ctx, "Couldn't open that photo", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(now.mediaId) {
        wave = withContext(Dispatchers.IO) { WaveformRepo.peek(ctx.applicationContext, now.mediaId, durAtOpen) }
        if (wave == null && durAtOpen > 0) {
            val uri = vm.db.tracks().byId(now.mediaId)?.uri
            if (uri != null) wave = WaveformRepo.get(ctx.applicationContext, now.mediaId, uri, durAtOpen)
        }
    }

    val lyricText: String? = when {
        noLyric -> null
        lines.isNotEmpty() -> {
            val safeStart = start.coerceIn(0, lines.lastIndex)
            lines.subList(safeStart, (safeStart + count).coerceAtMost(lines.size)).joinToString("\n")
        }
        else -> null
    }

    // The accent of a personal photo is the same until the photo changes: compute it once, not on every spec().
    val photoAccent = remember(photo) { photo?.let { ShareCardPhoto.accent(it) } }

    fun spec(): CardSpec {
        val ratio = CardRatio.of(extra.shareRatio)
        return CardSpec(
            title = now.title,
            artist = now.artist,
            album = now.album,
            format = now.format,
            lyric = lyricText,
            note = note.trim().ifBlank { null },
            art = if (usePhoto && photo != null) photo else now.art,
            accent = shareTintColor(extra.shareTint, if (usePhoto && photoAccent != null) photoAccent else now.accent.toArgb()),
            posMs = posAtOpen,
            durMs = durAtOpen,
            wave = wave,
            style = extra.shareStyle,
            width = ratio.w,
            height = ratio.h,
            showWave = extra.shareWave,
            showFormat = extra.shareFormat,
            showTrackInfo = extra.shareShowTrack,
            showAlbum = extra.shareShowAlbum,
            showBrand = extra.shareShowBrand,
            showProgress = extra.shareShowProgress,
            showLyrics = !noLyric,
            font = extra.shareFont,
            textAlign = extra.shareTextAlign,
            textScale = textScale,
            lyricScale = lyricScale,
            coverScale = coverScale
        )
    }

    LaunchedEffect(
        extra.shareStyle, extra.shareRatio, extra.shareTint, extra.shareFont, extra.shareTextAlign,
        extra.shareShowTrack, extra.shareShowAlbum, extra.shareShowBrand, extra.shareShowProgress,
        textScale, lyricScale, coverScale, lyricText, noLyric, note, extra.shareWave, extra.shareFormat, wave,
        now.mediaId, usePhoto, photo
    ) {
        delay(180)
        busy = true
        val currentSpec = spec()
        try {
            // Preview = same drawing at 45% size (about a fifth of the pixels); Save / Share still render full size.
            val bmp = withContext(Dispatchers.Default) {
                runCatching { ShareCardRender.render(ctx.applicationContext, currentSpec, scale = 0.45f) }.getOrNull()
            }
            if (bmp != null) preview = bmp
        } finally { busy = false }
    }

    fun exportCard(share: Boolean) {
        scope.launch {
            val currentSpec = spec()
            val uri = withContext(Dispatchers.Default) {
                runCatching {
                    ShareCardImages.save(ctx, ShareCardRender.render(ctx.applicationContext, currentSpec), cardName(now))
                }.getOrNull()
            }
            if (uri == null) {
                Toast.makeText(ctx, if (share) "Couldn't create the card" else "Couldn't save the card", Toast.LENGTH_SHORT).show()
            } else if (share) {
                ShareCardImages.share(ctx, uri, "${now.title} · ${now.artist}")
            } else {
                Toast.makeText(ctx, "Saved to Pictures/Khaas", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().height(56.dp).padding(start = 18.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Share card", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("Make this song yours", color = dim, fontSize = 11.sp)
                    }
                    IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Close") }
                }

                // The preview is a real render of the current export spec, not a separate mock-up.
                Box(
                    Modifier.weight(1.08f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(26.dp))
                        .padding(1.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        Modifier.fillMaxSize(),
                        shape = RoundedCornerShape(25.dp),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.055f)
                    ) {
                        Box(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
                            val image = preview
                            val imageBitmap = remember(image) { image?.asImageBitmap() }
                            if (image != null && imageBitmap != null) {
                                Image(
                                    bitmap = imageBitmap,
                                    contentDescription = "Share card preview",
                                    modifier = Modifier.fillMaxWidth().fillMaxHeight().clip(RoundedCornerShape(17.dp)),
                                    contentScale = ContentScale.Fit
                                )
                            } else {
                                CircularProgressIndicator(Modifier.size(30.dp))
                            }
                            if (busy && image != null) {
                                CircularProgressIndicator(Modifier.align(Alignment.TopEnd).padding(8.dp).size(18.dp), strokeWidth = 2.dp)
                            }
                            val ratio = CardRatio.of(extra.shareRatio)
                            Surface(
                                Modifier.align(Alignment.BottomStart).padding(5.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                                shape = RoundedCornerShape(50)
                            ) {
                                Text("${ratio.w} × ${ratio.h} PNG", Modifier.padding(horizontal = 10.dp, vertical = 5.dp), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                GlassSegmented(
                    listOf("DESIGN" to "Design", "CONTENT" to "Content", "LAYOUT" to "Customize"),
                    listOf("DESIGN", "CONTENT", "LAYOUT").getOrElse(activeTab) { "DESIGN" },
                    { activeTab = listOf("DESIGN", "CONTENT", "LAYOUT").indexOf(it).coerceAtLeast(0) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    height = 42.dp
                )

                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    when (activeTab) {
                        0 -> {
                            EditorSection("LOOK", "Choose the card artwork and output format") {
                                Text("Style", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                    CardStyle.values().forEach { style ->
                                        GlassChip(
                                            selected = extra.shareStyle == style.key,
                                            onClick = { saveExtra(ctx) { it.copy(shareStyle = style.key) } }
                                        ) { Text(style.label, fontSize = 12.sp) }
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Text("Size", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                    CardRatio.values().forEach { ratio ->
                                        GlassChip(
                                            selected = extra.shareRatio == ratio.key,
                                            onClick = { saveExtra(ctx) { it.copy(shareRatio = ratio.key) } }
                                        ) { Text(ratio.label, fontSize = 11.sp) }
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Text("Accent tint", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                    shareTintOptions.forEach { (key, label) ->
                                        GlassChip(
                                            selected = extra.shareTint == key,
                                            onClick = { saveExtra(ctx) { it.copy(shareTint = key) } }
                                        ) { Text(label, fontSize = 12.sp) }
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Text("Typography", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                GlassSegmented(
                                    listOf("STYLE" to "Style", "SANS" to "Sans", "SERIF" to "Serif", "MONO" to "Mono"),
                                    extra.shareFont,
                                    { font -> saveExtra(ctx) { it.copy(shareFont = font) } },
                                    height = 38.dp,
                                    textSize = 11.sp
                                )
                            }
                        }
                        1 -> {
                            EditorSection("PICTURE", "Use the album artwork or add a personal photo") {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    GlassChip(selected = !(usePhoto && photo != null), onClick = { usePhoto = false }) { Text("Song cover") }
                                    GlassChip(selected = usePhoto && photo != null, onClick = { if (photo == null) photoPicker.launch("image/*") else usePhoto = true }) { Text("My photo") }
                                    TextButton(onClick = { photoPicker.launch("image/*") }) {
                                        Icon(Icons.Default.AddPhotoAlternate, null, Modifier.size(17.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text(if (photo == null) "Choose" else "Change")
                                    }
                                }
                            }
                            EditorSection("LYRIC", "Select the moment you want to share") {
                                if (lines.isNotEmpty()) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            onClick = { noLyric = false; start = (start - 1).coerceAtLeast(0) },
                                            modifier = Modifier.size(34.dp)
                                        ) { Icon(Icons.Default.ChevronLeft, "Earlier line") }
                                        Text(
                                            lyricText ?: "No lyric on the card",
                                            Modifier.weight(1f), fontSize = 13.sp, maxLines = 3,
                                            overflow = TextOverflow.Ellipsis,
                                            color = if (lyricText == null) dim else MaterialTheme.colorScheme.onSurface
                                        )
                                        IconButton(
                                            onClick = { noLyric = false; start = (start + 1).coerceAtMost(lines.lastIndex) },
                                            modifier = Modifier.size(34.dp)
                                        ) { Icon(Icons.Default.ChevronRight, "Later line") }
                                    }
                                    Row(
                                        Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Lines", fontSize = 12.sp, color = dim)
                                        (1..6).forEach { number ->
                                            GlassChip(selected = count == number && !noLyric, onClick = { count = number; noLyric = false }) {
                                                Text(number.toString(), fontSize = 12.sp)
                                            }
                                        }
                                        GlassChip(selected = noLyric, onClick = { noLyric = !noLyric }) { Text("No lyric", fontSize = 12.sp) }
                                    }
                                } else {
                                    when (lyricsUi) {
                                        LyricsUi.Loading -> Text("Searching lyrics…", fontSize = 13.sp, color = dim)
                                        else -> Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text("No lyrics found for this song yet.", Modifier.weight(1f), fontSize = 13.sp, color = dim)
                                            TextButton(onClick = { vm.searchOnlineLyrics() }) {
                                                Icon(Icons.Default.CloudDownload, null, Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp)); Text("Fetch")
                                            }
                                        }
                                    }
                                }
                                OutlinedTextField(
                                    value = note,
                                    onValueChange = { note = it.take(240) },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("Add your own words") },
                                    supportingText = { Text("Your text appears below the lyric, or on its own when no lyric is selected.", fontSize = 10.sp) },
                                    minLines = 1,
                                    maxLines = 3
                                )
                            }
                        }
                        else -> {
                            EditorSection("ELEMENTS", "Choose what appears on the exported card") {
                                ShareToggleRow("Track title and artist", "Show the song details", extra.shareShowTrack) { value ->
                                    saveExtra(ctx) { it.copy(shareShowTrack = value) }
                                }
                                ShareToggleRow("Album name", "Show the album beneath the artist", extra.shareShowAlbum) { value ->
                                    saveExtra(ctx) { it.copy(shareShowAlbum = value) }
                                }
                                ShareToggleRow("Khaas signature", "Show the Khaas mark in the footer", extra.shareShowBrand) { value ->
                                    saveExtra(ctx) { it.copy(shareShowBrand = value) }
                                }
                                ShareToggleRow("Progress bar", "Include progress and elapsed / total time", extra.shareShowProgress) { value ->
                                    saveExtra(ctx) { it.copy(shareShowProgress = value) }
                                }
                                ShareToggleRow("Waveform bars", "Use the song waveform instead of a plain progress line", extra.shareWave) { value ->
                                    saveExtra(ctx) { it.copy(shareWave = value) }
                                }
                                ShareToggleRow("Audio format", "Include MP3, FLAC, AAC, etc. when available", extra.shareFormat) { value ->
                                    saveExtra(ctx) { it.copy(shareFormat = value) }
                                }
                            }
                            EditorSection("POSITION & SCALE", "Fine-tune the artwork and text") {
                                Text("Cover size · ${(coverScale * 100).toInt()}%", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                GlassSlider(
                                    value = coverScale,
                                    onValueChange = { coverScale = it },
                                    onValueChangeFinished = { saveExtra(ctx) { it.copy(shareCoverScale = coverScale) } },
                                    valueRange = 0.8f..1.18f
                                )
                                Text("Title size · ${(textScale * 100).toInt()}%", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                GlassSlider(
                                    value = textScale,
                                    onValueChange = { textScale = it },
                                    onValueChangeFinished = { saveExtra(ctx) { it.copy(shareTextScale = textScale) } },
                                    valueRange = 0.8f..1.25f
                                )
                                Text("Lyric size · ${(lyricScale * 100).toInt()}%", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                GlassSlider(
                                    value = lyricScale,
                                    onValueChange = { lyricScale = it },
                                    onValueChangeFinished = { saveExtra(ctx) { it.copy(shareLyricScale = lyricScale) } },
                                    valueRange = 0.8f..1.3f
                                )
                                Text("Text alignment", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                GlassSegmented(
                                    listOf("AUTO" to "Auto", "LEFT" to "Left", "CENTER" to "Center"),
                                    extra.shareTextAlign,
                                    { alignment -> saveExtra(ctx) { it.copy(shareTextAlign = alignment) } },
                                    height = 38.dp
                                )
                            }
                        }
                    }
                }

                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    GlassButton(
                        onClick = { exportCard(false) },
                        modifier = Modifier.weight(1f),
                        style = GlassButtonStyle.Outline
                    ) {
                        Icon(Icons.Default.Download, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(7.dp)); Text("Save image")
                    }
                    GlassButton(
                        onClick = { exportCard(true) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Share, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(7.dp)); Text("Share")
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorSection(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.045f),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.09f))
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontSize = 11.sp, letterSpacing = 1.1.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text(subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.58f))
            }
            content()
        }
    }
}

@Composable
private fun ShareToggleRow(title: String, subtitle: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    Row(
        Modifier.fillMaxWidth()
            .toggleable(checked, src, null, role = androidx.compose.ui.semantics.Role.Switch) { onToggle(it) },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.58f))
        }
        GlassSwitchVisual(checked, pressed, scale = 0.78f)      // always the last item in the row = far right
    }
}

private fun cardName(now: Now): String =
    "khaas_" + (now.title + "_" + now.artist).lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(40) + "_" + System.currentTimeMillis() / 1000

object ShareCardImages {
    /** Writes the picture to Pictures/Khaas through MediaStore (no storage permission needed). */
    fun save(ctx: Context, bmp: Bitmap, baseName: String): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$baseName.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Khaas")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val r = ctx.contentResolver
        val uri = r.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        val ok = runCatching { r.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } == true }.getOrDefault(false)
        if (!ok) { runCatching { r.delete(uri, null, null) }; return null }
        values.clear(); values.put(MediaStore.Images.Media.IS_PENDING, 0)
        r.update(uri, values, null, null)
        return uri
    }

    fun share(ctx: Context, uri: Uri, text: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"; putExtra(Intent.EXTRA_STREAM, uri); putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "Share song card").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}


/** The user's own picture for the card. Stored privately (one file), shrunk to 1600 px, turned upright. Never uploaded. */
object ShareCardPhoto {
    private fun file(c: Context) = java.io.File(c.filesDir, "share_photo.jpg")

    fun load(c: Context): Bitmap? = file(c).takeIf { it.isFile }?.let { runCatching { BitmapFactory.decodeFile(it.path) }.getOrNull() }

    fun import(c: Context, uri: Uri): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        var bmp = c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return@runCatching null
        val deg = c.contentResolver.openInputStream(uri)?.use {
            when (android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL)) {
                android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } ?: 0f
        if (deg != 0f) bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, android.graphics.Matrix().apply { postRotate(deg) }, true)
        file(c).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        bmp
    }.getOrNull()

    /** A rich colour taken from the photo, used for the card's tint. */
    fun accent(b: Bitmap): Int = runCatching {
        val px = Bitmap.createScaledBitmap(b, 1, 1, true).getPixel(0, 0)
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(px, hsv)
        hsv[1] = hsv[1].coerceIn(0.4f, 0.9f); hsv[2] = hsv[2].coerceIn(0.55f, 0.95f)
        android.graphics.Color.HSVToColor(hsv)
    }.getOrDefault(0xFF8FB8FF.toInt())
}
