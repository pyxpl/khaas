package com.khaas.player.reel

import kotlin.math.max

/**
 * ELRC theme: classic word-by-word karaoke. Every word starts dim and a bright colour sweeps across it exactly while it is
 * sung, using the real word timings of an enhanced-LRC (ELRC) source. Lines that only have line timing still work: the
 * words are spread across the line (the badge in the corner says which of the two you are looking at).
 * The translation / Hinglish line sits under the lyric, the next line is a quiet hint below it.
 */
class ElrcSweepTemplate : ReelTemplate(
    "ELRC", "ELRC Karaoke", "Word-timed colour sweep, translation underneath",
    0xFF59E0FF.toInt(), 0xFF0B0D14.toInt()
) {
    override val bgColor = 0xFF0B0D14.toInt()
    override val badge = "ELRC"

    override fun compose(b: Beat, e: Env): Comp {
        val toks = TU.toks(b, true)
        val p = ReelLayout.paint(Faces.black, if (b.complex) 0f else -0.025f)
        val box = if (e.landscape) e.box(0.07f, 0.16f, 0.93f, 0.66f) else e.box(0.07f, 0.20f, 0.93f, 0.70f)
        val ratios = when ((b.variant + b.index) % 3) {
            0 -> floatArrayOf(1f, 0.86f, 0.96f, 0.8f)
            1 -> floatArrayOf(0.9f, 1f, 0.8f, 0.94f)
            else -> floatArrayOf(0.96f, 0.84f, 1f, 0.78f)
        }
        val main = ReelLayout.stack(p, toks, box, ratios, intArrayOf(Al.L), 4, e.m * 0.22f, 0.98f, 0.5f, !b.complex)
        val tr = TU.small(ReelLayout.paint(Faces.medium, 0f), b.tr, e.box(0.07f, 0.74f, 0.93f, 0.84f), e.m * 0.036f, Al.L)
        val nxt = TU.small(ReelLayout.paint(Faces.medium, 0f), b.nextText, e.box(0.07f, 0.87f, 0.93f, 0.93f), e.m * 0.028f, Al.L)
        return Comp(arrayOf(main, tr, nxt), KX.starts(toks), b.seed)
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env
        fx.noShadow()
        fx.vGradient(c, f.w, f.h, 0xFF141826.toInt(), bgColor)
        fx.glow(c, f.w * 0.85f, f.h * 0.10f, e.m * 0.95f, e.bright, 0.10f, add = true)
        fx.glow(c, f.w * 0.10f, f.h * 0.95f, e.m * 0.8f, e.bright, 0.07f, add = true)
        fx.vignette(c, f.w, f.h, 0.4f)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c
        val main = f.comp.b(0)
        val n = main.words.size
        val ao = KX.ao(f)
        val sp = if (f.beat.complex) 0f else -0.025f
        val acc = f.env.bright
        val rise = (1f - Ease.outCubic(f.seg(0f, 320f))) * f.h * 0.04f

        c.save()
        c.translate(0f, rise)
        for (i in 0 until n) {
            val w = main.words[i]
            val age = KX.age(f, i)
            val slot = max(140f, KX.slot(f, i, n))
            val prog = if (age <= 0f) 0f else Ease.clamp01(age / slot)
            // unsung part of the word
            fx.noShadow()
            fx.text(Faces.black, sp, KX.WHITE, 0.30f * ao)
            fx.word(c, w)
            if (prog > 0f) {
                val pad = w.size * 0.06f
                c.save()
                c.clipRect(w.x - pad, w.top - pad, w.x + w.w * prog + (if (prog >= 1f) pad else 0f), w.bottom + pad)
                fx.text(Faces.black, sp, acc, ao)
                fx.word(c, w)
                c.restore()
                // a soft light travels with the sweep on the word being sung
                if (prog < 1f) fx.glow(c, w.x + w.w * prog, (w.top + w.bottom) * 0.5f, w.size * 1.1f, acc, 0.20f * ao, add = true)
            }
        }
        c.restore()

        fx.noShadow()
        val tr = f.comp.b(1)
        if (!tr.isEmpty) {
            fx.text(Faces.medium, 0f, KX.WHITE, 0.82f * ao * Ease.seg(f.t, 160f, 520f))
            fx.block(c, tr)
        }
        val nxt = f.comp.b(2)
        if (!nxt.isEmpty) {
            fx.text(Faces.medium, 0f, KX.WHITE, 0.30f * ao * Ease.seg(f.t, 500f, 800f))
            fx.block(c, nxt)
        }
        // which timing is being used right now
        val label = if (f.hasWordTiming && !f.beat.estimated) "ELRC · WORD SYNC" else "LINE SYNC · ESTIMATED WORDS"
        TU.label(f, label, f.w * 0.07f, f.h * 0.115f, f.dp * 10f, acc, 0.75f * ao * Ease.seg(f.t, 0f, 300f))
    }
}
