package droid

import android.graphics.Paint
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class TextUtilsTest {
    private fun paint() = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 20f }
    private val sentence = "The quick brown fox jumps over the lazy dog"

    /** The kit's keys scale their words to fill the key exactly; the result must not then be cut (the "Downlo..." and "Not n..." buttons). */
    @Test fun ellipsizeKeepsATextScaledToFillItsRoom() {
        val assets = android.content.res.AssetManager(Repo.assets)
        val face = android.graphics.Typeface.Builder(assets, "fonts/Literata.ttf").setFontVariationSettings("'wght' 500").build()!!
        for (text in listOf("Not now", "Download")) for (size in listOf(15f, 17f, 30f, 31.5f, 34f, 36f)) {
            val p = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { typeface = face; textSize = size }
            val room = (p.measureText(text) + 56f).toInt() - 56f
            p.textSize = size * (room / p.measureText(text))
            assertEquals(text, TextUtils.ellipsize(text, TextPaint(p), room, TextUtils.TruncateAt.END).toString(), "$text at $size")
        }
        // Over by a visible amount still cuts.
        val p = paint()
        assertTrue(TextUtils.ellipsize(sentence, p, p.measureText(sentence) - 0.5f, TextUtils.TruncateAt.END).toString().endsWith("…"))
    }

    @Test fun ellipsizeLeavesATextThatFitsAlone() {
        val p = paint()
        val w = p.measureText(sentence)
        assertSame(sentence, TextUtils.ellipsize(sentence, p, w + 1f, TextUtils.TruncateAt.END))
        assertEquals("", TextUtils.ellipsize("", p, 10f, TextUtils.TruncateAt.END))
    }

    @Test fun ellipsizeEndCutsToTheAvailableWidth() {
        val p = paint()
        val avail = 150f
        val out = TextUtils.ellipsize(sentence, p, avail, TextUtils.TruncateAt.END).toString()
        assertTrue(out.endsWith("\u2026"), out)
        assertTrue(out.length < sentence.length)
        assertTrue(p.measureText(out) <= avail + 0.5f, "${p.measureText(out)} wide")
        assertTrue(sentence.startsWith(out.dropLast(1)))
        // One more character would not have fit.
        val longer = sentence.substring(0, out.length) + "\u2026"
        assertTrue(p.measureText(longer) > avail)
    }

    @Test fun ellipsizeStartAndMiddle() {
        val p = paint()
        val start = TextUtils.ellipsize(sentence, p, 150f, TextUtils.TruncateAt.START).toString()
        assertTrue(start.startsWith("\u2026") && sentence.endsWith(start.drop(1)), start)
        assertTrue(p.measureText(start) <= 150.5f)
        val mid = TextUtils.ellipsize(sentence, p, 150f, TextUtils.TruncateAt.MIDDLE).toString()
        val at = mid.indexOf('\u2026')
        assertTrue(at > 0 && at < mid.length - 1, mid)
        assertTrue(sentence.startsWith(mid.substring(0, at)) && sentence.endsWith(mid.substring(at + 1)))
        assertTrue(p.measureText(mid) <= 150.5f)
    }

    @Test fun ellipsizeWithNoRoomIsEmpty() {
        assertEquals("", TextUtils.ellipsize(sentence, paint(), 3f, TextUtils.TruncateAt.END))
    }

    @Test fun ellipsizeKeepsSpans() {
        val s = SpannableStringBuilder(sentence)
        s.setSpan(ForegroundColorSpan(1), 0, 9, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val out = TextUtils.ellipsize(s, paint(), 150f, TextUtils.TruncateAt.END)
        assertTrue(out is Spanned)
        assertEquals(1, (out as Spanned).getSpans(0, out.length, ForegroundColorSpan::class.java).size)
    }

    @Test fun smallHelpers() {
        assertTrue(TextUtils.isEmpty(null)); assertTrue(TextUtils.isEmpty("")); assertTrue(!TextUtils.isEmpty(" "))
        assertTrue(TextUtils.equals("ab", SpannableStringBuilder("ab"))); assertTrue(!TextUtils.equals("ab", "ac")); assertTrue(TextUtils.equals(null, null))
        assertEquals(3, TextUtils.getTrimmedLength("  abc \n"))
        assertEquals(0, TextUtils.getTrimmedLength("   "))
        assertEquals("a, b, c", TextUtils.join(", ", listOf("a", "b", "c")))
        assertEquals("1-2", TextUtils.join("-", arrayOf(1, 2)))
        assertEquals("&lt;a href=&quot;x&quot;&gt;Tom &amp; Jerry&#39;s&lt;/a&gt;", TextUtils.htmlEncode("<a href=\"x\">Tom & Jerry's</a>"))
    }

    @Test fun inputTypeConstants() {
        assertEquals(1, InputType.TYPE_CLASS_TEXT)
        assertEquals(0x00084001, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
    }

    @Test fun textPaintCopiesItsExtras() {
        val a = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 33f; bgColor = 5; baselineShift = -4; linkColor = 7; density = 2f }
        val b = TextPaint(a)
        assertEquals(33f, b.textSize); assertEquals(5, b.bgColor); assertEquals(-4, b.baselineShift); assertEquals(7, b.linkColor); assertEquals(2f, b.density)
        val c = TextPaint()
        c.set(a)
        assertEquals(5, c.bgColor); assertEquals(33f, c.textSize)
    }
}
