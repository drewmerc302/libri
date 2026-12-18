package android.text

import android.graphics.Canvas
import android.graphics.Path
import android.graphics.Rect
import kotlin.math.max
import org.jetbrains.skia.paragraph.Alignment as SkAlignment

/** Text laid out in lines: the geometry of every line, and drawing. [StaticLayout] is the implementation. */
abstract class Layout(text: CharSequence?, paint: TextPaint, width: Int, align: Alignment?, spacingMult: Float, spacingAdd: Float) {
    enum class Alignment { ALIGN_NORMAL, ALIGN_OPPOSITE, ALIGN_CENTER, ALIGN_LEFT, ALIGN_RIGHT }

    init {
        if (width < 0) throw IllegalArgumentException("Layout: $width < 0")
    }

    var text: CharSequence = text ?: ""
        protected set
    /** The paint the layout was made with, by reference: a color or face set on it shows at the next draw. */
    var paint: TextPaint = paint
        protected set
    var width: Int = width
        protected set
    val alignment: Alignment = align ?: Alignment.ALIGN_NORMAL
    val spacingMultiplier: Float = spacingMult
    val spacingAdd: Float = spacingAdd

    fun getText(): CharSequence = text
    fun getPaint(): TextPaint = paint
    fun getWidth(): Int = width
    fun getAlignment(): Alignment = alignment
    fun getSpacingMultiplier(): Float = spacingMultiplier
    fun getSpacingAdd(): Float = spacingAdd

    val height: Int get() = getLineTop(lineCount)
    fun getHeight(): Int = height

    abstract val lineCount: Int
    fun getLineCount(): Int = lineCount

    abstract fun getLineTop(line: Int): Int
    abstract fun getLineDescent(line: Int): Int
    abstract fun getLineStart(line: Int): Int
    abstract fun getParagraphDirection(line: Int): Int
    abstract fun getLineContainsTab(line: Int): Boolean
    abstract fun getTopPadding(): Int
    abstract fun getBottomPadding(): Int
    abstract fun getEllipsisStart(line: Int): Int
    abstract fun getEllipsisCount(line: Int): Int
    open fun getEllipsizedWidth(): Int = width

    /** The line's last offset (exclusive): where the next line starts, or the text's end. */
    open fun getLineEnd(line: Int): Int = getLineStart(line + 1)

    /** Like [getLineEnd] without the line break and trailing white space. */
    open fun getLineVisibleEnd(line: Int): Int {
        val start = getLineStart(line)
        var end = getLineEnd(line)
        val t = text
        if (line == lineCount - 1) return end
        while (end > start) {
            val c = t[end - 1]
            if (c == '\n') { end--; continue }
            if (c == ' ' || c == '\t') { end--; continue }
            break
        }
        return end
    }

    fun getLineBottom(line: Int): Int = getLineTop(line + 1)
    fun getLineBaseline(line: Int): Int = getLineTop(line + 1) - getLineDescent(line)
    /** The (negative) distance from the baseline up to the line's top. */
    fun getLineAscent(line: Int): Int = getLineTop(line) - getLineBaseline(line)

    /** Fills `bounds` with the line's box and returns its baseline. */
    fun getLineBounds(line: Int, bounds: Rect?): Int {
        bounds?.set(0, getLineTop(line), width, getLineBottom(line))
        return getLineBaseline(line)
    }

    fun getParagraphAlignment(line: Int): Alignment = alignment
    fun getParagraphLeft(line: Int): Int = 0
    fun getParagraphRight(line: Int): Int = width

    fun getLineForVertical(vertical: Int): Int {
        var high = lineCount
        var low = -1
        while (high - low > 1) {
            val guess = (high + low) / 2
            if (getLineTop(guess) > vertical) high = guess else low = guess
        }
        return if (low < 0) 0 else low
    }

    /** The line holding `offset`; an offset at a line's start belongs to that line. */
    open fun getLineForOffset(offset: Int): Int {
        var high = lineCount
        var low = -1
        while (high - low > 1) {
            val guess = (high + low) / 2
            if (getLineStart(guess) > offset) high = guess else low = guess
        }
        return if (low < 0) 0 else low
    }

    abstract fun getLineLeft(line: Int): Float
    abstract fun getLineRight(line: Int): Float
    /** The line's extent not counting trailing white space. */
    abstract fun getLineMax(line: Int): Float
    abstract fun getLineWidth(line: Int): Float
    abstract fun getPrimaryHorizontal(offset: Int): Float
    open fun getSecondaryHorizontal(offset: Int): Float = getPrimaryHorizontal(offset)
    /** The offset on `line` nearest to the horizontal position `horiz`. */
    abstract fun getOffsetForHorizontal(line: Int, horiz: Float): Int

    /** Draws the text (and line backgrounds and leading margins of paragraph spans) with its top left at the canvas origin. */
    abstract fun draw(canvas: Canvas)
    /** Android's four-argument form; the selection highlight is not drawn here. */
    fun draw(canvas: Canvas, highlight: Path?, highlightPaint: android.graphics.Paint?, cursorOffsetVertical: Int) = draw(canvas)

    companion object {
        const val DIR_LEFT_TO_RIGHT = 1
        const val DIR_RIGHT_TO_LEFT = -1

        fun getDesiredWidth(source: CharSequence, paint: TextPaint): Float = getDesiredWidth(source, 0, source.length, paint)

        /** The width of the widest paragraph of `source[start, end)` laid out on one line each. */
        fun getDesiredWidth(source: CharSequence, start: Int, end: Int, paint: TextPaint): Float {
            var w = 0f
            var cs = start
            while (cs <= end) {
                var nl = -1
                for (i in cs until end) if (source[i] == '\n') { nl = i; break }
                val ce = if (nl < 0) end else nl
                if (ce > cs) {
                    val p = TextEngine.build(source, cs, ce, paint, false, SkAlignment.LEFT)
                    p.layout(1_000_000f)
                    w = max(w, p.maxIntrinsicWidth)
                }
                if (nl < 0) break
                cs = nl + 1
            }
            return w
        }
    }
}
