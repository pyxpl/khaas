package com.khaas.player.lyrics

/** Separate lyric variants available for a track. */
enum class LyricsKind(val label: String) { EMBEDDED("Embedded"), LRC(".lrc"), ELRC(".elrc") }

/**
 * [variants] = Embedded / .lrc / .elrc. [extras] = every other source found online (LRCLIB, Kugou, NetEase, ...), so the user
 * can pick which one the lyrics panel shows. [shownExtra] >= 0 means that extra is the one on screen.
 */
class LyricsOptions(
    val variants: Map<LyricsKind, Lyrics>,
    val shown: LyricsKind,
    val pinned: Boolean = false,
    val extras: List<Lyrics> = emptyList(),
    val shownExtra: Int = -1
) {
    val lyrics: Lyrics get() = extras.getOrNull(shownExtra) ?: variants.getValue(shown)
    fun has(kind: LyricsKind): Boolean = variants.containsKey(kind)

    /** Prefer an actual synced source (online LRC first, then embedded) for audio alignment. */
    fun bestSynced(): Lyrics? = variants[LyricsKind.LRC]?.takeIf { it.synced }
        ?: variants[LyricsKind.EMBEDDED]?.takeIf { it.synced }

    companion object {
        fun single(lyrics: Lyrics): LyricsOptions {
            val kind = when {
                lyrics.wordSynced -> LyricsKind.ELRC
                lyrics.source.startsWith("Embedded", ignoreCase = true) -> LyricsKind.EMBEDDED
                else -> LyricsKind.LRC
            }
            return LyricsOptions(mapOf(kind to lyrics), kind)
        }

        /**
         * Which of the three slots to open with. An estimated-word copy never beats real line sync (it looks the same), so it is
         * only a last resort here; reels still read its words when the user picks the .elrc chip.
         */
        fun choose(
            variants: Map<LyricsKind, Lyrics>,
            pick: LyricsKind?,
            edited: LyricsKind? = null,
            onlineFirst: Boolean = false
        ): LyricsKind? {
            if (variants.isEmpty()) return null
            if (pick != null && variants.containsKey(pick)) return pick
            fun real(k: LyricsKind) = variants[k]?.takeIf { !it.isGuess() }
            fun onlineSynced(k: LyricsKind) = variants[k]?.takeIf { it.synced && !it.isGuess() && it.isOnline() }
            val order = buildList {
                edited?.let { add(it) }
                if (real(LyricsKind.ELRC)?.synced == true) add(LyricsKind.ELRC)
                if (onlineFirst) {
                    if (onlineSynced(LyricsKind.LRC) != null) add(LyricsKind.LRC)
                    if (onlineSynced(LyricsKind.EMBEDDED) != null) add(LyricsKind.EMBEDDED)
                    if (real(LyricsKind.LRC)?.synced == true) add(LyricsKind.LRC)
                    if (real(LyricsKind.EMBEDDED)?.synced == true) add(LyricsKind.EMBEDDED)
                } else {
                    if (real(LyricsKind.EMBEDDED)?.synced == true) add(LyricsKind.EMBEDDED)
                    if (real(LyricsKind.LRC)?.synced == true) add(LyricsKind.LRC)
                }
                add(LyricsKind.ELRC)
                add(LyricsKind.EMBEDDED)
                add(LyricsKind.LRC)
            }
            return order.firstOrNull(variants::containsKey)
        }

        /**
         * With "online first" and no choice made by the user: the best synced ONLINE lyric across the slots and the extras.
         * Real word sync beats line sync; an estimated copy is skipped. Returns the slot, or null kind with [OnlinePick.extraIndex] set.
         */
        fun bestOnline(variants: Map<LyricsKind, Lyrics>, extras: List<Lyrics>): OnlinePick? {
            var best: OnlinePick? = null
            var bestScore = -1
            fun consider(l: Lyrics, kind: LyricsKind?, extra: Int) {
                if (!l.synced || l.isGuess() || !l.isOnline()) return
                val sc = l.rank()
                if (sc > bestScore) { bestScore = sc; best = OnlinePick(kind, extra) }
            }
            for ((k, v) in variants) consider(v, k, -1)
            extras.forEachIndexed { i, e -> consider(e, null, i) }
            return best
        }
    }
}

class OnlinePick(val kind: LyricsKind?, val extraIndex: Int)

/** All local and online variants collected for a single track. */
class LyricsPack(
    val variants: Map<LyricsKind, Lyrics>,
    val edited: LyricsKind? = null,
    val err: String? = null,
    val extras: List<Lyrics> = emptyList()
) {
    fun bestSynced(): Lyrics? = variants[LyricsKind.LRC]?.takeIf { it.synced }
        ?: variants[LyricsKind.EMBEDDED]?.takeIf { it.synced }
}
