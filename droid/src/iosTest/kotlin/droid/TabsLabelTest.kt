package droid

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The library's tab labels (kit/Bars.kt ShelfTabs): upper-case words in a paint with letterSpacing 0.14 (em). */
class TabsLabelTest {
    private fun tabPaint(spacing: Float) = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textSize = 33f
        letterSpacing = spacing
        color = Color.BLACK
    }

    private val label = "READING"

    @Test
    fun tabsGlyphPositionsIncreaseWithTheLetterSpacingAdded() {
        val plain = tabPaint(0f)
        val spaced = tabPaint(0.14f)
        val a = plain.glyphXs(label)
        val b = spaced.glyphXs(label)
        assertEquals(label.length, b.size)
        for (i in 1 until b.size) {
            assertTrue(b[i] > b[i - 1], "x[$i]=${b[i]} does not pass x[${i - 1}]=${b[i - 1]}")
            val adv = b[i] - b[i - 1]
            assertTrue(adv > spaced.textSize * 0.3f && adv < spaced.textSize * 1.3f, "advance $adv of letter ${i - 1} is not a letter's width")
            // Android: letterSpacing is em, added after each glyph.
            assertEquals(a[i] - a[i - 1] + 0.14f * spaced.textSize, adv, 0.05f)
        }
    }

    @Test
    fun tabsMeasureMatchesTheSpacingAndTheInkSpansIt() {
        val plain = tabPaint(0f)
        val spaced = tabPaint(0.14f)
        val w0 = plain.measureText(label)
        val w1 = spaced.measureText(label)
        assertEquals(w0 + 0.14f * spaced.textSize * label.length, w1, 0.05f)
        val b = bitmap(400, 80, Color.WHITE)
        Canvas(b).drawText(label, 10f, 55f, spaced)
        val px = IntArray(400 * 80)
        b.getPixels(px, 0, 400, 0, 0, 400, 80)
        var minX = 400; var maxX = 0
        for (y in 0 until 80) for (x in 0 until 400) if (px[y * 400 + x] != Color.WHITE) { minX = minOf(minX, x); maxX = maxOf(maxX, x) }
        // Letters spread across the word, not stacked at its start.
        assertTrue(maxX - minX > w1 * 0.85f, "ink spans ${maxX - minX}, the word is $w1 wide")
        // And the app's centering: width without the trailing spacing.
        assertTrue(abs((maxX - minX) - (w1 - 0.14f * spaced.textSize)) < spaced.textSize * 0.4f)
    }
}
