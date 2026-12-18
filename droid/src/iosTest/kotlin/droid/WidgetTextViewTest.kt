package droid

import android.content.Context
import android.content.DroidContext
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextUtils
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private val EXACTLY = View.MeasureSpec.EXACTLY
private val AT_MOST = View.MeasureSpec.AT_MOST
private val UNSPECIFIED = View.MeasureSpec.UNSPECIFIED
private fun spec(size: Int, mode: Int) = View.MeasureSpec.makeMeasureSpec(size, mode)

class WidgetTextViewTest {
    private val context: Context = DroidContext()
    private val long = "The quick brown fox jumps over the lazy dog and then keeps running through the forest until the night falls."

    private fun label(text: CharSequence, px: Float = 20f): TextView = TextView(context).also {
        it.setTextSize(TypedValue.COMPLEX_UNIT_PX, px)
        it.includeFontPadding = false
        it.setTextColor(Color.BLACK)
        it.text = text
    }

    private fun measureAt(v: View, w: Int, wMode: Int, h: Int, hMode: Int) {
        v.measure(spec(w, wMode), spec(h, hMode))
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
    }

    private fun render(v: View, w: Int = v.width, h: Int = v.height): Bitmap {
        val b = bitmap(w, h)
        v.draw(Canvas(b))
        return b
    }

    private fun bounds(b: Bitmap): IntArray {
        var x0 = Int.MAX_VALUE; var x1 = -1; var y0 = Int.MAX_VALUE; var y1 = -1
        for (y in 0 until b.height) for (x in 0 until b.width) if (b.getPixel(x, y) ushr 24 > 40) {
            if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
        }
        return intArrayOf(x0, y0, x1, y1)
    }

    // ------------------------------------------------------------------------------------------------ measure

    @Test
    fun wrapContentMeasuresToItsText() {
        val tv = label("Hello world")
        measureAt(tv, 1000, AT_MOST, 1000, AT_MOST)
        val ref = StaticLayout.Builder.obtain(tv.text, 0, tv.text.length, tv.paint, 10_000).setIncludePad(false).build()
        assertEquals(ceil(Layout.getDesiredWidth(tv.text, tv.paint)).toInt(), tv.measuredWidth)
        assertEquals(ref.height, tv.measuredHeight)
        assertTrue(tv.measuredWidth in 60..200, "width ${tv.measuredWidth}")
    }

    @Test
    fun paddingAndCompoundDrawablesAddToTheWrapSize() {
        val plain = label("Hello world")
        measureAt(plain, 1000, AT_MOST, 1000, AT_MOST)
        val padded = label("Hello world").also { it.setPadding(5, 7, 9, 11) }
        measureAt(padded, 1000, AT_MOST, 1000, AT_MOST)
        assertEquals(plain.measuredWidth + 14, padded.measuredWidth)
        assertEquals(plain.measuredHeight + 18, padded.measuredHeight)

        val dr = ColorDrawable(Color.RED).also { it.setBounds(0, 0, 20, 20) }
        val withIcon = label("Hello world").also { it.setCompoundDrawables(dr, null, null, null); it.compoundDrawablePadding = 8 }
        measureAt(withIcon, 1000, AT_MOST, 1000, AT_MOST)
        assertEquals(plain.measuredWidth + 28, withIcon.measuredWidth)
        assertEquals(28, withIcon.compoundPaddingLeft)
    }

    @Test
    fun wrapsToTheWidthItIsGiven() {
        val tv = label(long)
        measureAt(tv, 160, EXACTLY, 0, UNSPECIFIED)
        assertEquals(160, tv.measuredWidth)
        val l = tv.layout!!
        assertTrue(l.lineCount >= 4, "lines ${l.lineCount}")
        assertEquals(l.height, tv.measuredHeight)
        for (i in 0 until l.lineCount) assertTrue(l.getLineWidth(i) <= 160f + 0.5f)
    }

    @Test
    fun maxLinesEllipsizesAndCapsTheHeight() {
        val tv = label(long)
        tv.maxLines = 2
        tv.ellipsize = TextUtils.TruncateAt.END
        measureAt(tv, 200, EXACTLY, 1000, AT_MOST)
        val l = tv.layout!!
        assertEquals(2, l.lineCount)
        assertTrue(l.getEllipsisCount(1) > 0, "the last line is cut with an ellipsis")
        assertEquals(l.getLineBottom(1), tv.measuredHeight)
        assertEquals(2, tv.maxLines)
    }

    @Test
    fun maxLinesWithoutEllipsisJustStops() {
        val tv = label(long)
        tv.maxLines = 3
        measureAt(tv, 200, EXACTLY, 1000, AT_MOST)
        assertEquals(3, tv.layout!!.lineCount)
    }

    @Test
    fun minLinesKeepsTheBoxTall() {
        val tv = label("one line")
        val line = tv.lineHeight
        tv.minLines = 3
        measureAt(tv, 300, EXACTLY, 1000, AT_MOST)
        assertTrue(tv.measuredHeight >= 3 * line - 3, "height ${tv.measuredHeight} for 3 lines of $line")
    }

    @Test
    fun singleLineEllipsizesInsteadOfWrapping() {
        val tv = label(long)
        tv.isSingleLine = true
        tv.ellipsize = TextUtils.TruncateAt.END
        measureAt(tv, 180, EXACTLY, 1000, AT_MOST)
        assertEquals(1, tv.layout!!.lineCount)
        assertTrue(tv.layout!!.getEllipsisCount(0) > 0)
        assertTrue(tv.isSingleLine)
    }

    @Test
    fun textSizeUnitsAndLineHeight() {
        val tv = TextView(context)
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
        assertEquals(10f * context.resources.displayMetrics.scaledDensity, tv.textSize)
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, 33f)
        assertEquals(33f, tv.textSize)
        tv.includeFontPadding = false
        tv.lineHeight = 60
        assertEquals(60, tv.lineHeight)
        tv.text = "a\nb"
        measureAt(tv, 500, AT_MOST, 1000, AT_MOST)
        assertTrue(abs(tv.layout!!.height - 120) <= 2, "two lines of the set height, within the text engine's rounding: ${tv.layout!!.height}")
    }

    @Test
    fun aSubclassMayChangeThePaintInOnMeasure() {
        // kit/Label shrinks the paint's size before calling super.onMeasure: the layout has to follow.
        class Fit(c: Context) : TextView(c) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                paint.textSize = 10f
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            }
        }
        val big = label("Hello world", 30f)
        measureAt(big, 1000, AT_MOST, 1000, AT_MOST)
        val fit = Fit(context).also { it.setTextSize(TypedValue.COMPLEX_UNIT_PX, 30f); it.includeFontPadding = false; it.text = "Hello world" }
        measureAt(fit, 1000, AT_MOST, 1000, AT_MOST)
        assertTrue(fit.measuredWidth < big.measuredWidth * 0.5f, "${fit.measuredWidth} vs ${big.measuredWidth}")
        assertTrue(fit.measuredHeight < big.measuredHeight)
    }

    // ------------------------------------------------------------------------------------------------ draw

    @Test
    fun drawsItsTextInItsColor() {
        val tv = label("Hello", 40f).also { it.setTextColor(Color.RED) }
        measureAt(tv, 1000, AT_MOST, 1000, AT_MOST)
        val b = render(tv)
        assertTrue(inked(b) > 100, "pixels drawn: ${inked(b)}")
        var red = 0
        for (y in 0 until b.height) for (x in 0 until b.width) { val c = b.getPixel(x, y); if (Color.alpha(c) > 200 && Color.red(c) > 200 && Color.green(c) < 60) red++ }
        assertTrue(red > 50, "red pixels $red")
        tv.setTextColor(Color.BLUE)
        val b2 = render(tv)
        var blue = 0
        for (y in 0 until b2.height) for (x in 0 until b2.width) { val c = b2.getPixel(x, y); if (Color.alpha(c) > 200 && Color.blue(c) > 200 && Color.red(c) < 60) blue++ }
        assertTrue(blue > 50, "blue pixels after the color changed: $blue")
    }

    @Test
    fun anEmptyTextDrawsNothingAndTheHintDrawsInItsColor() {
        val tv = label("", 40f).also { it.hint = "Hint"; it.setHintTextColor(Color.GREEN) }
        measureAt(tv, 1000, AT_MOST, 1000, AT_MOST)
        assertTrue(tv.measuredWidth > 0, "the hint is wide enough to measure")
        val b = render(tv)
        var green = 0
        for (y in 0 until b.height) for (x in 0 until b.width) { val c = b.getPixel(x, y); if (Color.alpha(c) > 200 && Color.green(c) > 150 && Color.red(c) < 80) green++ }
        assertTrue(green > 30, "hint pixels $green")
        tv.text = "x"
        measureAt(tv, 1000, AT_MOST, 1000, AT_MOST)
        val b2 = render(tv)
        var g2 = 0
        for (y in 0 until b2.height) for (x in 0 until b2.width) { val c = b2.getPixel(x, y); if (Color.green(c) > 150 && Color.red(c) < 80 && Color.alpha(c) > 200) g2++ }
        assertEquals(0, g2, "the hint is gone once there is text")
    }

    @Test
    fun gravityPutsTheTextInsideALargerBox() {
        val tv = label("Hi", 30f).also { it.gravity = Gravity.CENTER }
        measureAt(tv, 300, EXACTLY, 200, EXACTLY)
        val ink = bounds(render(tv))
        assertTrue(abs((ink[0] + ink[2]) / 2 - 150) <= 12, "centered horizontally: ${ink.toList()}")
        assertTrue(abs((ink[1] + ink[3]) / 2 - 100) <= 22, "centered vertically: ${ink.toList()}")

        val end = label("Hi", 30f).also { it.gravity = Gravity.END or Gravity.BOTTOM }
        measureAt(end, 300, EXACTLY, 200, EXACTLY)
        val e = bounds(render(end))
        assertTrue(e[2] > 270 && e[3] > 160, "at the end and the bottom: ${e.toList()}")
    }

    @Test
    fun compoundDrawableIsDrawnBesideTheText() {
        val dr = ColorDrawable(Color.MAGENTA).also { it.setBounds(0, 0, 20, 20) }
        val tv = label("Hi", 30f).also { it.setCompoundDrawables(dr, null, null, null); it.compoundDrawablePadding = 6 }
        measureAt(tv, 200, EXACTLY, 60, EXACTLY)
        val b = render(tv)
        assertEquals(Color.MAGENTA, b.getPixel(10, 30), "the icon is centered vertically in the left slot")
        assertEquals(0, b.getPixel(10, 5) ushr 24, "and only that tall")
    }

    // ------------------------------------------------------------------------------------------------ links

    private fun tap(v: View, x: Float, y: Float): Boolean {
        val down = MotionEvent.obtain(100L, 100L, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(100L, 140L, MotionEvent.ACTION_UP, x, y, 0)
        val a = v.dispatchTouchEvent(down)
        val b = v.dispatchTouchEvent(up)
        return a && b
    }

    @Test
    fun aClickableSpanFiresOnATap() {
        var clicked = 0
        var who: View? = null
        val text = SpannableStringBuilder("tap here now")
        text.setSpan(object : ClickableSpan() {
            override fun onClick(widget: View) { clicked++; who = widget }
        }, 4, 8, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val tv = label(text, 30f).also { it.movementMethod = LinkMovementMethod.getInstance(); it.setPadding(10, 6, 10, 6) }
        measureAt(tv, 400, EXACTLY, 100, EXACTLY)
        val l = tv.layout!!
        val x = tv.totalPaddingLeft + (l.getPrimaryHorizontal(4) + l.getPrimaryHorizontal(8)) / 2f
        val y = tv.totalPaddingTop + (l.getLineTop(0) + l.getLineBottom(0)) / 2f
        assertTrue(tap(tv, x, y), "a tap on the link is taken")
        assertEquals(1, clicked)
        assertEquals(tv, who)

        // Beside the link, and past the text, nothing fires.
        tap(tv, tv.totalPaddingLeft + l.getPrimaryHorizontal(1), y)
        tap(tv, 390f, y)
        tap(tv, x, 95f)
        assertEquals(1, clicked)
        assertNotNull(tv.movementMethod)
        assertTrue(tv.isClickable && tv.isFocusable, "a movement method makes the view take touches, as Android's")
    }

    @Test
    fun aClickableSpanTapIsFoundUnderVerticalGravity() {
        var clicked = 0
        val text = SpannableStringBuilder("link")
        text.setSpan(object : ClickableSpan() { override fun onClick(widget: View) { clicked++ } }, 0, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val tv = label(text, 30f).also { it.movementMethod = LinkMovementMethod.getInstance(); it.gravity = Gravity.CENTER_VERTICAL }
        measureAt(tv, 300, EXACTLY, 200, EXACTLY)
        assertTrue(tap(tv, 20f, 100f))
        assertEquals(1, clicked, "the middle of the box is the middle of the centered text")
        tap(tv, 20f, 5f)
        assertEquals(1, clicked, "the top of the box is above the text")
    }

    @Test
    fun aPlainTextViewDoesNotTakeTouches() {
        val tv = label("plain")
        measureAt(tv, 200, EXACTLY, 50, EXACTLY)
        assertEquals(false, tap(tv, 10f, 10f))
    }

    @Test
    fun buttonIsACenteredClickableTextView() {
        var clicks = 0
        val b = Button(context).also { it.text = "Go"; it.setOnClickListener { clicks++ } }
        assertEquals("android.widget.Button", b.getAccessibilityClassName())
        assertEquals(Gravity.CENTER, b.gravity)
        measureAt(b, 100, EXACTLY, 40, EXACTLY)
        assertTrue(tap(b, 10f, 10f))
        assertEquals(1, clicks)
    }

    @Test
    fun setTextConvertsToASpannableForAMovementMethodAndKeepsSpans() {
        val tv = TextView(context)
        tv.movementMethod = LinkMovementMethod.getInstance()
        tv.setText("plain")
        assertTrue(tv.text is android.text.Spannable)
        assertEquals("plain", tv.text.toString())
        assertEquals(5, tv.length())
    }
}
