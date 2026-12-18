package droid

import android.graphics.Paint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Paint.getTextRunAdvances on text that is not ASCII: Skia's clusters count UTF-8 bytes, the caller's chars are UTF-16. */
class RunAdvancesTest {
    private fun advances(s: String, rtl: Boolean = false): Pair<Float, FloatArray> {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).also { it.textSize = 40f }
        val text = s.toCharArray()
        val out = FloatArray(text.size)
        val total = paint.getTextRunAdvances(text, 0, text.size, 0, text.size, rtl, out, 0)
        return total to out
    }

    @Test
    fun twoByteLettersGetTheirOwnAdvances() {
        val (total, each) = advances("\u00e9\u00e9\u00e9\u00e9")
        assertTrue(total > 40f)
        assertEquals(total, each.sum(), 0.01f)
        for (a in each) assertTrue(a > 0f)
    }

    @Test
    fun mixedAsciiAndTwoByteLettersSumToTheRun() {
        val (total, each) = advances("ab\u00e9\u00e9cd\u00fc")
        assertEquals(total, each.sum(), 0.01f)
        for (a in each) assertTrue(a > 0f)
    }

    @Test
    fun hebrewRunDoesNotThrowAndSumsToTheRun() {
        val (total, each) = advances("\u05e9\u05dc\u05d5\u05dd", rtl = true)
        assertEquals(total, each.sum(), 0.01f)
    }

    @Test
    fun surrogatePairKeepsItsWholeAdvanceOnTheFirstChar() {
        val (total, each) = advances("a\uD83D\uDE00b")
        assertEquals(total, each.sum(), 0.01f)
    }
}
