package android.text

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.text.LineBreaker
import android.text.Layout.Alignment
import android.text.style.LeadingMarginSpan
import android.text.style.LineBackgroundSpan
import kotlin.math.max
import kotlin.math.min
import org.jetbrains.skia.paragraph.Alignment as SkAlignment
import org.jetbrains.skia.paragraph.Paragraph
import org.jetbrains.skia.paragraph.RectHeightMode
import org.jetbrains.skia.paragraph.RectWidthMode

/**
 * A fixed layout of text at a width. Lines are broken by a Skia paragraph (greedy; BALANCED narrows the break width until
 * the line count would grow), then each line is its own one-line paragraph that carries its glyphs, alignment and hit
 * testing, so that line tops, baselines and heights are Android's (fontMetricsInt of the runs on the line, spacing
 * multiplier and add, include-pad) and not Skia's.
 */
class StaticLayout private constructor(
    source: CharSequence,
    private val bufStart: Int,
    private val bufEnd: Int,
    paint: TextPaint,
    width: Int,
    align: Alignment?,
    private val dirHeuristic: TextDirectionHeuristic,
    spacingMult: Float,
    spacingAdd: Float,
    private val includePad: Boolean,
    private val ellipsize: TextUtils.TruncateAt?,
    private val ellipsizedWidthPx: Int,
    private val maxLinesLimit: Int,
    private val breakStrategy: Int,
    private val hyphenationFrequency: Int,
    private val justificationMode: Int,
) : Layout(source, paint, width, align, spacingMult, spacingAdd) {

    constructor(source: CharSequence, paint: TextPaint, width: Int, align: Alignment, spacingmult: Float, spacingadd: Float, includepad: Boolean) :
        this(source, 0, source.length, paint, width, align, spacingmult, spacingadd, includepad)

    constructor(
        source: CharSequence, bufstart: Int, bufend: Int, paint: TextPaint, width: Int, align: Alignment,
        spacingmult: Float, spacingadd: Float, includepad: Boolean,
    ) : this(source, bufstart, bufend, paint, width, align, spacingmult, spacingadd, includepad, null, 0)

    constructor(
        source: CharSequence, bufstart: Int, bufend: Int, paint: TextPaint, outerwidth: Int, align: Alignment,
        spacingmult: Float, spacingadd: Float, includepad: Boolean, ellipsize: TextUtils.TruncateAt?, ellipsizedWidth: Int,
    ) : this(
        source, bufstart, bufend, paint, outerwidth, align, TextDirectionHeuristics.FIRSTSTRONG_LTR, spacingmult, spacingadd,
        includepad, ellipsize, ellipsizedWidth, Int.MAX_VALUE, LineBreaker.BREAK_STRATEGY_SIMPLE,
        LineBreaker.HYPHENATION_FREQUENCY_NONE, LineBreaker.JUSTIFICATION_MODE_NONE,
    )

    class Builder private constructor(
        private val source: CharSequence, private val start: Int, private val end: Int,
        private val paint: TextPaint, private val width: Int,
    ) {
        private var align = Alignment.ALIGN_NORMAL
        private var dir: TextDirectionHeuristic = TextDirectionHeuristics.FIRSTSTRONG_LTR
        private var add = 0f
        private var mult = 1f
        private var pad = true
        private var ell: TextUtils.TruncateAt? = null
        private var ellWidth = 0
        private var maxLines = Int.MAX_VALUE
        private var strategy = LineBreaker.BREAK_STRATEGY_SIMPLE
        private var hyphen = LineBreaker.HYPHENATION_FREQUENCY_NONE
        private var justify = LineBreaker.JUSTIFICATION_MODE_NONE

        fun setAlignment(alignment: Alignment): Builder { align = alignment; return this }
        fun setTextDirection(textDir: TextDirectionHeuristic): Builder { dir = textDir; return this }
        fun setLineSpacing(spacingAdd: Float, spacingMult: Float): Builder { add = spacingAdd; mult = spacingMult; return this }
        fun setIncludePad(includePad: Boolean): Builder { pad = includePad; return this }
        fun setEllipsize(where: TextUtils.TruncateAt?): Builder { ell = where; return this }
        fun setEllipsizedWidth(ellipsizedWidth: Int): Builder { ellWidth = ellipsizedWidth; return this }
        fun setMaxLines(maxLines: Int): Builder { this.maxLines = maxLines; return this }
        fun setBreakStrategy(breakStrategy: Int): Builder { strategy = breakStrategy; return this }
        fun setHyphenationFrequency(hyphenationFrequency: Int): Builder { hyphen = hyphenationFrequency; return this }
        fun setJustificationMode(justificationMode: Int): Builder { justify = justificationMode; return this }

        fun build(): StaticLayout = StaticLayout(
            source, start, end, paint, width, align, dir, mult, add, pad, ell, if (ellWidth > 0) ellWidth else width,
            maxLines, strategy, hyphen, justify,
        )

        companion object {
            fun obtain(source: CharSequence, start: Int, end: Int, paint: TextPaint, width: Int): Builder {
                if (start < 0 || end > source.length || start > end) throw IndexOutOfBoundsException("$start..$end of ${source.length}")
                return Builder(source, start, end, paint, width)
            }
        }
    }

    private class Ln(
        val start: Int, var end: Int, var textEnd: Int, val rtl: Boolean, val first: Boolean, val margin: Int,
        val marginSpans: List<LeadingMarginSpan>,
    ) {
        var top = 0
        var ascent = 0
        var descent = 0
        var ellStart = 0
        var ellCount = 0
        /** Characters of the text shown (before the ellipsis). */
        var kept = 0
        var para: Paragraph? = null
        var paraKey = 0
        var originX = 0f
        var baselineInPara = 0f
        var left = 0f
        var max = 0f
    }

    private val lines = ArrayList<Ln>()
    private var topPadding = 0
    private var bottomPadding = 0
    private var endTop = 0

    init { generate() }

    // ---- Layout ----

    private fun generate() {
        val text = this.text
        val base = paint
        val maxL = if (maxLinesLimit < 1) Int.MAX_VALUE else maxLinesLimit
        val balanced = breakStrategy == LineBreaker.BREAK_STRATEGY_BALANCED
        val fullWidth = width.toFloat()
        var truncated = false
        var cs = bufStart
        outer@ while (lines.size < maxL) {
            var nl = -1
            for (i in cs until bufEnd) if (text[i] == '\n') { nl = i; break }
            val ce = if (nl < 0) bufEnd else nl
            val next = if (nl < 0) bufEnd else nl + 1
            val rtl = dirHeuristic.isRtl(text, cs, ce - cs)

            val margins = if (next > cs && text is Spanned) text.getSpans(cs, next, LeadingMarginSpan::class.java).toList() else emptyList()
            val mFirst = margins.sumOf { it.getLeadingMargin(true) }
            val mRest = margins.sumOf { it.getLeadingMargin(false) }

            val ends: IntArray = when {
                cs >= ce -> intArrayOf(ce)
                mFirst == mRest -> TextEngine.breakLines(text, cs, ce, base, rtl, fullWidth - mFirst, balanced)
                else -> {
                    val head = TextEngine.breakLines(text, cs, ce, base, rtl, fullWidth - mFirst, false)
                    if (head[0] >= ce) intArrayOf(ce)
                    else intArrayOf(head[0]) + TextEngine.breakLines(text, head[0], ce, base, rtl, fullWidth - mRest, balanced)
                }
            }
            var s = cs
            for (k in ends.indices) {
                val last = k == ends.lastIndex
                val ln = Ln(s, if (last) next else ends[k], ends[k], rtl, k == 0, if (k == 0) mFirst else mRest, margins)
                lines.add(ln)
                if (lines.size >= maxL) {
                    if (ln.end < bufEnd && ellipsize != null) {
                        // The last line holds the rest of its paragraph; the ellipsis replaces what does not fit.
                        ln.end = next
                        ln.textEnd = ce
                        truncated = true
                    }
                    break@outer
                }
                s = ln.end
            }
            if (nl < 0) break
            cs = next
        }

        for (ln in lines) ln.kept = ln.textEnd - ln.start
        layoutVertical(base)
        if (ellipsize != null && lines.isNotEmpty()) applyEllipsis(lines.last(), truncated)
        for (ln in lines) buildLine(ln, base)
    }

    private fun layoutVertical(base: TextPaint) {
        var y = 0
        val fm = Paint.FontMetricsInt()
        for ((i, ln) in lines.withIndex()) {
            var top = Int.MAX_VALUE
            var ascent = Int.MAX_VALUE
            var descent = Int.MIN_VALUE
            var bottom = Int.MIN_VALUE
            val runs = TextEngine.runs(text, ln.start, ln.textEnd, base)
            if (runs.isEmpty()) {
                base.getFontMetricsInt(fm)
                top = fm.top; ascent = fm.ascent; descent = fm.descent; bottom = fm.bottom
            } else {
                for (r in runs) {
                    r.paint.getFontMetricsInt(fm)
                    top = min(top, fm.top); ascent = min(ascent, fm.ascent)
                    descent = max(descent, fm.descent); bottom = max(bottom, fm.bottom)
                }
            }
            var above = ascent
            var below = descent
            if (i == 0) {
                topPadding = top - above
                if (includePad) above = top
            }
            if (i == lines.lastIndex) {
                bottomPadding = bottom - below
                if (includePad) below = bottom
            }
            var extra = 0
            if (spacingMultiplier != 1f || spacingAdd != 0f) {
                val ex = (below - above) * (spacingMultiplier - 1f).toDouble() + spacingAdd
                extra = if (ex >= 0) (ex + 0.5).toInt() else -((-ex + 0.5).toInt())
            }
            ln.top = y
            ln.ascent = above
            ln.descent = below + extra
            y += ln.descent - ln.ascent
        }
        endTop = y
    }

    private fun alignOf(rtl: Boolean): SkAlignment = when (alignment) {
        Alignment.ALIGN_CENTER -> SkAlignment.CENTER
        Alignment.ALIGN_LEFT -> SkAlignment.LEFT
        Alignment.ALIGN_RIGHT -> SkAlignment.RIGHT
        Alignment.ALIGN_OPPOSITE -> if (rtl) SkAlignment.LEFT else SkAlignment.RIGHT
        Alignment.ALIGN_NORMAL -> if (rtl) SkAlignment.RIGHT else SkAlignment.LEFT
    }

    /** Android's end-ellipsis rule: chars are dropped until the rest and the ellipsis fit; a forced one takes at least a char. */
    private fun applyEllipsis(ln: Ln, force: Boolean) {
        val len = ln.textEnd - ln.start
        ln.kept = len
        if (len <= 0) return
        val avail = (ellipsizedWidthPx - ln.margin).toFloat()
        val whole = TextEngine.build(text, ln.start, ln.textEnd, paint, ln.rtl, SkAlignment.LEFT)
        whole.layout(1_000_000f)
        if (whole.maxIntrinsicWidth <= avail && !force) return
        var lo = 0
        var hi = len
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            val p = TextEngine.build(text, ln.start, ln.start + mid, paint, ln.rtl, SkAlignment.LEFT, ELLIPSIS)
            p.layout(1_000_000f)
            if (p.maxIntrinsicWidth <= avail) lo = mid else hi = mid - 1
        }
        var keep = lo
        if (force && keep >= len && len > 0) keep = len - 1
        ln.kept = keep
        ln.ellStart = keep
        ln.ellCount = len - keep
    }

    /** The one-line paragraph of `ln` for the paint as it is now, with its measures. */
    private fun buildLine(ln: Ln, base: TextPaint) {
        val avail = max(0f, (width - ln.margin).toFloat())
        ln.originX = if (ln.rtl) 0f else ln.margin.toFloat()
        val align = alignOf(ln.rtl)
        val shown = ln.kept
        if (ln.textEnd - ln.start <= 0) {
            ln.para = null
            ln.max = 0f
            ln.left = ln.originX + when (align) { SkAlignment.CENTER -> avail / 2f; SkAlignment.RIGHT -> avail; else -> 0f }
            ln.paraKey = TextEngine.paintKey(base)
            return
        }
        val tail = if (ln.ellCount > 0) ELLIPSIS else null
        val p = TextEngine.build(text, ln.start, ln.start + shown, base, ln.rtl, align, tail)
        p.layout(avail)
        if (p.lineNumber > 1) p.layout(p.maxIntrinsicWidth + 1f)
        val lm = p.lineMetrics
        ln.para = p
        ln.paraKey = TextEngine.paintKey(base)
        if (lm.isNotEmpty()) {
            ln.baselineInPara = lm[0].baseline.toFloat()
            ln.left = ln.originX + lm[0].left.toFloat()
            ln.max = lm[0].width.toFloat()
        } else {
            ln.baselineInPara = p.alphabeticBaseline
            ln.left = ln.originX
            ln.max = p.longestLine
        }
    }

    /** Rebuilds the paragraphs if the paint changed since (color, face, size ...): geometry stays as laid out. */
    private fun refresh() {
        val key = TextEngine.paintKey(paint)
        if (lines.isNotEmpty() && lines[0].paraKey == key) return
        val oldLeft = lines.map { it.left }
        val oldMax = lines.map { it.max }
        for (ln in lines) buildLine(ln, paint)
        // Keep the measures of the layout: only the glyph painting follows the new paint.
        for ((i, ln) in lines.withIndex()) { ln.left = oldLeft[i]; ln.max = oldMax[i] }
    }

    // ---- Line API ----

    override val lineCount: Int get() = lines.size
    override fun getLineTop(line: Int): Int = if (line >= lines.size) endTop else if (line < 0) 0 else lines[line].top
    override fun getLineDescent(line: Int): Int = lines[line].descent
    override fun getLineStart(line: Int): Int = if (line >= lines.size) bufEnd else lines[line].start
    override fun getLineEnd(line: Int): Int = lines[line].end
    override fun getParagraphDirection(line: Int): Int = if (lines[line].rtl) DIR_RIGHT_TO_LEFT else DIR_LEFT_TO_RIGHT
    override fun getLineContainsTab(line: Int): Boolean = false
    override fun getTopPadding(): Int = topPadding
    override fun getBottomPadding(): Int = bottomPadding
    override fun getEllipsisStart(line: Int): Int = lines[line].ellStart
    override fun getEllipsisCount(line: Int): Int = lines[line].ellCount
    override fun getEllipsizedWidth(): Int = ellipsizedWidthPx
    override fun getLineLeft(line: Int): Float = lines[line].left
    override fun getLineRight(line: Int): Float = lines[line].left + lines[line].max
    override fun getLineMax(line: Int): Float = lines[line].max
    override fun getLineWidth(line: Int): Float = lines[line].max

    /** The index into the line's shown text for `offset`, and the rect of that character if it has one. */
    override fun getPrimaryHorizontal(offset: Int): Float {
        refresh()
        val line = getLineForOffset(offset)
        val ln = lines[line]
        val p = ln.para ?: return ln.left
        val shown = ln.kept + (if (ln.ellCount > 0) 1 else 0)
        val local = min(max(offset - ln.start, 0), ln.kept)
        if (local < shown) {
            val r = p.getRectsForRange(local, local + 1, RectHeightMode.TIGHT, RectWidthMode.TIGHT)
            if (r.isNotEmpty()) {
                val box = r[0]
                val rtlRun = box.direction == org.jetbrains.skia.paragraph.Direction.RTL
                return ln.originX + (if (rtlRun) box.rect.right else box.rect.left)
            }
        }
        // At the end of the shown text: the trailing edge of the last character.
        if (shown > 0) {
            val r = p.getRectsForRange(shown - 1, shown, RectHeightMode.TIGHT, RectWidthMode.TIGHT)
            if (r.isNotEmpty()) {
                val box = r[0]
                val rtlRun = box.direction == org.jetbrains.skia.paragraph.Direction.RTL
                return ln.originX + (if (rtlRun) box.rect.left else box.rect.right)
            }
        }
        return ln.left
    }

    override fun getOffsetForHorizontal(line: Int, horiz: Float): Int {
        refresh()
        val ln = lines[line]
        val p = ln.para ?: return ln.start
        val maxOffset = if (line == lines.size - 1) ln.textEnd else ln.end - 1
        val h = p.height / 2f
        val pos = p.getGlyphPositionAtCoordinate(horiz - ln.originX, h).position
        val local = min(max(pos, 0), ln.kept)
        return min(ln.start + local, max(maxOffset, ln.start))
    }

    // ---- Drawing ----

    override fun draw(canvas: Canvas) {
        refresh()
        val t = text
        val sp = t as? Spanned
        if (sp != null) {
            for ((i, ln) in lines.withIndex()) {
                val bg = sp.getSpans(ln.start, ln.end, LineBackgroundSpan::class.java)
                if (bg.isEmpty()) continue
                val top = getLineTop(i)
                for (s in bg) s.drawBackground(canvas, paint, 0, width, top, getLineBaseline(i), getLineTop(i + 1), t, ln.start, ln.end, i)
            }
        }
        for ((i, ln) in lines.withIndex()) {
            val baseline = getLineBaseline(i)
            if (ln.marginSpans.isNotEmpty()) {
                var x = if (ln.rtl) width else 0
                val dir = if (ln.rtl) DIR_RIGHT_TO_LEFT else DIR_LEFT_TO_RIGHT
                for (m in ln.marginSpans) {
                    m.drawLeadingMargin(canvas, paint, x, dir, getLineTop(i), baseline, getLineTop(i + 1), t, ln.start, ln.end, ln.first, this)
                    x += dir * m.getLeadingMargin(ln.first)
                }
            }
            val p = ln.para ?: continue
            p.paint(canvas.sk, ln.originX, baseline - ln.baselineInPara)
        }
        // Skia drew straight onto the canvas; an empty drawText lets a bitmap-backed canvas note that it changed.
        canvas.drawText("", 0f, 0f, paint)
    }

    private companion object {
        const val ELLIPSIS = "\u2026"
    }
}
