package com.khaas.player.ui

import android.content.ComponentCallbacks2
import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * First start: Khaas draws the stories of the chosen character style on two background-priority threads and keeps the finished drawing data in its own storage (files/khaas/AnimationEngine). From then on the app only
 * reads and plays them; it never has to calculate them while you listen.
 *
 * The files are tied to [RENDER_VERSION], not to the app version, so an ordinary update keeps them. Bump it whenever the
 * stickman / bean drawing code or the clip format changes. The other style is drawn later, when the phone is idle and cool.
 */
object AnimationRender {
    /** Bump when the drawing code or clip format changes: that is the only thing that redraws the stories. */
    private const val RENDER_VERSION = 1
    private const val MAX_THREADS = 2

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("khaas-animation-render", Context.MODE_PRIVATE)
    // Default 1: clips prepared by earlier builds match version 1 and are kept.
    private fun outdated(ctx: Context) = prefs(ctx).getInt("version", 1) != RENDER_VERSION

    enum class Phase { IDLE, CHECKING, RENDERING, COPYING, DONE }

    data class Ui(
        val phase: Phase = Phase.IDLE,
        val fraction: Float = 0f,
        val episodesDone: Int = 0,
        val episodes: Int = 0,
        val threads: Int = 0,
        val etaSeconds: Int = -1,
        val failed: Int = 0
    ) {
        val busy: Boolean get() = phase == Phase.CHECKING || phase == Phase.RENDERING || phase == Phase.COPYING
    }

    private val _ui = MutableStateFlow(Ui())
    val ui = _ui.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var running: Job? = null
    @Volatile private var lastCtx: Context? = null
    @Volatile private var lastTree: String? = null
    @Volatile private var lastStyles: List<Int> = emptyList()

    class Story(val kind: StickKind, val episode: Int, val style: Int) {
        val fileName: String get() = AnimationCache.fileName(kind, episode, style)
        val frames: Int get() = (stickEpisodeLen(kind, episode) * AnimationCache.MASTER_FPS).toInt().coerceAtLeast(1)
    }

    private fun wanted(styles: List<Int>): List<Story> = buildList {
        for (style in styles.distinct()) for (kind in StickKind.values()) for (ep in 0 until stickEpisodeCount(kind)) add(Story(kind, ep, style))
    }

    private fun present(dir: File, s: Story): Boolean = File(dir, s.fileName).let { it.isFile && it.length() > 0L }

    /** True on the first start of an install, or when any prepared story is missing. Cheap: a few file checks. */
    fun needsRender(ctx: Context, styles: List<Int>): Boolean {
        val app = ctx.applicationContext
        if (outdated(app)) return true
        val dir = AnimationCache.privateDir(app)
        return wanted(styles).any { !present(dir, it) }
    }

    fun start(ctx: Context, treeUri: String?, styles: List<Int>) {
        if (running?.isActive == true) return
        val app = ctx.applicationContext
        lastCtx = app; lastTree = treeUri; lastStyles = styles
        running = scope.launch {
            _ui.value = Ui(Phase.CHECKING)
            runCatching { WorkManager.getInstance(app).cancelUniqueWork(AnimationCache.WORK_NAME) }   // the slow one-by-one chain must not compete
            val dir = AnimationCache.privateDir(app)
            if (outdated(app)) wipe(app, treeUri, dir)   // old drawing version: its files are removed
            prefs(app).edit().putInt("version", RENDER_VERSION).apply()
            val todo = wanted(styles).filter { !present(dir, it) }.sortedByDescending { it.frames }
            if (todo.isNotEmpty()) {
                val threads = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, MAX_THREADS)
                val totalFrames = todo.sumOf { it.frames.toLong() }.coerceAtLeast(1L)
                val done = AtomicLong(0L); val finished = AtomicInteger(0); val failed = AtomicInteger(0)
                val t0 = SystemClock.elapsedRealtime()
                fun publish() {
                    val f = (done.get().toFloat() / totalFrames).coerceIn(0f, 1f)
                    val el = SystemClock.elapsedRealtime() - t0
                    val eta = if (f > 0.03f) ((el / f) * (1f - f) / 1000f).toInt() else -1
                    _ui.value = Ui(Phase.RENDERING, f, finished.get(), todo.size, threads, eta, failed.get())
                }
                publish()
                val pool = Executors.newFixedThreadPool(threads) { r ->
                    Thread({
                        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                        r.run()
                    }, "khaas-render").apply { isDaemon = true }
                }
                val dispatcher = pool.asCoroutineDispatcher()
                try {
                    coroutineScope {
                        val ticker = launch { while (true) { delay(120); publish() } }
                        todo.map { story ->
                            async(dispatcher) {
                                val tmp = File(dir, story.fileName + ".part"); val fin = File(dir, story.fileName)
                                try {
                                    tmp.outputStream().use { out ->
                                        AnimationCache.writeEpisode(story.kind, story.episode, story.style, out, { n -> done.addAndGet(n.toLong()) }, { ensureActive() })
                                    }
                                    if (fin.exists()) fin.delete()
                                    if (!tmp.renameTo(fin)) throw IllegalStateException("rename")
                                    finished.incrementAndGet()
                                } catch (e: CancellationException) {
                                    tmp.delete(); throw e
                                } catch (_: Throwable) {
                                    tmp.delete(); failed.incrementAndGet()
                                }
                            }
                        }.awaitAll()
                        ticker.cancel()
                    }
                } finally { dispatcher.close(); pool.shutdown() }
                publish()
                runCatching { File(dir, "manifest-v1.txt").writeText("KHAAS_ANIMATION_CACHE\nversion=1\nmasterFps=${AnimationCache.MASTER_FPS}\nepisodes=${todo.size}\n") }
                if (!treeUri.isNullOrBlank()) copyToTree(app, treeUri, dir)
                AnimationCache.notifyPrepared()
                _ui.value = Ui(Phase.DONE, 1f, finished.get(), todo.size, threads, 0, failed.get())
            } else {
                if (!treeUri.isNullOrBlank()) copyToTree(app, treeUri, dir)
                AnimationCache.notifyPrepared()
                _ui.value = Ui(Phase.DONE, 1f)
            }
        }
    }

    /** "Skip": stop drawing now; the remaining stories are finished quietly by the background worker chain. */
    fun skip() {
        running?.cancel()
        _ui.value = Ui(Phase.IDLE)
        val app = lastCtx ?: return
        val selected = lastStyles.firstOrNull() ?: STYLE_STICK
        runCatching { AnimationCache.enqueue(app, lastTree, AnimationCache.wantedVariants(selected), ExistingWorkPolicy.KEEP, selected) }
    }

    /** New install: delete every old prepared story, in private storage and in the folder the person gave Khaas. */
    private fun wipe(ctx: Context, treeUri: String?, dir: File) {
        dir.listFiles()?.forEach { it.delete() }
        AnimationCache.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)      // forget decoded episodes too
        if (!treeUri.isNullOrBlank()) runCatching { AnimationCache.treeVersionDir(ctx, treeUri, create = false)?.listFiles()?.forEach { it.delete() } }
    }

    private fun copyToTree(ctx: Context, treeUri: String, dir: File) {
        runCatching {
            val dst = AnimationCache.treeVersionDir(ctx, treeUri) ?: return
            val have = dst.listFiles().mapNotNull { it.name }.toHashSet()
            val files = dir.listFiles { f -> f.isFile && !f.name.endsWith(".part") && f.name !in have }.orEmpty()
            val total = files.size.coerceAtLeast(1)
            files.forEachIndexed { i, f ->
                val t = dst.createFile("application/octet-stream", f.name) ?: return@forEachIndexed
                ctx.contentResolver.openOutputStream(t.uri, "w")?.use { o -> f.inputStream().use { it.copyTo(o) } }
                _ui.value = _ui.value.copy(phase = Phase.COPYING, fraction = (i + 1f) / total)
            }
        }
    }
}

/** Full-screen "please be patient" page while every story is drawn. The welcome crew keeps dancing; the screen stays awake. */
@Composable fun AnimationRenderScreen(ui: AnimationRender.Ui, onSkip: () -> Unit) {
    val view = LocalView.current
    DisposableEffect(view) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
    val time = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            time.floatValue += (now - last) / 1_000_000_000f * 0.38f
            last = now
        }
    }
    Box(
        Modifier.fillMaxSize().background(Color(0xFF080B13))
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } },
        contentAlignment = Alignment.Center
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 26.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Canvas(Modifier.fillMaxWidth().height(140.dp)) { drawKhaasWelcomeCrew(time.floatValue, loop = true) }
            Spacer(Modifier.height(10.dp))
            Text("Getting Khaas ready", color = Color(0xFFFFF4DF), fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                "Please be patient. Khaas is drawing the stories for your character style once. " +
                    "After this the app only plays them. It redraws only if the animations themselves change.",
                color = Color(0xFFC9C1B1), fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(18.dp))
            LinearProgressIndicator(progress = ui.fraction.coerceIn(0f, 1f), modifier = Modifier.fillMaxWidth(), color = Color(0xFFFFC979), trackColor = Color(0x33FFF4DF))
            Spacer(Modifier.height(8.dp))
            val status = when (ui.phase) {
                AnimationRender.Phase.CHECKING -> "Checking what is already prepared…"
                AnimationRender.Phase.COPYING -> "Saving a copy to your Khaas folder… ${(ui.fraction * 100).toInt()}%"
                else -> {
                    val eta = if (ui.etaSeconds >= 0) "  ·  about ${ui.etaSeconds / 60}:${(ui.etaSeconds % 60).toString().padStart(2, '0')} left" else ""
                    "${(ui.fraction * 100).toInt()}%  ·  ${ui.episodesDone} of ${ui.episodes} stories$eta"
                }
            }
            Text(status, color = Color(0xFFFFF4DF), fontSize = 12.sp, textAlign = TextAlign.Center)
            if (ui.failed > 0) {
                Spacer(Modifier.height(4.dp))
                Text("${ui.failed} stories could not be saved; they play live and are retried next start.", color = Color(0xFFFFC979), fontSize = 11.sp, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(14.dp))
            TextButton(onClick = onSkip) { Text("Skip, finish quietly in the background", color = Color(0xFFC9C1B1), fontSize = 12.sp) }
        }
    }
}
