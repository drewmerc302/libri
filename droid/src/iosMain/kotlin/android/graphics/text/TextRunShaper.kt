package android.graphics.text

import android.graphics.Paint
import android.graphics.fonts.Font
import android.text.TextEngine
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.Point
import org.jetbrains.skia.shaper.RunHandler
import org.jetbrains.skia.shaper.RunInfo
import org.jetbrains.skia.shaper.Shaper
import org.jetbrains.skia.shaper.ShapingOptions

/**
 * The glyphs of one shaped run, as Android's PositionedGlyphs: ids, positions (from the origin given to the shaper), and
 * for each glyph the font it comes from (the paint's own, or a fallback the system chose) and whether the font lacks the
 * bold or italic the paint asked for, so the caller draws it synthesized.
 */
class PositionedGlyphs internal constructor(
    private val ids: ShortArray,
    private val xs: FloatArray,
    private val ys: FloatArray,
    private val fonts: Array<Font>,
    private val bolds: BooleanArray,
    private val italics: BooleanArray,
    /** The run's advance (its width). */
    val advance: Float,
    internal val clusters: IntArray,
) {
    fun glyphCount(): Int = ids.size
    fun getGlyphId(index: Int): Int = ids[index].toInt() and 0xFFFF
    fun getGlyphX(index: Int): Float = xs[index]
    fun getGlyphY(index: Int): Float = ys[index]
    fun getFont(index: Int): Font = fonts[index]
    fun getFakeBold(index: Int): Boolean = bolds[index]
    fun getFakeItalic(index: Int): Boolean = italics[index]
    fun getAdvance(): Float = advance
}

/** TextRunShaper over Skia's HarfBuzz shaper (with the system's font fallback), one run in one direction. */
object TextRunShaper {
    private val manager: FontMgr get() = FontMgr.default

    fun shapeTextRun(text: CharArray, start: Int, count: Int, contextStart: Int, contextCount: Int, x: Float, y: Float, isRtl: Boolean, paint: Paint): PositionedGlyphs =
        shape(text.concatToString(start, start + count), x, y, isRtl, paint)

    fun shapeTextRun(text: CharSequence, start: Int, count: Int, contextStart: Int, contextCount: Int, x: Float, y: Float, isRtl: Boolean, paint: Paint): PositionedGlyphs =
        shape(text.subSequence(start, start + count).toString(), x, y, isRtl, paint)

    /**
     * Each char's advance in a run (Paint.getTextRunAdvances): a glyph's advance goes to the chars of its cluster, shared
     * among those that are not combining marks; a ligature's width is split evenly, a base with marks takes it whole.
     */
    internal fun advances(text: String, rtl: Boolean, paint: Paint, into: FloatArray, at: Int): Float {
        val n = text.length
        for (i in 0 until n) into[at + i] = 0f
        val g = shape(text, 0f, 0f, rtl, paint)
        val count = g.glyphCount()
        // The shaper's clusters are char indices of `text` already.
        val byCluster = java.util.TreeMap<Int, Float>()
        for (i in 0 until count) {
            val next = if (i + 1 < count) g.getGlyphX(i + 1) else g.advance
            val c = g.clusters[i].coerceIn(0, n - 1)
            byCluster[c] = (byCluster[c] ?: 0f) + (next - g.getGlyphX(i))
        }
        val starts = byCluster.keys.toList()
        for ((k, start) in starts.withIndex()) {
            val end = if (k + 1 < starts.size) starts[k + 1] else n
            val adv = byCluster[start]!!
            val bases = (start until end).filter { !isMark(text[it]) }.ifEmpty { listOf(start) }
            for (c in bases) into[at + c] = adv / bases.size
        }
        return g.advance
    }

    /** For each UTF-8 byte offset of `text` (and the end), the index of the char that byte belongs to. */
    private fun utf8ToChar(text: String): IntArray {
        val out = ArrayList<Int>(text.length + 1)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            val pair = c.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()
            val bytes = when {
                pair -> 4
                c.code < 0x80 -> 1
                c.code < 0x800 -> 2
                else -> 3
            }
            repeat(bytes) { out.add(i) }
            i += if (pair) 2 else 1
        }
        out.add(text.length)
        return out.toIntArray()
    }

    private fun isMark(c: Char): Boolean = when (c.category) {
        CharCategory.NON_SPACING_MARK, CharCategory.ENCLOSING_MARK, CharCategory.COMBINING_SPACING_MARK -> true
        else -> false
    }

    internal fun shape(text: String, x: Float, y: Float, rtl: Boolean, paint: Paint): PositionedGlyphs {
        val run = Run(paint)
        shapeInto(run, text, 0, text.length, rtl, paint)
        return run.result(x, y)
    }

    /**
     * A line of text drawn the way Paint.drawText does: split by direction (the first strong character sets the base
     * direction, runs of the other direction are shaped right to left), the runs laid out left to right in visual order.
     */
    internal fun shapeLine(text: String, x: Float, y: Float, paint: Paint): PositionedGlyphs {
        val dirs = bidiRuns(text)
        if (dirs.size == 1) return shape(text, x, y, dirs[0].rtl, paint)
        val run = Run(paint)
        for (d in dirs) shapeInto(run, text, d.start, d.end, d.rtl, paint)
        return run.result(x, y)
    }

    private class Dir(val start: Int, val end: Int, val rtl: Boolean)

    private fun bidiRuns(text: String): List<Dir> {
        val n = text.length
        // 1 strong left to right, 2 strong right to left, 0 neutral, 3 a number (digits and the separators the UAX 9 weak rules
        // join to them): always laid out left to right, but in the neutral rules it counts as right to left, as Android's ICU does.
        val kind = IntArray(n) { i ->
            val c = text[i]
            when {
                numberType(c) != 0 -> 3
                TextEngine.isStrongRtl(c.code) -> 2
                c.isHighSurrogate() || c.isLowSurrogate() -> if (TextEngine.isStrongRtl(FontFallback.codePointAt(text, if (c.isLowSurrogate() && i > 0) i - 1 else i))) 2 else 0
                TextEngine.isStrongLtr(c) -> 1
                else -> 0
            }
        }
        if (kind.none { it == 2 }) return listOf(Dir(0, n, false))
        joinNumbers(text, kind)
        val base = kind.first { it == 1 || it == 2 }
        // What each char counts as for the neutrals around it: a number after left to right text is left to right (W7), else right to left (N1).
        val infl = IntArray(n)
        var last = base
        for (k in 0 until n) {
            if (kind[k] == 1 || kind[k] == 2) last = kind[k]
            infl[k] = if (kind[k] == 3) (if (last == 1) 1 else 2) else kind[k]
        }
        // Neutrals take the direction of the strong text on both sides when it is the same, else the base's.
        val dir = IntArray(n)
        var i = 0
        var prev = base
        while (i < n) {
            if (infl[i] != 0) { dir[i] = if (kind[i] == 3) 1 else infl[i]; prev = infl[i]; i++; continue }
            var j = i
            while (j < n && infl[j] == 0) j++
            val next = if (j < n) infl[j] else base
            val d = if (prev == next) prev else base
            for (k in i until j) dir[k] = d
            i = j
        }
        val runs = ArrayList<Dir>()
        var s = 0
        for (k in 1..n) {
            if (k == n || dir[k] != dir[s]) { runs.add(Dir(s, k, dir[s] == 2)); s = k }
        }
        return if (base == 2) runs.asReversed() else runs
    }

    /** 1 for a European digit (0-9, U+06F0-06F9), 2 for an Arabic-Indic one (U+0660-0669), else 0. */
    private fun numberType(c: Char): Int = when (c) {
        in '0'..'9', in '\u06F0'..'\u06F9' -> 1
        in '\u0660'..'\u0669' -> 2
        else -> 0
    }

    /**
     * UAX 9's weak rules for numbers, on `kind` (3 marks a number): a lone `,` `.` `/` `:` (CS) between two digits of one type,
     * and a lone `+` `-` (ES) between two European digits, join them; a run of currency or percent signs (ET) beside a European
     * digit joins it too.
     */
    private fun joinNumbers(text: String, kind: IntArray) {
        val n = text.length
        val type = IntArray(n) { if (kind[it] == 3) numberType(text[it]) else 0 }
        for (i in 1 until n - 1) {
            val c = text[i]
            if (kind[i] == 3 || type[i - 1] == 0 || type[i - 1] != type[i + 1]) continue
            val joins = when (c) {
                ',', '.', '/', ':', '\u00A0', '\u060C', '\u066B', '\u066C' -> true
                '+', '-' -> type[i - 1] == 1
                else -> false
            }
            if (joins) { kind[i] = 3; type[i] = type[i - 1] }
        }
        var i = 0
        while (i < n) {
            if (kind[i] == 3 || !isEuropeanTerminator(text[i])) { i++; continue }
            var j = i
            while (j < n && kind[j] != 3 && isEuropeanTerminator(text[j])) j++
            if ((i > 0 && type[i - 1] == 1) || (j < n && type[j] == 1)) for (k in i until j) { kind[k] = 3; type[k] = 1 }
            i = j
        }
    }

    private fun isEuropeanTerminator(c: Char): Boolean = c in "#$%\u00A2\u00A3\u00A4\u00A5\u00B0\u00B1\u2030\u2031\u20A0\u20AC\u066A"

    /** `text[start, end)` shaped into `run` after what it holds, split into stretches by the font that has their glyphs. */
    private fun shapeInto(run: Run, text: String, start: Int, end: Int, rtl: Boolean, paint: Paint) {
        if (start >= end) return
        val part = if (start == 0 && end == text.length) text else text.substring(start, end)
        val own = paint.skFont()
        val face = own.typeface
        val segs = FontFallback.segments(part, own, face?.fontStyle ?: org.jetbrains.skia.FontStyle.NORMAL, face?.familyName, FontFallback.language(paint))
        // Right to left, the first stretch of the text is the last on the line.
        val order = if (rtl) segs.asReversed() else segs
        val opts = ShapingOptions.DEFAULT.withLeftToRight(!rtl).withFontMgr(manager).let { o ->
            paint.skFeatures()?.let { o.withFeatures(it) } ?: o
        }
        for (seg in order) {
            val font = if (seg.face == null) own else paint.skFontWith(seg.face)
            val s = if (segs.size == 1) part else part.substring(seg.start, seg.end)
            run.clusterBase = start + seg.start
            // Skia's clusters are UTF-8 byte offsets in the stretch it was given: kept as char indices from here on.
            run.byteToChar = utf8ToChar(s)
            val shaper = Shaper.makeShapeDontWrapOrReorder(manager)
            try { shaper.shape(s, font, opts, Float.POSITIVE_INFINITY, run) } finally { shaper.close() }
        }
    }

    /** Collects what Skia's shaper commits for the run, one glyph at a time. */
    private class Run(private val paint: Paint) : RunHandler {
        private val glyphIds = ArrayList<Short>()
        private val gx = ArrayList<Float>()
        private val gy = ArrayList<Float>()
        private val gFont = ArrayList<Font>()
        private val gBold = ArrayList<Boolean>()
        private val gItalic = ArrayList<Boolean>()
        private val gCluster = ArrayList<Int>()
        private var total = 0f
        /** Where the stretch being shaped starts in the text, added to the cluster numbers its shaper gives. */
        var clusterBase = 0
        /** For each UTF-8 byte of the stretch being shaped (and its end), the index of its char in the stretch. */
        var byteToChar = IntArray(0)
        /** The advance of the runs committed before the one in hand (a run starts where the last ended). */
        private var total0 = 0f

        override fun beginLine() {}
        override fun runInfo(info: RunInfo?) { total += info!!.advanceX }
        override fun commitRunInfo() {}
        override fun runOffset(info: RunInfo?): Point? = Point(0f, 0f)
        override fun commitRun(info: RunInfo?, glyphs: ShortArray?, positions: Array<Point?>?, clusters: IntArray?) {
            info!!; glyphs!!; positions!!; clusters!!
            val (font, bold, italic) = paint.fontFor(info.font.typeface ?: paint.skFont().typeface!!)
            for (i in glyphs.indices) {
                glyphIds.add(glyphs[i]); gx.add(total0 + positions[i]!!.x); gy.add(positions[i]!!.y)
                gFont.add(font); gBold.add(bold); gItalic.add(italic); gCluster.add(charOf(clusters.getOrElse(i) { 0 } + info.rangeBegin) + clusterBase)
            }
            total0 += info.advanceX
        }
        override fun commitLine() {}

        private fun charOf(byte: Int): Int = if (byteToChar.isEmpty()) 0 else byteToChar[byte.coerceIn(0, byteToChar.size - 1)]

        fun result(x: Float, y: Float): PositionedGlyphs = PositionedGlyphs(
            glyphIds.toShortArray(), FloatArray(gx.size) { gx[it] + x }, FloatArray(gy.size) { gy[it] + y },
            gFont.toTypedArray(), gBold.toBooleanArray(), gItalic.toBooleanArray(), total, gCluster.toIntArray(),
        )
    }
}
