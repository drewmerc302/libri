package droid

import android.graphics.Paint
import android.graphics.text.TextRunShaper
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Digits inside right to left text are laid out left to right, and glyph clusters are char indices (not UTF-8 bytes). */
class TextBidiClustersTest {
    private fun paint(size: Float = 40f) = Paint(Paint.ANTI_ALIAS_FLAG).also { it.textSize = size }

    /** The x of the glyph that stands for each char of `text` (the first glyph of its cluster), null for a char with none. */
    private fun xByChar(text: String, paint: Paint = paint()): Array<Float?> {
        val g = TextRunShaper.shapeLine(text, 0f, 0f, paint)
        val out = arrayOfNulls<Float>(text.length)
        for (i in 0 until g.glyphCount()) {
            val c = g.clusters[i]
            if (out[c] == null) out[c] = g.getGlyphX(i)
        }
        return out
    }

    private fun assertLogicalOrderIncreases(text: String, from: Int, to: Int) {
        val xs = xByChar(text)
        for (i in from until to) {
            val a = xs[i]
            val b = xs[i + 1]
            assertTrue(a != null && b != null && b > a, "digit glyphs of \"$text\" must run left to right, char $i at $a, char ${i + 1} at $b")
        }
    }

    @Test fun hebrewWithEuropeanDigitsKeepsTheDigitsLeftToRight() {
        val text = "\u05e9\u05dc\u05d5\u05dd 1948"
        assertLogicalOrderIncreases(text, 5, 8)
        val xs = xByChar(text)
        // The words are right to left, and the number lies to the left of them (they come first in reading order).
        assertTrue(xs[0]!! > xs[3]!!, "Hebrew letters run right to left")
        assertTrue(xs[8]!! < xs[3]!!, "the number is left of the word")
    }

    @Test fun arabicWithArabicIndicDigitsKeepsTheDigitsLeftToRight() {
        val text = "\u0645\u0631\u062d\u0628\u0627 \u0661\u0669\u0664\u0668"
        assertLogicalOrderIncreases(text, 6, 9)
        val xs = xByChar(text)
        assertTrue(xs[0]!! > xs[4]!!, "Arabic letters run right to left")
    }

    @Test fun arabicWithExtendedArabicIndicDigitsAndSeparators() {
        assertLogicalOrderIncreases("\u0645\u0631\u062d\u0628\u0627 \u06f1\u06f9\u06f4\u06f8", 6, 9)
        // A separator between digits stays inside the number: 1,948 and 12:30 and 3.14 each read left to right whole.
        assertLogicalOrderIncreases("\u05e9\u05dc\u05d5\u05dd 1,948", 5, 9)
        assertLogicalOrderIncreases("\u05e9\u05dc\u05d5\u05dd 12:30", 5, 9)
        assertLogicalOrderIncreases("\u05e9\u05dc\u05d5\u05dd 3.14", 5, 8)
        // A percent sign after the digits is part of the number as well.
        assertLogicalOrderIncreases("\u05e9\u05dc\u05d5\u05dd 50%", 5, 7)
    }

    @Test fun lineOfDigitsAfterLatinTextIsUnchanged() {
        assertLogicalOrderIncreases("abc 1948", 4, 7)
        assertLogicalOrderIncreases("1948", 0, 3)
    }

    @Test fun wordSpacingAddsAfterExactlyTheTwoSpacesOfAccentedText() {
        val text = "caf\u00e9 au lait"
        val plain = paint()
        val spaced = paint().also { it.wordSpacing = 10f }
        val a = plain.line(text)
        val b = spaced.line(text)
        assertEquals(a.width + 20f, b.width, 0.01f)
        assertEquals(a.glyphs.glyphCount(), b.glyphs.glyphCount())
        for (i in 0 until a.glyphs.glyphCount()) {
            val c = b.glyphs.clusters[i]
            assertEquals(a.glyphs.clusters[i], c)
            val spacesBefore = text.substring(0, c).count { it == ' ' }
            assertEquals(a.xs[i] + 10f * spacesBefore, b.xs[i], 0.01f, "glyph $i of char $c")
        }
    }

    @Test fun clustersAreCharIndicesAcrossFallbackStretches() {
        val text = "\u00e9 \u65e5\u672c"
        val g = TextRunShaper.shapeLine(text, 0f, 0f, paint())
        val clusters = (0 until g.glyphCount()).map { g.clusters[it] }
        assertEquals(listOf(0, 1, 2, 3), clusters)
    }

    @Test fun advancesAfterNonAsciiTextLandOnTheRightChars() {
        val paint = paint()
        val text = "\u00e9 \u65e5\u672c".toCharArray()
        val each = FloatArray(text.size)
        val total = paint.getTextRunAdvances(text, 0, text.size, 0, text.size, false, each, 0)
        assertEquals(total, each.sum(), 0.01f)
        assertTrue(each[0] > 10f, "e acute ${each[0]}")
        assertTrue(each[1] in 4f..25f, "space ${each[1]}")
        assertTrue(each[2] > 30f && each[3] > 30f, "CJK chars ${each[2]} ${each[3]}")
    }
}
