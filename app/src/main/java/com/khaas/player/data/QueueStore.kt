package com.khaas.player.data

import android.content.Context

/** Remembers the play queue (ids only), the current song and position, so the queue survives the app being killed or the phone restarting. */
object QueueStore {
    class Saved(val ids: LongArray, val index: Int, val posMs: Long)

    private fun sp(c: Context) = c.applicationContext.getSharedPreferences("khaas_queue", Context.MODE_PRIVATE)

    fun saveIds(c: Context, ids: LongArray) { sp(c).edit().putString("ids", ids.joinToString(",")).apply() }
    fun savePos(c: Context, mediaId: Long, posMs: Long) { sp(c).edit().putLong("cur", mediaId).putLong("pos", posMs).apply() }

    fun load(c: Context): Saved? {
        val p = sp(c)
        val s = p.getString("ids", null)?.takeIf { it.isNotBlank() } ?: return null
        val ids = s.split(',').mapNotNull { it.toLongOrNull() }.toLongArray()
        if (ids.isEmpty()) return null
        val cur = p.getLong("cur", -1L)
        val idx = ids.indexOf(cur).coerceAtLeast(0)
        return Saved(ids, idx, if (ids[idx] == cur) p.getLong("pos", 0L) else 0L)
    }
}
