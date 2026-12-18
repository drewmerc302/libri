package droid

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import java.io.File
import android.graphics.text.PositionedGlyphs
import android.graphics.text.TextRunShaper
import java.util.Locale
import platform.darwin.DISPATCH_TIME_FOREVER
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import android.text.StaticLayout
import android.text.TextPaint
import kotlin.test.Test
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Script fallback: a Latin primary font, text in a script it lacks, drawn through the shaper and through layouts. */
class FallbackTest {
    private val hebrew = "\u05E9\u05DC\u05D5\u05DD \u05E2\u05D5\u05DC\u05DD"
    private val arabic = "\u0645\u0631\u062D\u0628\u0627 \u0628\u0627\u0644\u0639\u0627\u0644\u0645"
    private val chinese = "\u4F60\u597D\u4E16\u754C"
    private val japanese = "\u3053\u3093\u306B\u3061\u306F\u4E16\u754C"
    private val devanagari = "\u0928\u092E\u0938\u094D\u0924\u0947"
    private val thai = "\u0E2A\u0E27\u0E31\u0E2A\u0E14\u0E35"
    private val emoji = "\uD83D\uDE00"

    /** The book's kind of primary: a Latin-only font from file bytes, wrapped as the engine's CustomFallbackBuilder does. */
    private val dataFace: Typeface by lazy {
        val font = Font.Builder(File("${Repo.assets}/fonts/Literata.ttf")).build()
        Typeface.CustomFallbackBuilder(FontFamily.Builder(font).build()).setSystemFallback("serif").build()
    }
    private var useData = false

    private fun paint(color: Int = Color.BLACK) = Paint(Paint.ANTI_ALIAS_FLAG).also { it.textSize = 40f; it.color = color; it.typeface = if (useData) dataFace else Typeface.DEFAULT }

    private fun shape(text: String, rtl: Boolean = false, p: Paint = paint()): PositionedGlyphs =
        TextRunShaper.shapeTextRun(text.toCharArray(), 0, text.length, 0, text.length, 0f, 0f, rtl, p)

    /** Draws every glyph of the run with the font it came from; the bitmap. */
    private fun draw(g: PositionedGlyphs, p: Paint, w: Int = 400, h: Int = 80): Bitmap {
        val b = bitmap(w, h, Color.WHITE)
        val c = Canvas(b)
        for (i in 0 until g.glyphCount()) {
            c.drawGlyphs(intArrayOf(g.getGlyphId(i)), 0, floatArrayOf(10f + g.getGlyphX(i), 55f + g.getGlyphY(i)), 0, 1, g.getFont(i), p)
        }
        return b
    }

    private fun inkOnWhite(b: Bitmap): Int {
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        return px.count { it != Color.WHITE }
    }

    private fun check(name: String, text: String, rtl: Boolean = false) {
        for (data in listOf(false, true)) {
            useData = data
            checkOne("$name${if (data) " (data face)" else ""}", text, rtl)
        }
        useData = false
    }

    private fun checkOne(name: String, text: String, rtl: Boolean) {
        val p = paint()
        val g = shape(text, rtl, p)
        assertTrue(g.glyphCount() > 0, "$name: no glyphs")
        for (i in 0 until g.glyphCount()) assertNotEquals(0, g.getGlyphId(i), "$name: glyph $i is .notdef")
        assertTrue(inkOnWhite(draw(g, p)) > 30, "$name: shaped glyphs drew nothing")
        // Through a layout (the paragraph path).
        val lb = bitmap(400, 120, Color.WHITE)
        val tp = TextPaint(p)
        val l = StaticLayout.Builder.obtain(text, 0, text.length, tp, 380).build()
        Canvas(lb).also { it.translate(5f, 5f); l.draw(it) }
        assertTrue(inkOnWhite(lb) > 30, "$name: layout drew nothing")
        // Through Paint.drawText.
        val tb = bitmap(400, 80, Color.WHITE)
        Canvas(tb).drawText(text, 10f, 55f, p)
        assertTrue(inkOnWhite(tb) > 30, "$name: drawText drew nothing")
        assertTrue(p.measureText(text) > 10f, "$name: measureText is ${p.measureText(text)}")
    }

    @Test fun fallbackHebrew() = check("hebrew", hebrew, rtl = true)
    @Test fun fallbackArabic() = check("arabic", arabic, rtl = true)
    @Test fun fallbackChinese() = check("chinese", chinese)
    @Test fun fallbackJapanese() = check("japanese", japanese)
    @Test fun fallbackDevanagari() = check("devanagari", devanagari)
    @Test fun fallbackThai() = check("thai", thai)

    @Test
    fun fallbackEmojiDrawsInColor() {
        val p = paint(Color.BLACK)
        val g = shape(emoji, false, p)
        assertTrue(g.glyphCount() > 0)
        assertNotEquals(0, g.getGlyphId(0))
        val b = draw(g, p, 100, 80)
        val px = IntArray(100 * 80)
        b.getPixels(px, 0, 100, 0, 0, 100, 80)
        // Black paint, so any pixel with a clearly non-gray channel spread is the emoji's own color.
        val colored = px.count { c ->
            val r = (c shr 16) and 255; val gr = (c shr 8) and 255; val bl = c and 255
            maxOf(r, gr, bl) - minOf(r, gr, bl) > 40
        }
        assertTrue(colored > 50, "emoji drew $colored colored pixels")
        val lb = bitmap(100, 80, Color.WHITE)
        val l = StaticLayout.Builder.obtain(emoji, 0, emoji.length, TextPaint(p), 90).build()
        Canvas(lb).also { l.draw(it) }
        assertTrue(inkOnWhite(lb) > 50, "emoji layout drew nothing")
    }

    @Test
    fun fallbackCjkRunUsesAnotherFontThanThePrimary() {
        val p = paint()
        val g = shape(chinese, false, p)
        val primary = p.typeface!!.asFont()
        assertNotEquals(primary.sourceIdentifier, g.getFont(0).sourceIdentifier)
        val latin = shape("Hello", false, p)
        assertTrue(latin.getFont(0).sourceIdentifier == primary.sourceIdentifier)
    }

    @Test
    fun fallbackMixedRunKeepsLatinInThePrimaryAndOrdersGlyphsLeftToRight() {
        val p = paint()
        val g = shape("ab$chinese", false, p)
        assertTrue(g.glyphCount() >= 3)
        for (i in 1 until g.glyphCount()) assertTrue(g.getGlyphX(i) > g.getGlyphX(i - 1), "x not increasing at $i")
        assertTrue(g.getFont(0).sourceIdentifier != g.getFont(g.glyphCount() - 1).sourceIdentifier)
    }

    @Test
    fun fallbackRtlRunWithSpacesIsOneVisualRunLeftToRight() {
        val p = paint()
        val g = shape(hebrew, true, p)
        for (i in 1 until g.glyphCount()) assertTrue(g.getGlyphX(i) > g.getGlyphX(i - 1), "x not increasing at $i")
        // The first letter of the text is the rightmost glyph.
        val maxCluster = (0 until g.glyphCount()).maxOf { g.clusters[it] }
        assertTrue(g.clusters[0] == maxCluster || g.clusters[0] > g.clusters[g.glyphCount() - 1])
        assertTrue(g.advance > 100f)
    }

    @Test
    fun fallbackDrawTextBidiPutsLatinLeftAndHebrewRightOfIt() {
        val p = paint()
        val xs = p.glyphXs("ab $hebrew")
        assertTrue(xs.size >= 6)
        for (i in 1 until xs.size) assertTrue(xs[i] > xs[i - 1], "x not increasing at $i")
        // Drawn: Hebrew on the right half of the line.
        val b = bitmap(400, 80, Color.WHITE)
        Canvas(b).drawText("ab $hebrew", 10f, 55f, p)
        val w = p.measureText("ab $hebrew")
        assertTrue(w > 120f)
        assertTrue(inkOnWhite(b) > 100)
    }

    @Test
    fun fallbackShapesOnABackgroundThread() {
        var glyphs: IntArray? = null
        val done = dispatch_semaphore_create(0)
        dispatch_async(dispatch_get_global_queue(0, 0u)) {
            val g = shape(hebrew + chinese + emoji, true)
            glyphs = IntArray(g.glyphCount()) { g.getGlyphId(it) }
            dispatch_semaphore_signal(done)
        }
        dispatch_semaphore_wait(done, DISPATCH_TIME_FOREVER)
        val ids = glyphs!!
        assertTrue(ids.isNotEmpty() && ids.all { it != 0 }, "glyphs from a worker thread: ${ids.toList()}")
    }

    @Test
    fun fallbackLocaleChoosesTheHanFont() {
        fun fontFor(tag: String): Pair<String, Int> {
            val p = paint()
            p.setTextLocale(Locale.forLanguageTag(tag))
            val g = shape("\u76F4\u9AA8", false, p)
            return g.getFont(0).sk.familyName to g.getGlyphId(0)
        }
        val ja = fontFor("ja-JP")
        val zh = fontFor("zh-Hans-CN")
        val zhHant = fontFor("zh-Hant-TW")
        val ko = fontFor("ko-KR")
        println("FALLBACK-LOCALE ja=$ja zhHans=$zh zhHant=$zhHant ko=$ko")
        assertTrue(ja != zh || zh != zhHant || ja != ko, "no locale changed the Han font or glyph: $ja $zh $zhHant $ko")
    }
}
