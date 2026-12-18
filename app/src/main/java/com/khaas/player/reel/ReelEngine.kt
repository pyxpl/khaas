package com.khaas.player.reel

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import android.util.LruCache
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.PriorityBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.min

/** Everything a template needs to know about the screen it composes for. Immutable, so composing is thread-safe. */
class Env(val w: Float, val h: Float, val dp: Float, val accent: Int, val dark: Boolean) {
    /** Song accent in four useful variants, computed once per accent (never per frame). */
    val bright: Int = Col.adjust(accent, 0f, 0.55f, 1f, 0.92f, 1f)
    val deep: Int = Col.adjust(accent, 0f, 0.6f, 1f, 0.35f, 0.62f)
    val alt: Int = Col.adjust(accent, 48f, 0.5f, 1f, 0.85f, 1f)
    val cool: Int = Col.adjust(accent, -70f, 0.45f, 1f, 0.8f, 1f)
    val landscape: Boolean get() = w > h
    /** Shorter screen side. Sizes expressed against this look the same in portrait and landscape. */
    val m: Float get() = min(w, h)
    fun box(l: Float, t: Float, r: Float, b: Float): RectF = RectF(l * w, t * h, r * w, b * h)
}

/** A prepared composition for one lyric line: measured, broken into lines, positioned. Never touched again per frame. */
private fun estimateCompBytes(blocks: Array<Block>, params: FloatArray, labels: Array<String>): Int {
    var bytes = 128L + params.size * 4L
    for (label in labels) bytes += 40L + label.length * 2L
    for (block in blocks) {
        bytes += 128L + block.words.size * 112L
        for (word in block.words) {
            bytes += 64L + word.text.length * 2L + word.bounds.size * 4L + word.cuts.size * 4L
        }
    }
    return bytes.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
}

class Comp(
    val blocks: Array<Block>, val params: FloatArray, val seed: Int, val labels: Array<String> = emptyArray(),
    /** Estimated retained bytes. Templates with private bitmaps/tracks supply a more accurate value. */
    val cost: Int = estimateCompBytes(blocks, params, labels)
) {
    /** Optional template-owned prepared data (recorded physics, particle samples, or a bitmap). */
    var extra: Any? = null
    fun s(i: Int): String = if (i in labels.indices) labels[i] else ""
    fun b(i: Int): Block = if (i in blocks.indices) blocks[i] else Block.EMPTY
    fun p(i: Int, def: Float = 0f): Float = if (i in params.indices) params[i] else def
    companion object { val NONE = Comp(emptyArray(), FloatArray(0), 0) }
}

/** What the player hands the engine each frame. Reused, never reallocated. */
class ReelInput {
    var timeline: ReelTimeline? = null
    var songMs: Float = 0f
    var durMs: Long = 0L
    var accent: Int = 0xFF8AB4FF.toInt()
    var dark: Boolean = true
    var calm: Boolean = false
    var wave: FloatArray? = null
    var title: String = ""
    var artist: String = ""
    var album: String = ""
    var art: Bitmap? = null
    /** Screen-space gravity in g units. Upright portrait is approximately (0, 1). */
    var tiltX: Float = 0f
    var tiltY: Float = 1f
    var tiltLive: Boolean = false
    /** A one-frame shake impulse; the engine consumes and clears it. */
    @Volatile var shake: Float = 0f
    /** Set by the UI frame governor when effects need a cheaper drawing path. */
    var lite: Boolean = false
    /** OLED mode: every template draws on pure black and skips its own backdrop (moving shapes, scenery glows, figures). */
    var oled: Boolean = false
    /** Camera follows the word being sung (templates that support it). */
    var camera: Boolean = true
}

/** Per-frame state shared with the active template. One instance, mutated in place. */
class Frame(val fx: Fx) {
    lateinit var c: Canvas
    lateinit var env: Env
    var w = 0f; var h = 0f; var dp = 1f
    /** Song time in seconds (continuous, so a paused reel holds still and a seek is reproducible). */
    var clock = 0f
    var songMs = 0f
    var durMs = 0L
    var comp: Comp = Comp.NONE
    var beat: Beat = DUMMY
    /** Milliseconds since this line began (a few ms ahead so entrances finish as the singer starts). */
    var t = 0f
    var dur = 1f
    var tin = 0f
    var out = 0f
    var speed = 1f
    var level = 0f
    var accent = 0
    var dark = true
    var calm = false
    var frameNo = 0
    var active = false
    /** Time since the previous rendered frame, clamped so live physics cannot explode after a pause. */
    var dtMs = 16f
    var tiltX = 0f; var tiltY = 1f
    var tiltLive = false
    var shake = 0f
    var lite = false
    var camera = true
    /** m:ss of the playhead and "-m:ss" left, refreshed once per second. */
    var timeText = "0:00"; var leftText = "-0:00"
    var titleUp = ""; var artistUp = ""; var nowPlayingTitle = ""
    /** Scratch space for per-frame arrays so templates never allocate while drawing. */
    val scratch = FloatArray(96)
    var title = ""; var artist = ""; var album = ""
    var art: Bitmap? = null
    var wave: FloatArray? = null
    /** Last started lyric and cached composition, available to templates that draw through instrumental gaps. */
    var lastBeat: Beat = DUMMY
    var lastComp: Comp = Comp.NONE
    /** Whole-song progress 0..1. */
    val songProgress: Float get() = if (durMs > 0L) Ease.clamp01(songMs / durMs) else 0f

    /** Nominal-millisecond segment of this line's timeline; energy speeds it up or slows it down. */
    fun seg(a: Float, b: Float): Float = Ease.seg(t * speed, a, b)
    /** Entrance progress of item [k] of [n]: staggered, with the total stagger capped so long lines never drag. */
    fun stag(k: Int, n: Int, stepMs: Float, durMs: Float): Float {
        val step = min(stepMs, 340f / max(1, n))
        return Ease.seg(t * speed, k * step, k * step + durMs)
    }
    /** Real ELRC timing only. Milliseconds since word [k] began, or -1 when this line has no word timings. */
    fun wordAge(k: Int): Float {
        val ws = beat.words ?: return -1f
        if (k !in ws.indices) return -1f
        return songMs - ws[k].startMs
    }
    val hasWordTiming: Boolean get() = beat.words != null
    /** Index of the word currently sung (real timings), -1 if none or unknown. */
    fun activeWord(): Int {
        val ws = beat.words ?: return -1
        var r = -1
        for (i in ws.indices) if (ws[i].startMs <= songMs) r = i else break
        return r
    }
    /** Loudness near the playhead (+[offsetMs]) from the cached waveform, else a decaying hit at each line start. */
    fun levelAt(offsetMs: Float): Float {
        val wv = wave
        if (wv != null && wv.isNotEmpty() && durMs > 0L) {
            val i = (((songMs + offsetMs) / durMs) * wv.size).toInt().coerceIn(0, wv.size - 1)
            return wv[i]
        }
        return Ease.hit(t + offsetMs, 700f) * (0.5f + 0.5f * beat.energy)
    }

    companion object {
        val DUMMY = Beat(0, 0, 0L, 1L, 1L, "", null, null, emptyList(), emptyList(), 0, 1, 0.5f, Beat.Kind.NORMAL, false, 0)
    }
}

/**
 * A template = composition rules + an animation sequence. It owns no state: [compose] is a pure function (runs on a
 * background thread ahead of time), [background] runs every frame, [foreground] only while a lyric is on screen.
 */
abstract class ReelTemplate(val id: String, val label: String, val tagline: String, val swatchA: Int, val swatchB: Int) {
    /** Reads the waveform (loudness) to react to the music. */
    open val usesLevel: Boolean = false
    /** True only for templates that need device orientation / motion sensor input. */
    open val usesTilt: Boolean = false
    /** Expensive to prepare (for example recorded physics or bitmap sampling); gets a shorter prewarm horizon. */
    open val heavy: Boolean = false
    /** True when idle() should keep drawing the last started lyric during a gap or preparation miss. */
    open val usesLastLine: Boolean = false
    /** Optional category shown in the reel header. */
    open val badge: String = ""
    /** Colour behind everything; also used for the fade-through when switching templates. */
    abstract val bgColor: Int
    /** Background for the current app theme (light/dark aware templates override this). */
    open fun bg(dark: Boolean): Int = bgColor
    abstract fun compose(b: Beat, e: Env): Comp
    abstract fun background(f: Frame)
    abstract fun foreground(f: Frame)
    /** Drawn instead of [foreground] between lines (instrumentals, intro). Default: the background alone. */
    open fun idle(f: Frame) {}
}

class ReelEngine {
    private data class Key(val tpl: String, val timeline: Int, val beat: Int, val w: Int, val h: Int, val dp: Float, val accent: Int, val dark: Boolean)

    /** Byte-weighted LRU. 10 MB is the ceiling for prepared line compositions and their private payloads. */
    private val comps = object : LruCache<Key, Comp>(MAX_COST) {
        override fun sizeOf(key: Key, value: Comp): Int = value.cost.coerceAtLeast(1)
    }
    private val pending = ConcurrentHashMap.newKeySet<Key>()
    private val prepQueue = PriorityBlockingQueue<Runnable>(MAX_PENDING)
    private val pool = ThreadPoolExecutor(
        1, 1, 0L, TimeUnit.MILLISECONDS, prepQueue
    ) { r -> Thread(r, "khaas-reel-prep").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    private val taskSequence = AtomicLong(0L)
    private val readySequence = AtomicLong(0L)
    private val queueLock = Any()
    @Volatile private var activeTplId: String = ""
    @Volatile private var activeTimelineId: Int = -1
    @Volatile private var activeEnv: Env? = null
    /** Monotonic signal for the UI render loop: a composition for the active reel became available. */
    val compReadySeq: Long get() = readySequence.get()

    private inner class PrepTask(
        val priority: Int,
        val sequence: Long,
        val key: Key,
        val tpl: ReelTemplate,
        val timeline: ReelTimeline,
        val beat: Beat,
        val env: Env
    ) : Runnable, Comparable<PrepTask> {
        override fun compareTo(other: PrepTask): Int {
            val byPriority = priority.compareTo(other.priority)
            return if (byPriority != 0) byPriority else sequence.compareTo(other.sequence)
        }

        override fun run() {
            try {
                if (isStale(this)) return
                val prepared = runCatching { tpl.compose(beat, env) }.getOrElse { Comp.NONE }
                if (isStale(this)) return
                comps.put(key, prepared)
                if (tpl.id == activeTplId && timeline.id == activeTimelineId) readySequence.incrementAndGet()
            } finally {
                pending.remove(key)
            }
        }
    }

    private val fx = Fx()
    private val frame = Frame(fx)

    private var env: Env? = null
    private var curKey: Key? = null
    private var curComp: Comp = Comp.NONE
    private var lastTpl = ""
    private var switchAt = Long.MIN_VALUE
    private var smooth = 0f
    private var counter = 0
    private var lastSec = -1
    private var lastNanos = 0L
    private var warmedTimeline = -1
    private var warmedTemplate = ""
    private var lastTitle: String? = null
    private var lastArtist: String? = null

    fun release() {
        pool.shutdownNow()
        synchronized(queueLock) { prepQueue.clear(); pending.clear() }
        comps.evictAll()
        fx.clearCaches()
        curKey = null
        curComp = Comp.NONE
    }

    fun trimMemory(level: Int) {
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
            comps.evictAll(); fx.clearCaches(); curKey = null; curComp = Comp.NONE; warmedTimeline = -1; warmedTemplate = ""
        } else if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            comps.trimToSize(comps.size() / 2)
        }
    }

    /**
     * Prepares lines in priority order: 0 = current line, 1 = selected-template lookahead,
     * 2 = neighbouring templates. An active request can evict queued neighbour work when full.
     */
    fun prepare(tpl: ReelTemplate, tl: ReelTimeline?, e: Env, from: Int, count: Int = 4, priority: Int = 1) {
        if (tl == null || tl.beats.isEmpty() || count <= 0) return
        val first = max(0, from)
        val last = min(tl.beats.size - 1, from + count - 1)
        if (first > last) return
        for (i in first..last) {
            val key = Key(tpl.id, tl.id, i, e.w.toInt(), e.h.toInt(), e.dp, e.accent, e.dark)
            if (comps.get(key) != null) continue
            val taskPriority = if (priority <= 0 && i == from) 0 else priority.coerceAtLeast(1)
            enqueue(PrepTask(taskPriority, taskSequence.incrementAndGet(), key, tpl, tl, tl.beats[i], e))
        }
    }

    private fun enqueue(task: PrepTask) {
        synchronized(queueLock) {
            if (comps.get(task.key) != null || pending.contains(task.key)) return
            while (pending.size >= MAX_PENDING) {
                // Preserve capacity for the selected lyric by evicting the lowest-priority queued work first.
                val victim = prepQueue.toList().filterIsInstance<PrepTask>()
                    .filter { it.priority > task.priority }
                    .maxWithOrNull(compareBy<PrepTask>({ it.priority }, { it.sequence })) ?: break
                if (prepQueue.remove(victim)) pending.remove(victim.key) else break
            }
            // Neighbour warming is opportunistic; active work receives a small bounded reserve.
            if (pending.size >= MAX_PENDING && task.priority >= 2) return
            if (pending.size >= MAX_PENDING + ACTIVE_RESERVE) return
            if (!pending.add(task.key)) return
            runCatching { pool.execute(task) }.onFailure { pending.remove(task.key) }
        }
    }

    private fun isCurrentNeighbour(templateId: String): Boolean {
        val current = activeTplId
        if (current.isEmpty() || templateId == current) return false
        for (step in NEIGHBOURS) if (ReelTemplates.next(current, step).id == templateId) return true
        return false
    }

    private fun isStale(task: PrepTask): Boolean {
        if (task.timeline.id != activeTimelineId) return true
        val currentEnv = activeEnv ?: return true
        if (task.key.w != currentEnv.w.toInt() || task.key.h != currentEnv.h.toInt() ||
            task.key.dp != currentEnv.dp || task.key.accent != currentEnv.accent || task.key.dark != currentEnv.dark) return true
        if (task.tpl.id == activeTplId) return false
        return task.priority < 2 || !isCurrentNeighbour(task.tpl.id)
    }

    private fun pruneQueuedWork() {
        synchronized(queueLock) {
            val queued = prepQueue.toList().filterIsInstance<PrepTask>()
            for (task in queued) {
                if (prepQueue.remove(task)) pending.remove(task.key)
            }
        }
    }

    private fun compFor(tpl: ReelTemplate, tl: ReelTimeline, idx: Int, e: Env): Comp? {
        val key = Key(tpl.id, tl.id, idx, e.w.toInt(), e.h.toInt(), e.dp, e.accent, e.dark)
        if (key == curKey) return curComp

        val composition = comps.get(key)
        if (composition == null) {
            // Never compose on the Canvas thread: even typography measurement can hitch a 90 Hz frame.
            // All cache misses are scheduled in the preparation pool and the existing background remains visible.
            prepare(tpl, tl, e, idx, lookAhead(tpl), priority = 0)
            return null
        }

        curKey = key
        curComp = composition
        prepare(tpl, tl, e, idx + 1, lookAhead(tpl), priority = 1)
        if (idx > 0) prepare(tpl, tl, e, idx - 1, 1, priority = 1)
        return composition
    }

    /** Cached composition for an idle frame; a miss is queued and never composed on the Canvas thread. */
    private fun peekComp(tpl: ReelTemplate, tl: ReelTimeline, idx: Int, e: Env): Comp {
        val key = Key(tpl.id, tl.id, idx, e.w.toInt(), e.h.toInt(), e.dp, e.accent, e.dark)
        if (key == curKey) return curComp
        val cached = comps.get(key)
        if (cached == null) prepare(tpl, tl, e, idx, 1, priority = 1)
        return cached ?: Comp.NONE
    }

    /** Warm the two templates on either side of the current one, so a swipe is less likely to hit a cold composition. */
    private fun warmNeighbours(tpl: ReelTemplate, tl: ReelTimeline?, e: Env, idx: Int) {
        if (tl == null || tl.beats.isEmpty()) return
        for (step in NEIGHBOURS) {
            val neighbour = ReelTemplates.next(tpl.id, step)
            prepare(neighbour, tl, e, idx, if (neighbour.heavy) 1 else 2, priority = 2)
        }
    }

    fun render(cv: Canvas, w: Int, h: Int, dp: Float, tpl: ReelTemplate, inp: ReelInput, nowNanos: Long) {
        if (w <= 0 || h <= 0) return
        val incomingTimelineId = inp.timeline?.id ?: -1
        val activeChanged = activeTplId != tpl.id || activeTimelineId != incomingTimelineId
        activeTplId = tpl.id
        activeTimelineId = incomingTimelineId
        val oldEnv = env
        val environmentChanged = oldEnv == null || oldEnv.w.toInt() != w || oldEnv.h.toInt() != h ||
            oldEnv.accent != inp.accent || oldEnv.dark != inp.dark || oldEnv.dp != dp
        val e = if (environmentChanged) {
            Env(w.toFloat(), h.toFloat(), dp, inp.accent, inp.dark).also {
                env = it; curKey = null; warmedTimeline = -1; warmedTemplate = ""
            }
        } else oldEnv!!
        activeEnv = e
        if (activeChanged || environmentChanged) pruneQueuedWork()
        val here = max(0, inp.timeline?.indexAt(inp.songMs.toLong()) ?: 0)
        if (tpl.id != lastTpl) {
            lastTpl = tpl.id; switchAt = nowNanos; curKey = null; warmedTimeline = -1; warmedTemplate = ""
            prepare(tpl, inp.timeline, e, here, lookAhead(tpl), priority = 0)
        }
        val currentTimeline = inp.timeline
        fx.lite = inp.lite

        val f = frame
        f.c = cv; f.env = e; f.w = w.toFloat(); f.h = h.toFloat(); f.dp = dp
        f.songMs = inp.songMs; f.clock = inp.songMs / 1000f; f.durMs = inp.durMs
        f.accent = inp.accent; f.dark = inp.dark; f.calm = inp.calm
        f.title = inp.title; f.artist = inp.artist; f.album = inp.album; f.art = inp.art; f.wave = inp.wave
        f.frameNo = ++counter
        f.dtMs = if (lastNanos == 0L || nowNanos <= lastNanos) 16f else ((nowNanos - lastNanos) / 1_000_000f).coerceIn(1f, 50f)
        lastNanos = nowNanos
        f.tiltX = inp.tiltX; f.tiltY = inp.tiltY; f.tiltLive = inp.tiltLive
        f.shake = inp.shake; inp.shake = 0f
        f.lite = inp.lite
        f.camera = inp.camera
        fx.lite = f.lite
        val sec = (inp.songMs / 1000f).toInt()
        if (sec != lastSec) {
            lastSec = sec
            f.timeText = mmss(sec)
            f.leftText = "-" + mmss(max(0, (inp.durMs / 1000L).toInt() - sec))
        }
        if (inp.title !== lastTitle) { lastTitle = inp.title; f.titleUp = inp.title.uppercase(); f.nowPlayingTitle = "NOW PLAYING  •  " + f.titleUp }
        if (inp.artist !== lastArtist) { lastArtist = inp.artist; f.artistUp = inp.artist.uppercase() }

        val tl = inp.timeline
        val idx = tl?.indexAt(inp.songMs.toLong()) ?: -1
        val beat = if (tl != null && idx >= 0) tl.beats[idx] else null
        val composition = if (beat != null && inp.songMs < beat.holdEndMs && tl != null) compFor(tpl, tl, idx, e) else null
        // Queue the current line first (compFor may have just scheduled expensive work), then warm nearby themes.
        if (currentTimeline != null) {
            if (warmedTimeline != currentTimeline.id || warmedTemplate != tpl.id) {
                warmedTimeline = currentTimeline.id
                warmedTemplate = tpl.id
                warmNeighbours(tpl, currentTimeline, e, here)
            }
        }
        val active = beat != null && composition != null && composition !== Comp.NONE
        f.active = active
        if (beat != null && active && tl != null && composition != null) {
            f.beat = beat
            f.comp = composition
            f.t = inp.songMs - beat.startMs + LEAD
            f.dur = beat.durMs.toFloat() + LEAD
            f.speed = if (inp.calm) min(1f, beat.speed) else beat.speed
            f.tin = Ease.outCubic(Ease.seg(f.t * f.speed, 0f, 520f))
            val outMs = (f.dur * 0.18f).coerceIn(160f, 420f)
            f.out = Ease.seg(f.t, f.dur - outMs, f.dur)
            f.lastBeat = Frame.DUMMY
            f.lastComp = Comp.NONE
        } else {
            f.beat = Frame.DUMMY; f.comp = Comp.NONE; f.t = 0f; f.dur = 1f; f.speed = 1f; f.tin = 0f; f.out = 0f
            if (tl != null) prepare(tpl, tl, e, max(0, idx + 1), 3, priority = 1)
            if (tpl.usesLastLine && beat != null && tl != null) {
                f.lastBeat = beat
                f.lastComp = peekComp(tpl, tl, idx, e)
            } else {
                f.lastBeat = Frame.DUMMY
                f.lastComp = Comp.NONE
            }
        }
        val target = if (tpl.usesLevel) f.levelAt(0f) else 0f
        smooth += (target - smooth) * 0.4f
        f.level = smooth

        val saved = cv.save()
        try {
            if (inp.oled) {
                // Pure black instead of the template's backdrop. Templates built on paper-white get their ink inverted so the lyric stays readable.
                fx.fill(cv, OLED_BLACK)
                val invert = Col.luma(tpl.bg(inp.dark)) > 0.55f
                if (invert) cv.saveLayer(0f, 0f, w.toFloat(), h.toFloat(), invertPaint)
                if (active) tpl.foreground(f) else tpl.idle(f)
            } else {
                tpl.background(f)
                if (active) tpl.foreground(f) else tpl.idle(f)
            }
        } catch (_: Throwable) {
            // A faulty effect must never take the player down: drop this frame, keep going.
        } finally { cv.restoreToCount(saved) }

        // Fade-through when a template is opened or switched.
        val age = (nowNanos - switchAt) / 1_000_000f
        if (age in 0f..340f) fx.rect(cv, 0f, 0f, w.toFloat(), h.toFloat(), if (inp.oled) OLED_BLACK else tpl.bg(inp.dark), 1f - Ease.outCubic(age / 340f))
    }

    /** Heavy bitmap/physics themes prewarm fewer lyric lines to limit CPU spikes and battery work. */
    private fun lookAhead(tpl: ReelTemplate): Int = if (tpl.heavy) 3 else 6

    private fun mmss(total: Int): String {
        val m = total / 60; val s = total % 60
        return m.toString() + ":" + (if (s < 10) "0" else "") + s.toString()
    }

    /** Turns light "paper" ink into light-on-black: used only for light-backdrop templates in OLED mode. */
    private val invertPaint = Paint().apply {
        colorFilter = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f
        )))
    }

    companion object {
        const val OLED_BLACK = 0xFF000000.toInt()
        const val LEAD = 60f
        const val MAX_COST = 10_000_000
        const val MAX_PENDING = 96
        private const val ACTIVE_RESERVE = 8
        private val NEIGHBOURS = intArrayOf(1, -1, 2, -2)
    }
}
