package com.khaas.player.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.KeyEvent
import android.widget.RemoteViews
import com.khaas.player.R
import com.khaas.player.ui.MainActivity
import java.io.File
import java.io.FileOutputStream

/** Small shared state for the two new, task-focused home-screen widgets. */
object WidgetHub {
    class State(
        val title: String,
        val artist: String,
        val playing: Boolean,
        val accent: Int,
        val seed: Int,
        val positionMs: Long,
        val durationMs: Long
    )

    private const val COVER_FILE = "khaas-widget-cover.jpg"
    @Volatile private var lastArt: Bitmap? = null
    private var decoded: Bitmap? = null
    private var decodedStamp = -1L
    private val derived = HashMap<String, Bitmap>()

    @Synchronized fun store(
        ctx: Context, title: String, artist: String, playing: Boolean, art: Bitmap?,
        positionMs: Long = 0L, durationMs: Long = 0L
    ) {
        val sp = ctx.getSharedPreferences("widget", 0)
        var accent = sp.getInt("c", WidgetArt.FALLBACK_ACCENT)
        val file = File(ctx.filesDir, COVER_FILE)
        if (art !== lastArt || (art == null && file.exists())) {
            lastArt = art
            persistCover(file, art)
            accent = if (art != null) runCatching { WidgetArt.accentOf(art) }.getOrDefault(WidgetArt.FALLBACK_ACCENT) else WidgetArt.FALLBACK_ACCENT
            derived.clear(); decoded = null; decodedStamp = -1L
        }
        val key = "$title\u0000$artist"
        if (key != sp.getString("k", null)) derived.clear()
        sp.edit()
            .putString("t", title).putString("a", artist).putBoolean("p", playing)
            .putInt("c", accent).putString("k", key)
            .putLong("pos", positionMs.coerceAtLeast(0L)).putLong("dur", durationMs.coerceAtLeast(0L))
            .apply()
    }

    fun storeProgress(ctx: Context, positionMs: Long, durationMs: Long) {
        ctx.getSharedPreferences("widget", 0).edit()
            .putLong("pos", positionMs.coerceAtLeast(0L)).putLong("dur", durationMs.coerceAtLeast(0L)).apply()
    }

    fun state(ctx: Context): State {
        val sp = ctx.getSharedPreferences("widget", 0)
        val title = sp.getString("t", "Khaas") ?: "Khaas"
        val artist = sp.getString("a", "Tap to open") ?: ""
        return State(title, artist, sp.getBoolean("p", false), sp.getInt("c", WidgetArt.FALLBACK_ACCENT),
            "$title\u0000$artist".hashCode(), sp.getLong("pos", 0L), sp.getLong("dur", 0L))
    }

    private fun persistCover(file: File, src: Bitmap?) {
        if (src == null) { runCatching { file.delete() }; return }
        runCatching {
            val maxSide = 480
            val scale = minOf(1f, maxSide.toFloat() / maxOf(src.width, src.height).coerceAtLeast(1))
            val small = if (scale < 1f) Bitmap.createScaledBitmap(src, (src.width * scale).toInt().coerceAtLeast(1), (src.height * scale).toInt().coerceAtLeast(1), true) else src
            val tmp = File(file.parentFile, "$COVER_FILE.tmp")
            FileOutputStream(tmp).use { out -> small.compress(Bitmap.CompressFormat.JPEG, 90, out); out.flush() }
            if (!tmp.renameTo(file)) { tmp.copyTo(file, overwrite = true); tmp.delete() }
            if (small !== src && !small.isRecycled) small.recycle()
        }
    }

    @Synchronized fun cover(ctx: Context): Bitmap? {
        val file = File(ctx.filesDir, COVER_FILE)
        if (!file.isFile || file.length() <= 0L) { decoded = null; decodedStamp = -1L; return null }
        if (decoded != null && file.lastModified() == decodedStamp) return decoded
        decoded = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
        decodedStamp = file.lastModified()
        return decoded
    }

    @Synchronized fun cached(name: String, build: () -> Bitmap): Bitmap = derived.getOrPut(name, build)
    fun px(ctx: Context, dp: Int): Int = (dp * minOf(ctx.resources.displayMetrics.density, 2f)).toInt()

    fun key(ctx: Context, code: Int): PendingIntent = PendingIntent.getBroadcast(
        ctx, code,
        Intent(Intent.ACTION_MEDIA_BUTTON).setClass(ctx, androidx.media3.session.MediaButtonReceiver::class.java)
            .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, code)),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    fun open(ctx: Context, req: Int = 0): PendingIntent = PendingIntent.getActivity(
        ctx, req, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    fun backdrop(ctx: Context, rv: RemoteViews, st: State, wDp: Int, hDp: Int, viewId: Int = R.id.w_bg) {
        val bmp = cached("bg|$wDp|$hDp") { WidgetArt.backdrop(st.accent, st.seed, px(ctx, wDp), px(ctx, hDp)) }
        rv.setImageViewBitmap(viewId, bmp)
    }

    /** [radiusFrac] 0 = square corners, for a cover that runs edge to edge and is clipped by the widget's own outline. */
    fun art(ctx: Context, rv: RemoteViews, cover: Bitmap?, accent: Int, dp: Int, viewId: Int = R.id.w_art, radiusFrac: Float = 0.2f) {
        val bmp = cached("art|$dp|$radiusFrac") {
            if (cover != null) WidgetArt.cover(cover, px(ctx, dp), radiusFrac) else WidgetArt.placeholder(px(ctx, dp), accent, radiusFrac)
        }
        rv.setImageViewBitmap(viewId, bmp)
        rv.setViewPadding(viewId, 0, 0, 0, 0)
        rv.setInt(viewId, "setBackgroundResource", 0)
    }

    fun play(ctx: Context, rv: RemoteViews, st: State, dp: Int, viewId: Int = R.id.w_play) {
        val bmp = cached("play|$dp|${st.playing}") { WidgetArt.playButton(px(ctx, dp), st.accent, st.playing) }
        rv.setImageViewBitmap(viewId, bmp)
        rv.setViewPadding(viewId, 0, 0, 0, 0)
        rv.setContentDescription(viewId, if (st.playing) "Pause" else "Play")
        rv.setOnClickPendingIntent(viewId, key(ctx, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
    }

    fun nav(ctx: Context, rv: RemoteViews) {
        rv.setOnClickPendingIntent(R.id.w_prev, key(ctx, KeyEvent.KEYCODE_MEDIA_PREVIOUS))
        rv.setOnClickPendingIntent(R.id.w_next, key(ctx, KeyEvent.KEYCODE_MEDIA_NEXT))
        rv.setContentDescription(R.id.w_prev, "Previous song")
        rv.setContentDescription(R.id.w_next, "Next song")
    }

    fun progress(ctx: Context, rv: RemoteViews, st: State) {
        val frac = if (st.durationMs > 0L) (st.positionMs.toFloat() / st.durationMs).coerceIn(0f, 1f) else 0f
        rv.setImageViewBitmap(R.id.w_progress, WidgetArt.bar(px(ctx, 150), px(ctx, 14), frac, st.accent))
        rv.setTextViewText(R.id.w_elapsed, time(st.positionMs))
        rv.setTextViewText(R.id.w_duration, time(st.durationMs))
    }

    private fun skipButtons(ctx: Context, rv: RemoteViews, prev: Int, next: Int) {
        rv.setImageViewBitmap(prev, cached("skip|back") { WidgetArt.skip(px(ctx, 30), false) })
        rv.setImageViewBitmap(next, cached("skip|fwd") { WidgetArt.skip(px(ctx, 30), true) })
        rv.setViewPadding(prev, 0, 0, 0, 0); rv.setViewPadding(next, 0, 0, 0, 0)
        rv.setOnClickPendingIntent(prev, key(ctx, KeyEvent.KEYCODE_MEDIA_PREVIOUS))
        rv.setOnClickPendingIntent(next, key(ctx, KeyEvent.KEYCODE_MEDIA_NEXT))
    }

    /** Now Playing widget (4x2): cover on the left dissolving into the card, text and controls on the right. */
    fun nowPlaying(ctx: Context, rv: RemoteViews, st: State, cover: Bitmap?) {
        rv.setTextViewText(R.id.w_title, st.title)
        rv.setTextViewText(R.id.w_artist, st.artist)
        val bg = cached("np-bg|${st.accent}") { WidgetArt.wide(cover, st.accent, st.seed, px(ctx, 300), px(ctx, 150), 0.46f) }
        rv.setImageViewBitmap(R.id.w_bg, bg)
        play(ctx, rv, st, 44)
        skipButtons(ctx, rv, R.id.w_prev, R.id.w_next)
        progress(ctx, rv, st)
        rv.setOnClickPendingIntent(R.id.w_root, open(ctx, 100))
    }

    /** Quick controls (4x1): a slim Khaas pill, cover on the left edge, song name, previous / play / next. */
    fun quick(ctx: Context, rv: RemoteViews, st: State, cover: Bitmap?) {
        rv.setTextViewText(R.id.q_title, st.title)
        rv.setTextViewText(R.id.q_artist, st.artist)
        rv.setImageViewBitmap(R.id.q_bg, cached("q-bg|${st.accent}") { WidgetArt.wide(cover, st.accent, st.seed, px(ctx, 280), px(ctx, 68), 0.26f) })
        val bmp = cached("quick-play|${st.playing}") { WidgetArt.playButton(px(ctx, 38), st.accent, st.playing) }
        rv.setImageViewBitmap(R.id.q_play, bmp)
        rv.setContentDescription(R.id.q_play, if (st.playing) "Pause" else "Play")
        rv.setOnClickPendingIntent(R.id.q_play, key(ctx, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        skipButtons(ctx, rv, R.id.q_prev, R.id.q_next)
        rv.setOnClickPendingIntent(R.id.q_root, open(ctx, 101))
    }

    /**
     * The Poster widget: the cover is the whole widget (with the lower part sinking into the song colour), plus title,
     * artist and previous / play / next. No progress bar on purpose: nothing has to be pushed to the home screen while the song plays.
     */
    fun poster(ctx: Context, rv: RemoteViews, st: State, cover: Bitmap?) {
        rv.setTextViewText(R.id.p_title, st.title)
        rv.setTextViewText(R.id.p_artist, st.artist)
        val art = cached("poster|240") { if (cover != null) WidgetArt.poster(cover, px(ctx, 240), st.accent) else WidgetArt.placeholder(px(ctx, 240), st.accent, 0f) }
        rv.setImageViewBitmap(R.id.p_art, art)
        val play = cached("poster-play|${st.playing}") { WidgetArt.playButton(px(ctx, 46), st.accent, st.playing) }
        rv.setImageViewBitmap(R.id.p_play, play)
        rv.setViewPadding(R.id.p_play, 0, 0, 0, 0)
        rv.setContentDescription(R.id.p_play, if (st.playing) "Pause" else "Play")
        rv.setOnClickPendingIntent(R.id.p_play, key(ctx, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        skipButtons(ctx, rv, R.id.p_prev, R.id.p_next)
        rv.setOnClickPendingIntent(R.id.p_root, open(ctx, 102))
    }

    private fun time(ms: Long): String {
        val seconds = (ms.coerceAtLeast(0L) / 1000L).toInt()
        return "%d:%02d".format(seconds / 60, seconds % 60)
    }
}
