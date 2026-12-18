package droid

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.text.LineBreaker
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.LineBackgroundSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.SuperscriptSpan
import android.graphics.Typeface
import android.view.View
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TextLayoutTest {
    private val long = "The quick brown fox jumps over the lazy dog and then keeps running through the forest until the night falls."

    private fun paint(size: Float = 20f, color: Int = Color.BLACK) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = color }

    private fun layout(
        text: CharSequence, width: Int, p: TextPaint = paint(), pad: Boolean = false, mult: Float = 1f, add: Float = 0f,
        align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL, maxLines: Int = Int.MAX_VALUE,
        ellipsize: TextUtils.TruncateAt? = null, strategy: Int = LineBreaker.BREAK_STRATEGY_SIMPLE,
    ): StaticLayout = StaticLayout.Builder.obtain(text, 0, text.length, p, width)
        .setAlignment(align).setLineSpacing(add, mult).setIncludePad(pad).setMaxLines(maxLines)
        .setEllipsize(ellipsize).setEllipsizedWidth(width).setBreakStrategy(strategy).build()

    private fun render(l: Layout, w: Int = l.width, h: Int = l.height + 4): Bitmap {
        val b = bitmap(w, h)
        l.draw(Canvas(b))
        return b
    }

    private fun isRed(c: Int) = (c ushr 24) > 200 && Color.red(c) > 200 && Color.green(c) < 60 && Color.blue(c) < 60
    private fun isBlue(c: Int) = (c ushr 24) > 200 && Color.blue(c) > 200 && Color.red(c) < 60 && Color.green(c) < 60

    private fun count(b: Bitmap, x0: Int, x1: Int, test: (Int) -> Boolean): Int {
        var n = 0
        for (y in 0 until b.height) for (x in maxOf(x0, 0) until minOf(x1, b.width)) if (test(b.getPixel(x, y))) n++
        return n
    }

    private fun inkBounds(b: Bitmap): IntArray {
        var x0 = Int.MAX_VALUE; var x1 = -1; var y0 = Int.MAX_VALUE; var y1 = -1
        for (y in 0 until b.height) for (x in 0 until b.width) if (b.getPixel(x, y) ushr 24 > 40) {
            if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
        }
        return intArrayOf(x0, y0, x1, y1)
    }

    // ---- Line breaking ----

    @Test fun longParagraphBreaksIntoLinesThatFitAndCoverTheText() {
        val l = layout(long, 200)
        assertTrue(l.lineCount > 1, "lines ${l.lineCount}")
        assertEquals(0, l.getLineStart(0))
        for (i in 0 until l.lineCount) {
            assertTrue(l.getLineWidth(i) <= 200.5f, "line $i is ${l.getLineWidth(i)} wide")
            assertTrue(l.getLineMax(i) <= 200.5f)
            assertTrue(l.getLineEnd(i) > l.getLineStart(i))
            if (i + 1 < l.lineCount) assertEquals(l.getLineEnd(i), l.getLineStart(i + 1), "line $i meets line ${i + 1}")
        }
        assertEquals(long.length, l.getLineEnd(l.lineCount - 1))
        assertEquals(long.length, l.getLineStart(l.lineCount))
        assertEquals(0, l.getEllipsisCount(l.lineCount - 1))
        assertEquals(l.lineCount - 1, l.getLineForOffset(long.length - 1))
        assertEquals(0, l.getLineForOffset(0))
        assertEquals(1, l.getLineForOffset(l.getLineStart(1)), "a line's first offset belongs to that line")
    }

    @Test fun hardBreaksMakeLinesAndATrailingNewlineMakesAnEmptyOne() {
        val l = layout("one\ntwo\n", 300)
        assertEquals(3, l.lineCount)
        assertEquals(4, l.getLineEnd(0))
        assertEquals(8, l.getLineStart(2))
        assertEquals(8, l.getLineEnd(2))
        assertEquals(1, layout("", 100).lineCount)
        val capped = layout("one\ntwo\n", 300, maxLines = 2)
        assertEquals(2, capped.lineCount)
    }

    @Test fun balancedBreakingEvensTheLinesAtTheSameLineCount() {
        val greedy = layout(long, 420)
        val balanced = layout(long, 420, strategy = LineBreaker.BREAK_STRATEGY_BALANCED)
        assertEquals(greedy.lineCount, balanced.lineCount)
        assertTrue(greedy.lineCount > 1)
        val gLast = greedy.getLineMax(greedy.lineCount - 1)
        val bLast = balanced.getLineMax(balanced.lineCount - 1)
        assertTrue(bLast >= gLast - 0.5f, "balanced last line $bLast vs greedy $gLast")
        var gMax = 0f; var bMax = 0f
        for (i in 0 until greedy.lineCount) { gMax = maxOf(gMax, greedy.getLineMax(i)); bMax = maxOf(bMax, balanced.getLineMax(i)) }
        assertTrue(bMax <= gMax + 0.5f)
        assertTrue(bMax <= 420.5f)
    }

    // ---- Line metrics ----

    @Test fun lineTopsAndBaselinesFollowFontMetricsInt() {
        val p = paint()
        val fm = p.fontMetricsInt
        val l = layout(long, 200, p, pad = false)
        val n = l.lineCount
        val lh = fm.descent - fm.ascent
        for (i in 0 until n) {
            assertEquals(i * lh, l.getLineTop(i), "top of line $i")
            assertEquals(i * lh - fm.ascent, l.getLineBaseline(i), "baseline of line $i")
            assertEquals(fm.descent, l.getLineDescent(i))
            assertEquals(fm.ascent, l.getLineAscent(i))
            assertEquals((i + 1) * lh, l.getLineBottom(i))
        }
        assertEquals(n * lh, l.height)
        assertEquals(0, l.getTopPadding() - (fm.top - fm.ascent))
    }

    @Test fun includePadWidensTheFirstAndLastLine() {
        val p = paint()
        val fm = p.fontMetricsInt
        val l = layout(long, 200, p, pad = true)
        val n = l.lineCount
        assertTrue(n > 2)
        val lh = fm.descent - fm.ascent
        assertEquals(-fm.top, l.getLineBaseline(0))
        assertEquals((fm.descent - fm.top) + (n - 2) * lh + (fm.bottom - fm.ascent), l.height)
        assertEquals(fm.top - fm.ascent, l.getTopPadding())
        assertEquals(fm.bottom - fm.descent, l.getBottomPadding())
        assertEquals(fm.bottom, l.getLineDescent(n - 1))
        // The middle lines are the same as without padding.
        assertEquals(l.getLineBottom(0) + lh, l.getLineBottom(1))
    }

    @Test fun spacingMultiplierAndAddGoBelowTheDescent() {
        val p = paint()
        val fm = p.fontMetricsInt
        val a = fm.ascent; val d = fm.descent
        for ((mult, add) in listOf(1.5f to 3f, 1f to 6f, 0.8f to 0f, 1.25f to -4f)) {
            val l = layout(long, 200, p, pad = false, mult = mult, add = add)
            val ex = (d - a) * (mult - 1f).toDouble() + add
            val extra = if (ex >= 0) (ex + 0.5).toInt() else -((-ex + 0.5).toInt())
            val lh = d - a + extra
            for (i in 0 until l.lineCount) {
                assertEquals(i * lh, l.getLineTop(i), "mult $mult add $add top of $i")
                assertEquals(i * lh - a, l.getLineBaseline(i), "mult $mult add $add baseline of $i (extra goes below)")
                assertEquals(d + extra, l.getLineDescent(i))
            }
            assertEquals(l.lineCount * lh, l.height)
        }
    }

    @Test fun spansChangeLineMetricsAndWidths() {
        val plain = layout("Big and small", 600)
        val s = SpannableStringBuilder("Big and small")
        s.setSpan(RelativeSizeSpan(2f), 0, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val big = layout(s, 600)
        assertTrue(big.height > plain.height * 1.4f, "${big.height} vs ${plain.height}")
        val b = SpannableStringBuilder("Bold words here")
        b.setSpan(StyleSpan(Typeface.BOLD), 0, b.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        assertTrue(layout(b, 600).getLineMax(0) > layout("Bold words here", 600).getLineMax(0))
    }

    // ---- Ellipsis ----

    @Test fun maxLinesWithEndEllipsisCutsTheLastLine() {
        val l = layout(long, 150, maxLines = 2, ellipsize = TextUtils.TruncateAt.END)
        assertEquals(2, l.lineCount)
        assertEquals(0, l.getEllipsisCount(0))
        assertTrue(l.getEllipsisCount(1) > 0, "ellipsis count ${l.getEllipsisCount(1)}")
        assertTrue(l.getEllipsisStart(1) > 0)
        assertEquals(long.length, l.getLineEnd(1), "the last line holds the rest of the text")
        assertEquals(l.getLineEnd(1) - l.getLineStart(1), l.getEllipsisStart(1) + l.getEllipsisCount(1))
        assertTrue(l.getLineMax(1) <= 150.5f, "last line ${l.getLineMax(1)} wide")
        val b = render(l, 150)
        assertTrue(inked(b) > 100)
        // Without an ellipsize the text is only cut.
        val cut = layout(long, 150, maxLines = 2)
        assertEquals(2, cut.lineCount)
        assertEquals(0, cut.getEllipsisCount(1))
        assertTrue(cut.getLineEnd(1) < long.length)
    }

    @Test fun singleLineEllipsisAppliesToAWordThatDoesNotFit() {
        val l = layout("Supercalifragilisticexpialidocious", 120, ellipsize = TextUtils.TruncateAt.END, maxLines = 1)
        assertEquals(1, l.lineCount)
        assertTrue(l.getEllipsisCount(0) > 0)
        assertTrue(l.getLineMax(0) <= 120.5f)
        // Text that fits is left alone.
        val fit = layout("short", 300, ellipsize = TextUtils.TruncateAt.END, maxLines = 1)
        assertEquals(0, fit.getEllipsisCount(0))
    }

    // ---- Hit testing ----

    @Test fun offsetForHorizontalRoundTripsPrimaryHorizontal() {
        val text = "hello brave new world of text layout"
        val l = layout(text, 800)
        assertEquals(1, l.lineCount)
        var prev = -1f
        for (k in text.indices) {
            val x = l.getPrimaryHorizontal(k)
            assertTrue(x > prev, "x of $k ($x) grows past $prev")
            prev = x
            assertEquals(k, l.getOffsetForHorizontal(0, x + 0.25f), "offset at x of $k")
        }
        assertEquals(text.length, l.getOffsetForHorizontal(0, 5000f))
        assertEquals(0, l.getOffsetForHorizontal(0, -50f))
    }

    @Test fun offsetRoundTripOnWrappedLines() {
        val l = layout(long, 200)
        for (line in 0 until l.lineCount) {
            val s = l.getLineStart(line)
            val e = if (line == l.lineCount - 1) l.getLineEnd(line) else l.getLineEnd(line) - 1
            for (k in s until e) {
                assertEquals(k, l.getOffsetForHorizontal(line, l.getPrimaryHorizontal(k) + 0.25f), "line $line offset $k")
            }
        }
    }

    @Test fun clickableSpanIsFoundByPosition() {
        val s = SpannableStringBuilder("hello world")
        val span = object : ClickableSpan() { override fun onClick(widget: View) {} }
        s.setSpan(span, 6, 11, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val l = layout(s, 400)
        val m = LinkMovementMethod.getInstance() as LinkMovementMethod
        val inWorld = (l.getPrimaryHorizontal(7) + l.getPrimaryHorizontal(8)) / 2f
        val inHello = (l.getPrimaryHorizontal(1) + l.getPrimaryHorizontal(2)) / 2f
        assertTrue(m.clickableSpanAt(l, s, inWorld, 5f) === span)
        assertNull(m.clickableSpanAt(l, s, inHello, 5f))
        assertNull(m.clickableSpanAt(l, s, 399f, 5f), "right of the text")
        assertNull(m.clickableSpanAt(l, s, inWorld, l.height + 30f), "below the text")
    }

    // ---- Alignment and direction ----

    @Test fun alignmentPlacesTheLine() {
        val normal = layout("short", 400)
        val center = layout("short", 400, align = Layout.Alignment.ALIGN_CENTER)
        val opposite = layout("short", 400, align = Layout.Alignment.ALIGN_OPPOSITE)
        val w = normal.getLineMax(0)
        assertEquals(0f, normal.getLineLeft(0), 0.6f)
        assertEquals((400f - w) / 2f, center.getLineLeft(0), 1f)
        assertEquals(400f, opposite.getLineRight(0), 1f)
        val b = render(opposite, 400)
        val box = inkBounds(b)
        assertTrue(box[0] > 400 - w - 4 && box[2] <= 400, "ink ${box.toList()} for a line ${w} wide at the right")
    }

    @Test fun hebrewParagraphIsRightToLeftAndRightAligned() {
        val hebrew = "\u05e9\u05dc\u05d5\u05dd \u05e2\u05d5\u05dc\u05dd"
        val l = layout(hebrew, 400)
        assertEquals(Layout.DIR_RIGHT_TO_LEFT, l.getParagraphDirection(0))
        assertEquals(1, l.lineCount)
        assertEquals(400f, l.getLineRight(0), 1f)
        assertTrue(l.getLineLeft(0) > 200f, "left ${l.getLineLeft(0)}")
        assertEquals(1, layout("hello", 400).getParagraphDirection(0))
        val b = render(l, 400)
        val box = inkBounds(b)
        assertTrue(box[2] >= 0, "the Hebrew drew something")
        assertTrue(box[0] >= l.getLineLeft(0).toInt() - 3, "ink starts at ${box[0]}, line at ${l.getLineLeft(0)}")
        assertTrue(box[2] <= 400)
        assertTrue(box[2] > 380, "ink reaches the right edge: ${box[2]}")
        // The first logical character sits at the right end.
        assertTrue(l.getPrimaryHorizontal(0) > l.getPrimaryHorizontal(hebrew.length - 1))
        // A wrapped Hebrew paragraph: every line hugs the right.
        val many = layout((hebrew + " ").repeat(8).trim(), 200)
        assertTrue(many.lineCount > 1)
        for (i in 0 until many.lineCount) assertEquals(200f, many.getLineRight(i), 1.5f, "line $i")
    }

    @Test fun mixedParagraphsEachTakeTheirOwnDirection() {
        val l = layout("hello\n\u05e9\u05dc\u05d5\u05dd", 300)
        assertEquals(2, l.lineCount)
        assertEquals(Layout.DIR_LEFT_TO_RIGHT, l.getParagraphDirection(0))
        assertEquals(Layout.DIR_RIGHT_TO_LEFT, l.getParagraphDirection(1))
    }

    // ---- Drawing ----

    @Test fun foregroundColorSpanChangesThePixels() {
        val s = SpannableStringBuilder("HHHHHHHH")
        s.setSpan(ForegroundColorSpan(Color.RED), 0, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val l = layout(s, 400, paint(24f, Color.BLUE))
        val b = render(l, 400)
        val cut = l.getPrimaryHorizontal(4).toInt()
        assertTrue(count(b, 0, cut - 1, ::isRed) > 20, "red left of $cut")
        assertEquals(0, count(b, cut + 1, 400, ::isRed), "no red right of the span")
        assertTrue(count(b, cut + 1, 400, ::isBlue) > 20, "blue right of the span")
        assertEquals(0, count(b, 0, cut - 1, ::isBlue), "no blue inside the span")
    }

    @Test fun layoutFollowsThePaintItWasMadeWith() {
        val p = paint(24f, Color.BLUE)
        val l = layout("HHHH", 200, p)
        assertTrue(count(render(l, 200), 0, 200, ::isBlue) > 10)
        l.paint.color = Color.RED
        val b = render(l, 200)
        assertTrue(count(b, 0, 200, ::isRed) > 10)
        assertEquals(0, count(b, 0, 200, ::isBlue))
    }

    @Test fun superscriptRaisesTheGlyphs() {
        val p = paint(24f)
        val plain = layout("x2", 200, p)
        val s = SpannableStringBuilder("x2")
        s.setSpan(SuperscriptSpan(), 1, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val sup = layout(s, 200, p)
        val a = inkBounds(render(plain, 200, 60))
        val b = inkBounds(render(sup, 200, 60))
        assertTrue(b[1] < a[1] - 2, "superscript top ${b[1]} above plain ${a[1]}")
    }

    @Test fun underlineAndBackgroundDraw() {
        val s = SpannableStringBuilder("HHHH")
        s.setSpan(android.text.style.BackgroundColorSpan(Color.RED), 0, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val b = render(layout(s, 200, paint(24f, Color.BLUE)), 200)
        assertTrue(count(b, 0, 200, ::isRed) > 400)
        val u = SpannableStringBuilder("HHHH")
        u.setSpan(android.text.style.UnderlineSpan(), 0, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val ub = render(layout(u, 200, paint(24f, Color.BLUE)), 200)
        val pb = render(layout("HHHH", 200, paint(24f, Color.BLUE)), 200)
        assertTrue(inked(ub) > inked(pb) + 20)
    }

    // ---- Paragraph spans ----

    private class Margin(private val first: Int, private val rest: Int) : LeadingMarginSpan {
        val drawn = ArrayList<String>()
        override fun getLeadingMargin(first: Boolean) = if (first) this.first else rest
        override fun drawLeadingMargin(c: Canvas, p: Paint, x: Int, dir: Int, top: Int, baseline: Int, bottom: Int,
            text: CharSequence, start: Int, end: Int, first: Boolean, layout: Layout?) { drawn.add("$x,$dir,$top,$baseline,$bottom,$start,$end,$first") }
    }

    @Test fun leadingMarginNarrowsAndOffsetsTheLines() {
        val s = SpannableStringBuilder(long)
        val m = Margin(60, 20)
        s.setSpan(m, 0, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val l = layout(s, 260)
        assertTrue(l.lineCount > 2)
        assertEquals(60f, l.getLineLeft(0), 0.6f)
        for (i in 1 until l.lineCount) assertEquals(20f, l.getLineLeft(i), 0.6f)
        assertTrue(l.getLineRight(0) <= 260.5f)
        for (i in 0 until l.lineCount) assertTrue(l.getLineRight(i) <= 260.5f, "line $i")
        render(l)
        assertEquals(l.lineCount, m.drawn.size)
        val first = m.drawn[0].split(',')
        assertEquals("0", first[0])
        assertEquals("1", first[1])
        assertEquals("true", first[7])
        assertEquals(l.getLineBaseline(0).toString(), first[3])
        assertEquals("false", m.drawn[1].split(',')[7])
        // The standard span reports its margins.
        assertEquals(30, LeadingMarginSpan.Standard(30, 10).getLeadingMargin(true))
        assertEquals(10, LeadingMarginSpan.Standard(30, 10).getLeadingMargin(false))
        assertEquals(7, LeadingMarginSpan.Standard(7).getLeadingMargin(false))
    }

    @Test fun lineBackgroundSpanIsCalledForEachLineOfItsRange() {
        val calls = ArrayList<IntArray>()
        val span = object : LineBackgroundSpan {
            override fun drawBackground(canvas: Canvas, paint: Paint, left: Int, right: Int, top: Int, baseline: Int, bottom: Int,
                text: CharSequence, start: Int, end: Int, lineNumber: Int) { calls.add(intArrayOf(left, right, top, baseline, bottom, start, end, lineNumber)) }
        }
        val s = SpannableStringBuilder(long)
        s.setSpan(span, 0, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val l = layout(s, 200)
        render(l)
        assertEquals(l.lineCount, calls.size)
        for ((i, c) in calls.withIndex()) {
            assertEquals(0, c[0]); assertEquals(200, c[1])
            assertEquals(l.getLineTop(i), c[2]); assertEquals(l.getLineBaseline(i), c[3]); assertEquals(l.getLineBottom(i), c[4])
            assertEquals(l.getLineStart(i), c[5]); assertEquals(l.getLineEnd(i), c[6]); assertEquals(i, c[7])
        }
    }

    @Test fun lineBackgroundSpanReachesAnEmptyLine() {
        var hit = -1
        val span = object : LineBackgroundSpan {
            override fun drawBackground(canvas: Canvas, paint: Paint, left: Int, right: Int, top: Int, baseline: Int, bottom: Int,
                text: CharSequence, start: Int, end: Int, lineNumber: Int) { hit = lineNumber }
        }
        val s = SpannableStringBuilder("a\n\nb")
        s.setSpan(span, 2, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val l = layout(s, 100)
        assertEquals(3, l.lineCount)
        render(l)
        assertEquals(1, hit)
    }

    // ---- Widths ----

    @Test fun desiredWidthMatchesMeasureText() {
        val p = paint()
        val w = Layout.getDesiredWidth("hello world", p)
        assertEquals(p.measureText("hello world"), w, 1.5f)
        assertEquals(0f, Layout.getDesiredWidth("", p))
        val two = Layout.getDesiredWidth("hi\nhello world and more", p)
        assertTrue(two > w)
        assertNotNull(Layout.Alignment.valueOf("ALIGN_CENTER"))
        assertTrue(abs(layout("hello world", 600).getLineMax(0) - w) < 1.5f)
    }
}
