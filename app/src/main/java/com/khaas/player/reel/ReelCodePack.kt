package com.khaas.player.reel

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import java.text.BreakIterator
import java.util.Locale
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Syntax-colour categories used by the VS Code-inspired lyric editor. */
object CodeSyn {
    const val KW_CTRL = 0
    const val KW_DECL = 1
    const val FN = 2
    const val VAR = 3
    const val TYPE = 4
    const val STR = 5
    const val CMT = 6
    const val PUNCT = 7
}

/** Editor decorations attached deterministically to lyric words. */
object CodeDeco {
    const val NONE = 0
    const val ERR = 1
    const val WARN = 2
    const val SEL = 3
}

/** One fragment in a generated code line. Lyric fragments retain their original ELRC word index. */
class CodePiece(
    val text: String,
    val syn: Int,
    val wordIndex: Int,
    val ownerWord: Int,
    val isPrefix: Boolean,
    val deco: Int
)

/** Pure Kotlin code formatting and deterministic editor-decoration helpers. */
object CodeMath {
    private val splitNonIdent = Regex("[^\\p{L}\\p{N}]+")

    /** Converts a track/artist label into a valid, bounded JS/TS identifier. */
    fun toIdent(raw: String, fallback: String, pascal: Boolean = false): String {
        val parts = raw.trim().split(splitNonIdent).filter { it.isNotEmpty() }
        if (parts.isEmpty()) return fallback
        val out = StringBuilder()
        for ((index, part) in parts.withIndex()) {
            val lower = part.lowercase(Locale.ROOT)
            val normalized = if (index == 0 && !pascal) lower else lower.replaceFirstChar {
                if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString()
            }
            val safe = if (index == 0 && normalized.firstOrNull()?.isDigit() == true) "_$normalized" else normalized
            out.append(safe)
            if (out.length >= 20) break
        }
        return out.toString().take(22).ifEmpty { fallback }
    }

    fun toFileSlug(title: String): String {
        val ascii = title.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
        return (if (ascii.isEmpty()) "track" else ascii.take(18)) + ".ts"
    }

    /** Escapes a title/artist for use inside a double-quoted code string. */
    fun escapeStr(raw: String, maxLen: Int = 34): String {
        val escaped = raw.trim().replace("\\", "\\\\").replace("\"", "'")
        if (maxLen <= 1) return "…".take(maxLen.coerceAtLeast(0))
        return if (escaped.length <= maxLen) escaped else escaped.take(maxLen - 1) + "…"
    }

    /** Stable pseudo-random error, warning, find-highlight or clean decoration for a word. */
    fun decoFor(seed: Int, wi: Int, totalWords: Int, isComplex: Boolean): Int {
        if (isComplex || totalWords <= 0) return CodeDeco.NONE
        val value = Rng.f(seed xor 0x51A7, wi * 13 + 5)
        return when {
            value < 0.17f -> CodeDeco.ERR
            value < 0.37f -> CodeDeco.WARN
            value < 0.54f -> CodeDeco.SEL
            else -> CodeDeco.NONE
        }
    }

    /**
     * Formats every lyric token exactly once and in its original order. Synthetic syntax is marked as a prefix/suffix;
     * the lyric token itself retains its ELRC index, so timing is never inferred from the generated code characters.
     */
    fun formatBeat(tokens: List<String>, lineIndex: Int, seed: Int, complex: Boolean): List<CodePiece> {
        if (tokens.isEmpty()) return emptyList()
        val result = ArrayList<CodePiece>(tokens.size * 3)
        val decorations = IntArray(tokens.size) { i -> decoFor(seed, i, tokens.size, complex) }
        fun syntax(value: String, category: Int, owner: Int, prefix: Boolean = true) {
            if (value.isNotEmpty()) result += CodePiece(value, category, -1, owner.coerceIn(0, tokens.lastIndex), prefix, CodeDeco.NONE)
        }
        fun word(index: Int, category: Int) {
            result += CodePiece(tokens[index], category, index, index, false, decorations[index])
        }

        val pattern = Math.floorMod(lineIndex + (seed ushr 3), 5)
        when (tokens.size) {
            1 -> when (pattern % 3) {
                0 -> { syntax("await ", CodeSyn.KW_CTRL, 0); word(0, CodeSyn.FN); syntax("();", CodeSyn.PUNCT, 0, false) }
                1 -> { syntax("return \"", CodeSyn.KW_CTRL, 0); word(0, CodeSyn.STR); syntax("\";", CodeSyn.STR, 0, false) }
                else -> { syntax("emit(\"", CodeSyn.FN, 0); word(0, CodeSyn.STR); syntax("\");", CodeSyn.PUNCT, 0, false) }
            }
            2 -> when (pattern % 3) {
                0 -> { word(0, CodeSyn.VAR); syntax(".", CodeSyn.PUNCT, 1); word(1, CodeSyn.FN); syntax("();", CodeSyn.PUNCT, 1, false) }
                1 -> { syntax("const ", CodeSyn.KW_DECL, 0); word(0, CodeSyn.VAR); syntax(" = \"", CodeSyn.PUNCT, 1); word(1, CodeSyn.STR); syntax("\";", CodeSyn.STR, 1, false) }
                else -> { syntax("if (", CodeSyn.KW_CTRL, 0); word(0, CodeSyn.VAR); syntax(") ", CodeSyn.PUNCT, 1); word(1, CodeSyn.FN); syntax("();", CodeSyn.PUNCT, 1, false) }
            }
            3 -> when (pattern % 3) {
                0 -> { word(0, CodeSyn.VAR); syntax(".", CodeSyn.PUNCT, 1); word(1, CodeSyn.FN); syntax("(", CodeSyn.PUNCT, 2); word(2, CodeSyn.VAR); syntax(");", CodeSyn.PUNCT, 2, false) }
                1 -> { syntax("const ", CodeSyn.KW_DECL, 0); word(0, CodeSyn.VAR); syntax(" = ", CodeSyn.PUNCT, 1); word(1, CodeSyn.FN); syntax("(\"", CodeSyn.PUNCT, 2); word(2, CodeSyn.STR); syntax("\");", CodeSyn.PUNCT, 2, false) }
                else -> { syntax("return ", CodeSyn.KW_CTRL, 0); word(0, CodeSyn.VAR); syntax(".", CodeSyn.PUNCT, 1); word(1, CodeSyn.FN); syntax("(", CodeSyn.PUNCT, 2); word(2, CodeSyn.VAR); syntax(");", CodeSyn.PUNCT, 2, false) }
            }
            else -> when (pattern) {
                0 -> {
                    word(0, CodeSyn.VAR); syntax(".", CodeSyn.PUNCT, 1); word(1, CodeSyn.FN); syntax("(", CodeSyn.PUNCT, 2)
                    for (i in 2 until tokens.size) {
                        if (i > 2) syntax(", ", CodeSyn.PUNCT, i)
                        word(i, if (i == tokens.lastIndex) CodeSyn.STR else CodeSyn.VAR)
                    }
                    syntax(");", CodeSyn.PUNCT, tokens.lastIndex, false)
                }
                1 -> {
                    syntax("const ", CodeSyn.KW_DECL, 0); word(0, CodeSyn.VAR); syntax(" = await ", CodeSyn.KW_CTRL, 1); word(1, CodeSyn.FN); syntax("(", CodeSyn.PUNCT, 2)
                    for (i in 2 until tokens.size) { if (i > 2) syntax(", ", CodeSyn.PUNCT, i); word(i, if (i == tokens.lastIndex) CodeSyn.TYPE else CodeSyn.VAR) }
                    syntax(");", CodeSyn.PUNCT, tokens.lastIndex, false)
                }
                2 -> {
                    syntax("if (", CodeSyn.KW_CTRL, 0); word(0, CodeSyn.VAR); syntax(" && ", CodeSyn.PUNCT, 1); word(1, CodeSyn.VAR); syntax(") return ", CodeSyn.KW_CTRL, 2); word(2, CodeSyn.FN); syntax("(\"", CodeSyn.PUNCT, 3)
                    for (i in 3 until tokens.size) { if (i > 3) syntax(" ", CodeSyn.STR, i); word(i, CodeSyn.STR) }
                    syntax("\");", CodeSyn.PUNCT, tokens.lastIndex, false)
                }
                3 -> {
                    word(0, CodeSyn.TYPE); syntax(".", CodeSyn.PUNCT, 1); word(1, CodeSyn.FN); syntax("(\"", CodeSyn.PUNCT, 2); word(2, CodeSyn.STR); syntax("\", [", CodeSyn.PUNCT, 3)
                    for (i in 3 until tokens.size) { if (i > 3) syntax(", ", CodeSyn.PUNCT, i); word(i, CodeSyn.VAR) }
                    syntax("]);", CodeSyn.PUNCT, tokens.lastIndex, false)
                }
                else -> {
                    syntax("on(", CodeSyn.FN, 0); word(0, CodeSyn.VAR); syntax(", (", CodeSyn.PUNCT, 1); word(1, CodeSyn.VAR); syntax(") => ", CodeSyn.PUNCT, 2); word(2, CodeSyn.FN); syntax("(", CodeSyn.PUNCT, 3)
                    for (i in 3 until tokens.size) { if (i > 3) syntax(", ", CodeSyn.PUNCT, i); word(i, CodeSyn.VAR) }
                    syntax("));", CodeSyn.PUNCT, tokens.lastIndex, false)
                }
            }
        }
        return result
    }
}

/** VS Code-like code editor with real ELRC word timing, moving focus, editor decorations and an integrated terminal. */
class CodeLyricsTemplate : ReelTemplate(
    "CODE", "VS Code", "Lyrics typed as code with editor focus, squiggles and terminal",
    0xFF007ACC.toInt(), 0xFF1E1E1E.toInt()
) {
    override val bgColor = 0xFF1E1E1E.toInt()
    override val badge = "ELRC"
    override val usesLevel = true
    override val usesLastLine = true

    private val bgEditor = 0xFF1E1E1E.toInt()
    private val bgChrome = 0xFF252526.toInt()
    private val bgTabInactive = 0xFF2D2D2D.toInt()
    private val bgTerm = 0xFF161618.toInt()
    private val bgLineHi = 0xFF2A2D2E.toInt()
    private val colStatus = 0xFF007ACC.toInt()
    private val colGutter = 0xFF6E7681.toInt()
    private val colGutterActive = 0xFFC6C6C6.toInt()
    private val colBorder = 0xFF333337.toInt()
    private val colErr = 0xFFF14C4C.toInt()
    private val colWarn = 0xFFCCA700.toInt()
    private val colSelBg = 0xFF264F78.toInt()
    private val colFindBg = 0xFF665C00.toInt()
    private val colInk = 0xFFD4D4D4.toInt()

    private class CodeAtom(
        val text: String, val syn: Int, val wordIndex: Int, val ownerWord: Int,
        val isPrefix: Boolean, val deco: Int, val complex: Boolean,
        val x: Float, val y: Float, val w: Float, val top: Float, val bottom: Float,
        val size: Float, val row: Int, val bounds: IntArray, val cuts: FloatArray
    )

    private class CodeBlock(
        val atoms: Array<CodeAtom>, val rows: Int, val lineH: Float, val width: Float,
        val height: Float, val errCount: Int, val warnCount: Int
    ) {
        val isEmpty: Boolean get() = atoms.isEmpty()
        companion object { val EMPTY = CodeBlock(emptyArray(), 0, 0f, 0f, 0f, 0, 0) }
    }

    private class CodeComp(
        val cur: CodeBlock, val prev1: CodeBlock, val prev2: CodeBlock,
        val closeBrace: CodeBlock, val termMain: Block, val termTr: Block
    )

    private class HeaderCache(
        val key: String, val fileSlug: String, val artistDisplay: String, val songIdent: String,
        val block: CodeBlock, val functionStartRow: Int
    )

    private var headerCache: HeaderCache? = null

    private fun synColor(syn: Int, accent: Int): Int = when (syn) {
        CodeSyn.KW_CTRL -> 0xFFC586C0.toInt()
        CodeSyn.KW_DECL -> 0xFF569CD6.toInt()
        CodeSyn.FN -> 0xFFDCDCAA.toInt()
        CodeSyn.VAR -> 0xFF9CDCFE.toInt()
        CodeSyn.TYPE -> 0xFF4EC9B0.toInt()
        CodeSyn.STR -> 0xFFCE9178.toInt()
        CodeSyn.CMT -> 0xFF6A9955.toInt()
        else -> Col.mix(colInk, accent, 0.08f)
    }

    private fun faceFor(syn: Int): Typeface = when (syn) {
        CodeSyn.KW_CTRL, CodeSyn.CMT -> Faces.monoItalic
        CodeSyn.FN, CodeSyn.KW_DECL -> Faces.mono
        else -> Faces.monoMedium
    }

    private fun editorRect(e: Env, out: RectF) {
        val top = max(34f * e.dp, e.h * 0.052f) + 52f * e.dp
        val bottom = if (e.landscape) e.h * 0.68f else e.h * 0.695f
        out.set(0f, top, e.w, max(top + 40f * e.dp, bottom))
    }

    private fun clusterBounds(text: String): IntArray {
        if (text.isEmpty()) return intArrayOf(0)
        val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
        iterator.setText(text)
        val result = ArrayList<Int>(text.length + 1)
        result += 0
        var boundary = iterator.next()
        while (boundary != BreakIterator.DONE) { result += boundary; boundary = iterator.next() }
        if (result.last() != text.length) result += text.length
        return result.toIntArray()
    }

    /** Break a very long unspaced non-complex token at grapheme boundaries instead of drawing it off-screen. */
    private fun splitOverwide(pieces: List<CodePiece>, maxW: Float, size: Float): List<CodePiece> {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val result = ArrayList<CodePiece>(pieces.size)
        for (piece in pieces) {
            paint.typeface = faceFor(piece.syn)
            paint.textSize = size
            if (paint.measureText(piece.text) <= maxW || piece.text.length < 2 || ReelText.isComplex(piece.text)) {
                result += piece
                continue
            }
            val bounds = clusterBounds(piece.text)
            val chunk = StringBuilder()
            for (i in 0 until bounds.lastIndex) {
                val cluster = piece.text.substring(bounds[i], bounds[i + 1])
                val candidate = chunk.toString() + cluster
                if (chunk.isNotEmpty() && paint.measureText(candidate) > maxW) {
                    result += CodePiece(chunk.toString(), piece.syn, piece.wordIndex, piece.ownerWord, piece.isPrefix, piece.deco)
                    chunk.setLength(0)
                }
                chunk.append(cluster)
            }
            if (chunk.isNotEmpty()) result += CodePiece(chunk.toString(), piece.syn, piece.wordIndex, piece.ownerWord, piece.isPrefix, piece.deco)
        }
        return result
    }

    private fun layoutPieces(
        pieces: List<CodePiece>, codeLeft: Float, maxW: Float, maxH: Float, baseSize: Float, indentPx: Float
    ): CodeBlock {
        if (pieces.isEmpty() || maxW < 20f || maxH < 12f) return CodeBlock.EMPTY
        var size = baseSize.coerceAtLeast(8f)
        val usableWidth = (maxW - indentPx * 1.5f).coerceAtLeast(20f)
        var expanded = splitOverwide(pieces, usableWidth, size)

        // Complex-script words are intentionally never split; reduce the line's font uniformly if one needs more room.
        run {
            val measure = Paint(Paint.ANTI_ALIAS_FLAG)
            var widestComplex = 0f
            for (piece in expanded) if (ReelText.isComplex(piece.text)) {
                measure.typeface = faceFor(piece.syn); measure.textSize = size
                widestComplex = max(widestComplex, measure.measureText(piece.text))
            }
            if (widestComplex > usableWidth) size = max(8f, size * (usableWidth / widestComplex) * 0.96f)
        }
        expanded = splitOverwide(pieces, usableWidth, size)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (attempt in 0 until 5) {
            paint.typeface = Faces.monoMedium
            paint.textSize = size
            val metrics = paint.fontMetrics
            val lineH = max(size * 1.42f, metrics.descent - metrics.ascent + size * 0.22f)
            val baselineOffset = (lineH - (metrics.descent - metrics.ascent)) * 0.5f - metrics.ascent
            val atoms = ArrayList<CodeAtom>(expanded.size)
            var x = codeLeft + indentPx
            var row = 0
            var maxRight = x
            var errors = 0
            var warnings = 0
            val rightEdge = codeLeft + maxW

            for (piece in expanded) {
                paint.typeface = faceFor(piece.syn)
                paint.textSize = size
                val width = paint.measureText(piece.text)
                val rowIndent = if (row == 0) indentPx else indentPx * 1.45f
                if (x > codeLeft + rowIndent + 0.5f && x + width > rightEdge) {
                    row++
                    x = codeLeft + indentPx * 1.45f
                }
                val baseline = row * lineH + baselineOffset
                val complex = piece.wordIndex >= 0 && ReelText.isComplex(piece.text)
                val bounds = if (complex) intArrayOf(0, piece.text.length) else clusterBounds(piece.text)
                val cuts = FloatArray(bounds.size)
                for (k in 1 until bounds.size) {
                    cuts[k] = if (k == bounds.lastIndex) width else paint.measureText(piece.text, 0, bounds[k])
                }
                if (piece.deco == CodeDeco.ERR) errors++ else if (piece.deco == CodeDeco.WARN) warnings++
                atoms += CodeAtom(
                    piece.text, piece.syn, piece.wordIndex, piece.ownerWord, piece.isPrefix, piece.deco, complex,
                    x, baseline, width, baseline + metrics.ascent, baseline + metrics.descent,
                    size, row, bounds, cuts
                )
                x += width
                maxRight = max(maxRight, x)
            }
            val rows = row + 1
            val height = rows * lineH
            if (height <= maxH || attempt == 4 || size <= 8.5f) {
                return CodeBlock(atoms.toTypedArray(), rows, lineH, max(1f, maxRight - codeLeft), height, errors, warnings)
            }
            size = max(8f, size * (maxH / height).coerceIn(0.72f, 0.94f))
            expanded = splitOverwide(pieces, usableWidth, size)
        }
        return CodeBlock.EMPTY
    }

    private fun oneLine(text: String, syn: Int, codeLeft: Float, size: Float): CodeBlock =
        layoutPieces(listOf(CodePiece(text, syn, -1, 0, false, CodeDeco.NONE)), codeLeft, 100_000f, 10_000f, size, 0f)

    override fun compose(b: Beat, e: Env): Comp {
        val editor = RectF()
        editorRect(e, editor)
        val gutterWidth = 32f * e.dp
        val codeLeft = gutterWidth + 10f * e.dp
        val maxWidth = (editor.width() - codeLeft - 14f * e.dp).coerceAtLeast(60f)
        val editorHeight = editor.height().coerceAtLeast(80f)
        val baseSize = (e.m * (if (e.landscape) 0.044f else 0.046f)).coerceIn(13f * e.dp, 21f * e.dp)
        val indent = 14f * e.dp

        val currentTokens = b.tokens.map { it.text }
        val current = layoutPieces(CodeMath.formatBeat(currentTokens, b.index, b.seed, b.complex), codeLeft, maxWidth, editorHeight * 0.46f, baseSize, indent)

        fun previousBlock(text: String?, index: Int, heightFraction: Float, scale: Float): CodeBlock {
            if (text.isNullOrBlank() || index < 0) return CodeBlock.EMPTY
            val complex = ReelText.isComplex(text)
            val tokens = ReelText.tokens(text).map { it.text }
            val seed = text.hashCode() xor (index * 0x2F0B4A27)
            return layoutPieces(CodeMath.formatBeat(tokens, index, seed, complex), codeLeft, maxWidth, editorHeight * heightFraction, baseSize * scale, indent)
        }
        val previous1 = previousBlock(b.before.lastOrNull(), b.index - 1, 0.36f, 0.94f)
        val previous2 = previousBlock(b.before.getOrNull(b.before.lastIndex - 1), b.index - 2, 0.30f, 0.92f)
        val finalLine = b.index >= b.total - 1
        val closingBrace = if (finalLine) oneLine("}", CodeSyn.PUNCT, codeLeft, baseSize) else CodeBlock.EMPTY

        val statusTop = min(e.h - 22f * e.dp, e.h * 0.962f)
        val terminalTop = editor.bottom
        val terminalBox = RectF(
            16f * e.dp, terminalTop + 50f * e.dp,
            e.w - 16f * e.dp, max(terminalTop + 62f * e.dp, statusTop - 42f * e.dp)
        )
        val terminalMain = ReelLayout.fit(
            ReelLayout.paint(Faces.monoMedium, 0f), b.tokens, terminalBox,
            (e.m * 0.036f).coerceIn(10f * e.dp, 15f * e.dp), Al.L, 0.2f, 1.22f,
            balanced = false, split = false
        )
        val translationBox = RectF(
            16f * e.dp,
            if (terminalMain.isEmpty) terminalBox.top else terminalMain.bottom + 4f * e.dp,
            e.w - 16f * e.dp,
            max(terminalBox.top, statusTop - 4f * e.dp)
        )
        val translation = TU.small(ReelLayout.paint(Faces.monoItalic, 0f), b.tr, translationBox, 10f * e.dp, Al.L)

        val privateData = CodeComp(current, previous1, previous2, closingBrace, terminalMain, translation)
        val atomCount = current.atoms.size + previous1.atoms.size + previous2.atoms.size
        return Comp(arrayOf(terminalMain, translation), KX.starts(b.tokens), b.seed, emptyArray(), 10_000 + atomCount * 112)
            .also { it.extra = privateData }
    }

    private fun headerFor(f: Frame): HeaderCache {
        val e = f.env
        val key = "${f.title}|${f.artist}|${e.w.toInt()}x${e.h.toInt()}|${e.dp}"
        headerCache?.let { if (it.key == key) return it }

        val editor = RectF()
        editorRect(e, editor)
        val codeLeft = 42f * e.dp
        val maxWidth = (editor.width() - codeLeft - 14f * e.dp).coerceAtLeast(60f)
        val fontSize = (e.m * (if (e.landscape) 0.044f else 0.046f)).coerceIn(13f * e.dp, 21f * e.dp) * 0.92f
        val artistRaw = f.artist.ifBlank { "artist" }
        val titleRaw = f.title.ifBlank { "song" }
        val artistIdent = CodeMath.toIdent(artistRaw, "Artist", pascal = true)
        val songIdent = CodeMath.toIdent(titleRaw, "playTrack")
        val fileSlug = CodeMath.toFileSlug(titleRaw)
        val artistString = CodeMath.escapeStr(artistRaw, 22)

        val importPieces = listOf(
            CodePiece("import ", CodeSyn.KW_CTRL, -1, 0, true, CodeDeco.NONE),
            CodePiece("{ ", CodeSyn.PUNCT, -1, 0, true, CodeDeco.NONE),
            CodePiece(artistIdent, CodeSyn.TYPE, -1, 0, true, CodeDeco.NONE),
            CodePiece(" } from ", CodeSyn.KW_CTRL, -1, 0, true, CodeDeco.NONE),
            CodePiece("\"$artistString\";", CodeSyn.STR, -1, 0, true, CodeDeco.NONE)
        )
        val functionPieces = listOf(
            CodePiece("export ", CodeSyn.KW_CTRL, -1, 0, true, CodeDeco.NONE),
            CodePiece("async ", CodeSyn.KW_DECL, -1, 0, true, CodeDeco.NONE),
            CodePiece("function ", CodeSyn.KW_DECL, -1, 0, true, CodeDeco.NONE),
            CodePiece(songIdent, CodeSyn.FN, -1, 0, true, CodeDeco.NONE),
            CodePiece("() {", CodeSyn.PUNCT, -1, 0, true, CodeDeco.NONE)
        )
        val importBlock = layoutPieces(importPieces, codeLeft, maxWidth, editor.height() * 0.28f, fontSize, 0f)
        val functionBlock = layoutPieces(functionPieces, codeLeft, maxWidth, editor.height() * 0.28f, fontSize, 0f)
        val merged = ArrayList<CodeAtom>(importBlock.atoms.size + functionBlock.atoms.size)
        merged.addAll(importBlock.atoms)
        for (atom in functionBlock.atoms) {
            merged += CodeAtom(
                atom.text, atom.syn, atom.wordIndex, atom.ownerWord, atom.isPrefix, atom.deco, atom.complex,
                atom.x, atom.y + importBlock.height, atom.w, atom.top + importBlock.height,
                atom.bottom + importBlock.height, atom.size, atom.row + importBlock.rows, atom.bounds, atom.cuts
            )
        }
        val header = CodeBlock(
            merged.toTypedArray(), importBlock.rows + functionBlock.rows,
            max(importBlock.lineH, functionBlock.lineH), max(importBlock.width, functionBlock.width),
            importBlock.height + functionBlock.height, 0, 0
        )
        return HeaderCache(key, fileSlug, artistIdent, songIdent, header, importBlock.rows).also { headerCache = it }
    }

    override fun background(f: Frame) {
        val fx = f.fx
        val c = f.c
        val dp = f.dp
        fx.noShadow()
        fx.fill(c, bgEditor)
        val editor = RectF()
        editorRect(f.env, editor)
        val titleTop = max(34f * dp, f.h * 0.052f)
        fx.rect(c, 0f, 0f, f.w, editor.top, bgChrome, 1f)
        fx.glow(c, f.w * 0.72f, editor.centerY(), f.env.m * 0.75f, f.env.bright, 0.045f + 0.025f * f.level, add = true)
        val statusTop = min(f.h - 22f * dp, f.h * 0.962f)
        fx.rect(c, 0f, editor.bottom, f.w, statusTop, bgTerm, 1f)
        fx.line(c, 0f, editor.bottom, f.w, editor.bottom, dp, colBorder, 1f)
        fx.rect(c, 0f, statusTop, f.w, f.h, colStatus, 1f)
        if (!f.lite) fx.vignette(c, f.w, f.h, 0.22f)
        fx.line(c, 0f, editor.top, f.w, editor.top, dp, colBorder, 1f)
        fx.dot(c, 16f * dp, titleTop - 10f * dp, 3.5f * dp, 0xFFFF5F56.toInt(), 0.85f)
        fx.dot(c, 28f * dp, titleTop - 10f * dp, 3.5f * dp, 0xFFFFBD2E.toInt(), 0.85f)
        fx.dot(c, 40f * dp, titleTop - 10f * dp, 3.5f * dp, 0xFF27C93F.toInt(), 0.85f)
        TU2.labelFit(f, "KHAAS — VISUAL STUDIO CODE", f.w * 0.5f, titleTop - 6.5f * dp, 8.5f * dp, colInk, 0.55f, Faces.monoMedium, 0.04f, Paint.Align.CENTER, f.w * 0.66f)
    }

    override fun foreground(f: Frame) {
        val data = f.comp.extra as? CodeComp ?: return
        renderIde(f, f.beat, data, settled = false)
    }

    override fun idle(f: Frame) {
        val lastBeat = f.lastBeat
        val lastData = f.lastComp.extra as? CodeComp
        if (lastBeat !== Frame.DUMMY && lastData != null) renderIde(f, lastBeat, lastData, settled = true)
        else renderIntroIdle(f)
    }

    private fun renderIntroIdle(f: Frame) {
        val fx = f.fx
        val c = f.c
        val dp = f.dp
        val header = headerFor(f)
        val editor = RectF()
        editorRect(f.env, editor)
        drawEditorChrome(f, header, 0, 0, false)
        c.save()
        c.clipRect(editor.left, editor.top, editor.right, editor.bottom)
        val anchor = editor.top + editor.height() * 0.45f
        val rotation = if (f.calm || f.lite) 0f else sin(f.clock * 0.7f) * 0.45f
        fx.camera(c, f.w, f.h, if (f.calm) 1f else 1.035f, 0f, anchor - f.h * 0.5f, rotation)
        c.translate(0f, f.h * 0.5f - header.block.height * 0.5f)
        drawHeaderGutter(f, 0f, header, 1f)
        val total = max(1, header.block.atoms.size)
        val shown = (Ease.clamp01(f.songMs / 1800f) * total).toInt().coerceIn(1, total)
        for (i in 0 until shown) drawAtomFull(f, header.block.atoms[i], 0f, 1f)
        val last = header.block.atoms.getOrNull(shown - 1)
        if (last != null && floor(f.clock * 2.4f).toInt() % 2 == 0) {
            fx.rect(c, last.x + last.w + 2f * dp, last.top, last.x + last.w + 4f * dp, last.bottom, f.env.bright, 0.95f)
        }
        c.restore()
        drawTerminalAndStatus(f, header, null, null, 0, 0, 1, 1, false, true, "Waiting for vocals in ${header.songIdent}()...")
    }

    private fun renderIde(f: Frame, beat: Beat, data: CodeComp, settled: Boolean) {
        val fx = f.fx
        val c = f.c
        val dp = f.dp
        val env = f.env
        val header = headerFor(f)
        val editor = RectF()
        editorRect(env, editor)
        val gutterWidth = 32f * dp
        val rowGap = 6f * dp
        val alpha = if (settled) 1f else KX.ao(f)
        val current = data.cur
        val previous1 = data.prev1
        val previous2 = data.prev2
        val finalLine = beat.index >= beat.total - 1

        // Each lyric becomes one logical code statement; visual wraps keep the same gutter number.
        val currentStart = 3 + beat.index // two header statements + one line per lyric beat
        val previous1Start = currentStart - 1
        val previous2Start = currentStart - 2
        val previous1Top = if (!previous1.isEmpty) -(previous1.height + rowGap) else 0f
        val previous2Top = if (!previous2.isEmpty) previous1Top - previous2.height - rowGap else previous1Top
        val headerTop = if (beat.index <= 2) -(header.block.height + rowGap) else previous2Top - header.block.height - rowGap
        val closeTop = current.height + rowGap
        val errorCount = current.errCount + previous1.errCount
        val warningCount = current.warnCount + previous1.warnCount
        drawEditorChrome(f, header, errorCount, warningCount, finalLine)

        val wordCount = max(1, beat.tokens.size)
        val activeWord = if (settled) wordCount - 1 else KX.active(f, wordCount)
        val scroll = if (settled) 1f else Ease.outCubic(f.seg(0f, 380f))
        val currentCenter = current.height * 0.5f
        val previousCenter = if (!previous1.isEmpty) previous1Top + previous1.height * 0.5f else headerTop + header.block.height * 0.5f
        val cameraTargetY = Ease.lerp(previousCenter, currentCenter, scroll)

        var cursorX = current.atoms.firstOrNull()?.x ?: (gutterWidth + 14f * dp)
        var cursorTop = current.atoms.firstOrNull()?.top ?: 0f
        var cursorBottom = current.atoms.firstOrNull()?.bottom ?: 16f * dp
        var cursorColumn = 1
        var activeCenterX = (editor.left + editor.right) * 0.5f
        for (atom in current.atoms) {
            val reveal = if (settled) 1f else atomReveal(f, atom, wordCount)
            if (reveal > 0f) {
                cursorX = atom.x + revealedWidth(atom, reveal)
                cursorTop = atom.top
                cursorBottom = atom.bottom
                cursorColumn += max(1, (atom.text.length * reveal).toInt())
                if (atom.wordIndex == activeWord) activeCenterX = atom.x + atom.w * 0.5f
            }
        }

        val viewportCenterX = (editor.left + editor.right) * 0.5f
        val anchorY = editor.top + editor.height() * 0.57f
        val activeAge = if (!settled && activeWord >= 0) KX.age(f, activeWord) else 9999f
        val impact = if (settled || f.calm) 0f else max(
            Ease.hit(f.t, 220f) * 0.65f,
            if (activeWord >= 0) Ease.hit(activeAge, 165f) * 0.55f else 0f
        )
        val zoomBase = if (f.calm) 1f else 1.075f
        val zoomPulse = if (f.calm) 0f else 0.022f * impact + 0.012f * f.level - 0.025f * Ease.inOutCubic(f.out)
        val safeZoom = ((editor.width() * 0.96f) / max(1f, gutterWidth + current.width + 24f * dp)).coerceIn(1f, 1.18f)
        val zoom = (zoomBase + zoomPulse).coerceIn(1f, safeZoom)
        val panLimit = max(0f, editor.width() * 0.5f * (zoom - 1f) + 12f * dp)
        val panX = if (f.calm || settled) 0f else ((viewportCenterX - activeCenterX) * 0.12f).coerceIn(-panLimit, panLimit)
        val rotation = if (f.calm || settled) 0f else (-0.45f + 0.32f * sin(f.clock * 0.85f + beat.index * 0.6f) + impact * KX.sgn(beat.seed, max(0, activeWord)) * 0.5f)
        val shakeScale = if (f.calm) 0f else impact * (0.5f + 0.5f * beat.energy) * (if (f.lite) 0.35f else 1f) * 3f * dp
        val step = floor(f.clock * 32f).toInt()
        val shakeX = Rng.s(beat.seed + 19, step) * shakeScale
        val shakeY = Rng.s(beat.seed + 53, step) * shakeScale * 0.7f

        c.save()
        c.clipRect(editor.left, editor.top, editor.right, editor.bottom)
        c.translate(viewportCenterX + panX + shakeX, anchorY + shakeY)
        if (rotation != 0f) c.rotate(rotation)
        c.scale(zoom, zoom)
        c.translate(-viewportCenterX, -cameraTargetY)

        fx.rect(c, -f.w * 0.3f, -2f * dp, f.w * 1.3f, current.height + 2f * dp, bgLineHi, 0.74f * alpha)
        fx.line(c, gutterWidth + 10f * dp, headerTop, gutterWidth + 10f * dp, closeTop + current.lineH, dp * 0.9f, colBorder, 0.75f * alpha)

        if (beat.index <= 2) {
            drawHeaderGutter(f, headerTop, header, 0.54f * alpha)
            for (atom in header.block.atoms) drawAtomFull(f, atom, headerTop, 0.62f * alpha)
        }
        if (!previous2.isEmpty) {
            drawGutter(f, previous2Top, previous2.rows, previous2.lineH, previous2Start, -1, -1, 0.36f * alpha)
            for (atom in previous2.atoms) drawAtomFull(f, atom, previous2Top, 0.40f * alpha)
        }
        if (!previous1.isEmpty) {
            drawGutter(f, previous1Top, previous1.rows, previous1.lineH, previous1Start, -1, -1, 0.58f * alpha)
            for (atom in previous1.atoms) {
                drawAtomFull(f, atom, previous1Top, 0.66f * alpha)
                drawDecoration(f, atom, previous1Top, 1f, 0.60f * alpha, false)
            }
        }

        drawGutter(f, 0f, current.rows, current.lineH, currentStart, currentStart, currentStart, alpha)
        for (atom in current.atoms) {
            val reveal = if (settled) 1f else atomReveal(f, atom, wordCount)
            if (reveal <= 0.001f) continue
            val isActive = !settled && atom.wordIndex >= 0 && atom.wordIndex == activeWord
            drawDecoration(f, atom, 0f, reveal, alpha, isActive)
            drawAtomPartial(f, atom, 0f, reveal, alpha, isActive)
        }
        if (finalLine && !data.closeBrace.isEmpty) {
            val braceAlpha = if (settled) 0.92f else Ease.seg(f.t, f.dur * 0.55f, f.dur * 0.88f)
            if (braceAlpha > 0.01f) {
                val closeLine = currentStart + 1
                drawGutter(f, closeTop, 1, current.lineH, closeLine, -1, -1, 0.72f * braceAlpha * alpha)
                for (atom in data.closeBrace.atoms) drawAtomFull(f, atom, closeTop, braceAlpha * alpha)
            }
        }

        val blink = settled && floor(f.clock * 2.2f).toInt() % 2 == 0 || !settled
        if (blink) {
            if (!f.lite) fx.glow(c, cursorX + dp, (cursorTop + cursorBottom) * 0.5f, 10f * dp, env.bright, 0.30f * alpha, add = true)
            fx.rect(c, cursorX, cursorTop, cursorX + 2f * dp, cursorBottom, 0xFFAEAFAD.toInt(), 0.96f * alpha)
        }
        c.restore()

        drawTerminalAndStatus(
            f, header, beat, data, errorCount, warningCount, currentStart, cursorColumn,
            finalLine, settled, null
        )
    }

    private fun atomReveal(f: Frame, atom: CodeAtom, wordCount: Int): Float {
        val age = KX.age(f, atom.ownerWord)
        if (age < 0f) return 0f
        val slot = max(120f, KX.slot(f, atom.ownerWord, wordCount))
        return if (atom.wordIndex < 0) {
            if (atom.isPrefix) Ease.clamp01(age / min(85f, slot * 0.25f))
            else Ease.clamp01((age - slot * 0.65f) / max(70f, slot * 0.25f))
        } else {
            val lead = if (atom.wordIndex == 0) 30f else 20f
            val duration = max(110f, min(slot * 0.78f, 380f))
            Ease.clamp01((age - lead) / duration)
        }
    }

    private fun revealedWidth(atom: CodeAtom, reveal: Float): Float {
        if (reveal >= 1f) return atom.w
        if (atom.complex || atom.bounds.size <= 2) return atom.w * reveal
        val count = ((atom.bounds.size - 1) * reveal).toInt().coerceIn(0, atom.bounds.size - 1)
        return atom.cuts[count]
    }

    private fun drawAtomFull(f: Frame, atom: CodeAtom, yOffset: Float, alpha: Float) {
        if (alpha <= 0.003f) return
        f.fx.noShadow()
        f.fx.text(faceFor(atom.syn), 0f, synColor(atom.syn, f.env.bright), alpha)
        f.fx.textPaint.textSize = atom.size
        f.c.drawText(atom.text, atom.x, atom.y + yOffset, f.fx.textPaint)
    }

    private fun drawAtomPartial(f: Frame, atom: CodeAtom, yOffset: Float, reveal: Float, alpha: Float, active: Boolean) {
        if (reveal <= 0.003f || alpha <= 0.003f) return
        val fx = f.fx
        val color = if (active) Col.mix(synColor(atom.syn, f.env.bright), 0xFFFFFFFF.toInt(), 0.30f) else synColor(atom.syn, f.env.bright)
        if (active && !f.lite) fx.shadow(atom.size * 0.22f, Col.withAlpha(f.env.bright, 0.48f)) else fx.noShadow()
        fx.text(faceFor(atom.syn), 0f, color, alpha)
        fx.textPaint.textSize = atom.size
        if (reveal >= 1f) {
            f.c.drawText(atom.text, atom.x, atom.y + yOffset, fx.textPaint)
        } else if (atom.complex || atom.bounds.size <= 2) {
            val pad = atom.size * 0.08f
            f.c.save()
            f.c.clipRect(atom.x - pad, atom.top + yOffset - pad, atom.x + atom.w * reveal, atom.bottom + yOffset + pad)
            f.c.drawText(atom.text, atom.x, atom.y + yOffset, fx.textPaint)
            f.c.restore()
        } else {
            val count = ((atom.bounds.size - 1) * reveal).toInt().coerceIn(0, atom.bounds.size - 1)
            if (count > 0) f.c.drawText(atom.text, 0, atom.bounds[count], atom.x, atom.y + yOffset, fx.textPaint)
        }
        fx.noShadow()
    }

    private fun drawDecoration(f: Frame, atom: CodeAtom, yOffset: Float, reveal: Float, alpha: Float, active: Boolean) {
        val fx = f.fx
        val c = f.c
        val dp = f.dp
        val width = revealedWidth(atom, reveal)
        if (width <= 2f * dp) return
        val pad = 2.5f * dp
        val left = atom.x - pad
        val right = atom.x + width + pad
        val top = atom.top + yOffset
        val bottom = atom.bottom + yOffset

        if (active) {
            fx.rrect(c, left, top, right, bottom, 3f * dp, colSelBg, 0.58f * alpha)
            fx.line(c, left, bottom, right, bottom, 1.2f * dp, f.env.bright, 0.78f * alpha)
        } else if (atom.deco == CodeDeco.SEL && reveal >= 0.85f) {
            // Yellow VS Code-style find/selection highlight, distinct from the active karaoke selection.
            fx.rrect(c, left, top, right, bottom, 2.5f * dp, colFindBg, 0.72f * alpha)
            fx.path.reset()
            fx.path.addRect(left, top, right, bottom, Path.Direction.CW)
            fx.strokePath(c, 0xFFE5C454.toInt(), 0.58f * alpha, 0.9f * dp)
        }

        if ((atom.deco == CodeDeco.ERR || atom.deco == CodeDeco.WARN) && reveal >= 0.40f) {
            val color = if (atom.deco == CodeDeco.ERR) colErr else colWarn
            val y = bottom - 1f * dp
            val step = 3.8f * dp
            val amplitude = 1.35f * dp
            fx.path.reset()
            var x = atom.x
            var up = true
            fx.path.moveTo(x, y)
            while (x < atom.x + width - 0.5f * dp) {
                val nextX = min(atom.x + width, x + step)
                fx.path.lineTo(nextX, y + if (up) -amplitude else amplitude)
                x = nextX
                up = !up
            }
            fx.strokePath(c, color, 0.96f * alpha, 1.2f * dp)
        }
    }

    private fun drawGutter(
        f: Frame, topY: Float, rows: Int, lineHeight: Float, firstLine: Int,
        activeStart: Int, activeEnd: Int, alpha: Float
    ) {
        // A lyric statement may wrap visually; VS Code keeps one line number for all wrapped rows.
        if (rows <= 0 || alpha <= 0.003f) return
        val color = if (firstLine in activeStart..activeEnd) colGutterActive else colGutter
        TU.label(f, firstLine.toString(), 24f * f.dp, topY + lineHeight * 0.68f, 10f * f.dp, color, alpha, Faces.monoMedium, 0f, Paint.Align.RIGHT)
    }

    private fun drawHeaderGutter(f: Frame, topY: Float, header: HeaderCache, alpha: Float) {
        if (header.block.rows <= 0 || alpha <= 0.003f) return
        val x = 24f * f.dp
        val size = 10f * f.dp
        val lineHeight = header.block.lineH
        TU.label(f, "1", x, topY + lineHeight * 0.68f, size, colGutter, alpha, Faces.monoMedium, 0f, Paint.Align.RIGHT)
        val functionRow = header.functionStartRow.coerceIn(0, header.block.rows - 1)
        TU.label(f, "2", x, topY + functionRow * lineHeight + lineHeight * 0.68f, size, colGutter, alpha, Faces.monoMedium, 0f, Paint.Align.RIGHT)
    }

    private fun drawEditorChrome(f: Frame, header: HeaderCache, errors: Int, warnings: Int, finalLine: Boolean) {
        val fx = f.fx
        val c = f.c
        val dp = f.dp
        val titleTop = max(34f * dp, f.h * 0.052f)
        val tabHeight = 28f * dp
        val firstTabWidth = min(f.w * 0.52f, 195f * dp)
        fx.rect(c, 0f, titleTop, firstTabWidth, titleTop + tabHeight, bgEditor, 1f)
        fx.rect(c, 0f, titleTop, firstTabWidth, titleTop + 1.8f * dp, f.env.bright, 0.95f)
        TU.label(f, "TS", 12f * dp, titleTop + 18.5f * dp, 9.5f * dp, 0xFF3178C6.toInt(), 1f, Faces.mono, 0f)
        val diagnosticColor = when { errors > 0 -> 0xFFFF8A8A.toInt(); warnings > 0 -> colWarn; else -> colInk }
        TU2.labelFit(f, header.fileSlug, 32f * dp, titleTop + 18.5f * dp, 10.5f * dp, diagnosticColor, 0.95f, Faces.monoMedium, 0f, Paint.Align.LEFT, firstTabWidth - 56f * dp)
        when {
            errors > 0 -> TU.label(f, errors.toString(), firstTabWidth - 14f * dp, titleTop + 18f * dp, 9.5f * dp, colErr, 0.95f, Faces.mono, 0f, Paint.Align.RIGHT)
            warnings > 0 -> TU.label(f, warnings.toString(), firstTabWidth - 14f * dp, titleTop + 18f * dp, 9.5f * dp, colWarn, 0.95f, Faces.mono, 0f, Paint.Align.RIGHT)
            else -> fx.dot(c, firstTabWidth - 14f * dp, titleTop + 14.5f * dp, 3f * dp, colInk, 0.7f)
        }

        val secondTabWidth = min(f.w - firstTabWidth, 130f * dp)
        if (secondTabWidth > 50f * dp) {
            fx.rect(c, firstTabWidth + dp, titleTop, firstTabWidth + secondTabWidth, titleTop + tabHeight, bgTabInactive, 0.9f)
            TU2.labelFit(f, if (finalLine) "output.log" else "lyrics.elrc", firstTabWidth + 14f * dp, titleTop + 18.5f * dp, 9.5f * dp, colInk, 0.52f, Faces.monoMedium, 0f, Paint.Align.LEFT, secondTabWidth - 22f * dp)
        }
        val breadcrumbY = titleTop + tabHeight + 15.5f * dp
        val breadcrumb = "src  ›  ${CodeMath.escapeStr(header.artistDisplay, 14)}  ›  ${header.songIdent}()"
        TU2.labelFit(f, breadcrumb, 12f * dp, breadcrumbY, 9.5f * dp, colInk, 0.55f, Faces.monoMedium, 0.02f, Paint.Align.LEFT, f.w - 24f * dp)
    }

    private fun drawTerminalAndStatus(
        f: Frame, header: HeaderCache, beat: Beat?, data: CodeComp?, errors: Int, warnings: Int,
        currentLine: Int, currentColumn: Int, finalLine: Boolean, settled: Boolean, fallbackLine: String?
    ) {
        val fx = f.fx
        val c = f.c
        val dp = f.dp
        val env = f.env
        val editor = RectF()
        editorRect(env, editor)
        val terminalTop = editor.bottom
        val statusTop = min(f.h - 22f * dp, f.h * 0.962f)
        val alpha = if (settled || beat == null) 1f else KX.ao(f)

        val tabY = terminalTop + 17f * dp
        TU.label(f, "PROBLEMS", 14f * dp, tabY, 9f * dp, colInk, 0.58f, Faces.monoMedium, 0.06f)
        val problemCount = errors + warnings
        if (problemCount > 0) {
            fx.rrect(c, 67f * dp, terminalTop + 7f * dp, 82f * dp, terminalTop + 20f * dp, 6f * dp, if (errors > 0) colErr else colWarn, 0.9f)
            TU.label(f, problemCount.toString(), 74.5f * dp, tabY - 0.5f * dp, 8.5f * dp, KX.WHITE, 1f, Faces.mono, 0f, Paint.Align.CENTER)
        }
        TU.label(f, "OUTPUT", 92f * dp, tabY, 9f * dp, colInk, 0.5f, Faces.monoMedium, 0.06f)
        TU.label(f, "TERMINAL", 142f * dp, tabY, 9f * dp, KX.WHITE, 0.96f, Faces.mono, 0.06f)
        fx.line(c, 142f * dp, terminalTop + 23f * dp, 198f * dp, terminalTop + 23f * dp, 1.6f * dp, env.bright, 0.95f)
        TU.label(f, "bash  •  elrc", f.w - 14f * dp, tabY, 8.5f * dp, colInk, 0.45f, Faces.monoMedium, 0.04f, Paint.Align.RIGHT)

        val commandY = terminalTop + 38f * dp
        TU.label(f, "~/khaas $ ", 14f * dp, commandY, 9.5f * dp, 0xFF4EC9B0.toInt(), 0.95f, Faces.mono, 0f)
        val command = if (finalLine) "node ${header.fileSlug} --final" else "elrc-watch ${header.fileSlug} [${beat?.let { it.index + 1 } ?: 0}/${beat?.total ?: 0}]"
        TU2.labelFit(f, command, 76f * dp, commandY, 9.5f * dp, colInk, 0.85f, Faces.monoMedium, 0f, Paint.Align.LEFT, f.w - 92f * dp)

        if (data != null && beat != null && !data.termMain.isEmpty) {
            val terminalBlock = data.termMain
            val wordCount = terminalBlock.words.size
            val activeWord = if (settled) wordCount - 1 else KX.active(f, wordCount)
            for (i in terminalBlock.words.indices) {
                val word = terminalBlock.words[i]
                val age = if (settled) 999f else KX.age(f, i)
                val slot = max(120f, if (settled) 120f else KX.slot(f, i, wordCount))
                val progress = if (settled) 1f else if (age <= 0f) 0f else Ease.clamp01(age / slot)
                val done = settled || age >= 0f
                val current = !settled && i == activeWord
                if (done) {
                    val selectedWidth = if (current && progress < 1f) max(4f * dp, word.w * progress) else word.w
                    val selectionColor = if (finalLine) env.bright else colSelBg
                    val selectionAlpha = (if (finalLine) 0.42f else 0.78f) * alpha
                    fx.rrect(c, word.x - 2f * dp, word.top, word.x + selectedWidth + 2f * dp, word.bottom, 2.5f * dp, selectionColor, selectionAlpha)
                    if (current) fx.line(c, word.x - 2f * dp, word.bottom, word.x + selectedWidth + 2f * dp, word.bottom, 1.2f * dp, env.bright, alpha)
                }
                val textColor = when {
                    finalLine && done -> KX.WHITE
                    current -> KX.WHITE
                    done -> 0xFFE5E9F0.toInt()
                    else -> colInk
                }
                fx.text(if (current || (finalLine && done)) Faces.mono else Faces.monoMedium, 0f, textColor, (if (done) 0.96f else 0.36f) * alpha)
                fx.word(c, word)
            }
            if (!data.termTr.isEmpty) {
                fx.text(Faces.monoItalic, 0f, 0xFF9CDCFE.toInt(), 0.70f * alpha)
                fx.block(c, data.termTr)
            }
            if (finalLine) {
                val completionAlpha = if (settled) 0.95f else Ease.seg(f.t, f.dur * 0.55f, f.dur * 0.9f)
                if (completionAlpha > 0.01f) TU2.labelFit(
                    f, "✓ ${header.songIdent}() exited with code 0  ·  ELRC complete",
                    14f * dp, statusTop - 8f * dp, 9f * dp, 0xFF7CE38B.toInt(), completionAlpha * alpha,
                    Faces.mono, 0.02f, Paint.Align.LEFT, f.w - 28f * dp
                )
            }
        } else if (fallbackLine != null) {
            TU2.labelFit(f, fallbackLine, 14f * dp, commandY + 18f * dp, 10f * dp, colInk, 0.65f, Faces.monoMedium, 0f, Paint.Align.LEFT, f.w - 28f * dp)
        }

        val statusY = statusTop + 14.5f * dp
        val timingBeat = beat ?: f.beat
        val syncTag = if (timingBeat.words != null && !timingBeat.estimated) "ELRC" else "LRC·SYNC"
        val leftStatus = "⎇ main*   ⓧ $errors  ⚠ $warnings"
        val rightStatus = "Ln $currentLine, Col $currentColumn   $syncTag   ${f.timeText}"
        TU2.labelFit(f, leftStatus, 10f * dp, statusY, 9f * dp, KX.WHITE, 0.95f, Faces.monoMedium, 0.02f, Paint.Align.LEFT, f.w * 0.44f)
        TU2.labelFit(f, rightStatus, f.w - 10f * dp, statusY, 9f * dp, KX.WHITE, 0.95f, Faces.monoMedium, 0.02f, Paint.Align.RIGHT, f.w * 0.54f)
    }
}
