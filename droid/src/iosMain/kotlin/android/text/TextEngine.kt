package android.text

import android.text.style.CharacterStyle
import kotlin.math.max
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.paragraph.Alignment as SkAlignment
import org.jetbrains.skia.paragraph.DecorationLineStyle
import org.jetbrains.skia.paragraph.DecorationStyle
import org.jetbrains.skia.paragraph.Direction
import org.jetbrains.skia.paragraph.FontCollection
import org.jetbrains.skia.paragraph.Paragraph
import org.jetbrains.skia.paragraph.ParagraphBuilder
import org.jetbrains.skia.paragraph.ParagraphStyle as SkParagraphStyle
import org.jetbrains.skia.paragraph.TextStyle
import org.jetbrains.skia.paragraph.TypefaceFontProvider

/** A stretch of text drawn with one paint (the layout's paint with the spans over it applied). */
internal class Run(val start: Int, val end: Int, val paint: TextPaint)

/** The Skia paragraph side of the text layer: font collection, run and style building, line breaking. */
internal object TextEngine {
    private val provider = TypefaceFontProvider()

    /** droid's own typefaces first (registered under generated family names), the system's as fallback. */
    val fonts: FontCollection = FontCollection().also {
        it.setAssetFontManager(provider)
        it.setDefaultFontManager(FontMgr.default)
    }

    private val aliases = HashMap<Int, String>()

    private fun alias(tf: org.jetbrains.skia.Typeface): String = aliases.getOrPut(tf.uniqueId) {
        val a = "droid-text-${tf.uniqueId}"
        provider.registerTypeface(tf, a)
        a
    }

    /** The paint's text half as a Skia text style. */
    fun textStyle(tp: TextPaint): TextStyle {
        val font = tp.skFont()
        val tf = font.typeface
        val st = TextStyle()
        st.color = tp.color
        st.fontSize = max(tp.textSize, 0.01f)
        tp.textLocale.toString().replace('_', '-').takeIf { it.isNotEmpty() }?.let { st.locale = it }
        if (tf != null) {
            st.fontFamilies = arrayOf(alias(tf))
            st.fontStyle = tf.fontStyle
        }
        if (tp.letterSpacing != 0f) st.letterSpacing = tp.letterSpacing * tp.textSize
        if (tp.wordSpacing != 0f) st.wordSpacing = tp.wordSpacing
        if (tp.isUnderlineText || tp.isStrikeThruText) {
            st.decorationStyle = DecorationStyle(tp.isUnderlineText, false, tp.isStrikeThruText, true, tp.color, DecorationLineStyle.SOLID, 1f)
        }
        if (tp.bgColor != 0) st.background = org.jetbrains.skia.Paint().also { it.color = tp.bgColor }
        // Skia and Android agree: a negative baselineShift raises the text.
        if (tp.baselineShift != 0) st.baselineShift = tp.baselineShift.toFloat()
        tp.fontFeatureSettings?.let { s -> android.graphics.Paint.parseFeatures(s)?.let { st.addFontFeatures(it) } }
        return st
    }

    /** The paint for each stretch of `text[s, e)`: the base paint, spans applied in their order. */
    fun runs(text: CharSequence, s: Int, e: Int, base: TextPaint): List<Run> {
        if (s >= e) return emptyList()
        if (text !is Spanned) return listOf(Run(s, e, base))
        val out = ArrayList<Run>()
        var i = s
        while (i < e) {
            var next = text.nextSpanTransition(i, e, CharacterStyle::class.java)
            if (next <= i || next > e) next = e
            val spans = text.getSpans(i, next, CharacterStyle::class.java)
            if (spans.isEmpty()) {
                out.add(Run(i, next, base))
            } else {
                val tp = TextPaint(base)
                for (sp in spans) sp.updateDrawState(tp)
                out.add(Run(i, next, tp))
            }
            i = next
        }
        return out
    }

    /** A Skia paragraph of `text[s, e)` (then `tail`, in the last run's style), one direction, one alignment. */
    fun build(text: CharSequence, s: Int, e: Int, base: TextPaint, rtl: Boolean, align: SkAlignment, tail: String? = null): Paragraph {
        val ps = SkParagraphStyle()
        ps.direction = if (rtl) Direction.RTL else Direction.LTR
        ps.alignment = align
        ps.textStyle = textStyle(base)
        val b = ParagraphBuilder(ps, fonts)
        val rs = runs(text, s, e, base)
        for (r in rs) {
            b.pushStyle(textStyle(r.paint))
            b.addText(text.subSequence(r.start, r.end).toString())
            b.popStyle()
        }
        if (tail != null) {
            b.pushStyle(textStyle(rs.lastOrNull()?.paint ?: base))
            b.addText(tail)
            b.popStyle()
        }
        return b.build()
    }

    /** Exclusive end offsets of the lines `text[cs, ce)` breaks into at `width`; the last is `ce`. */
    fun breakLines(text: CharSequence, cs: Int, ce: Int, base: TextPaint, rtl: Boolean, width: Float, balanced: Boolean): IntArray {
        if (cs >= ce) return intArrayOf(ce)
        val w = max(width, 1f)
        val p = build(text, cs, ce, base, rtl, SkAlignment.LEFT)
        p.layout(w)
        var ends = endsOf(p, cs, ce)
        if (balanced && ends.size > 1) {
            val n = ends.size
            var lo = max(1f, p.minIntrinsicWidth)
            var hi = w
            if (lo < hi) {
                repeat(14) {
                    val mid = (lo + hi) / 2f
                    p.layout(mid)
                    if (p.lineNumber <= n) hi = mid else lo = mid
                }
                p.layout(hi)
                ends = endsOf(p, cs, ce)
            }
        }
        return ends
    }

    private fun endsOf(p: Paragraph, cs: Int, ce: Int): IntArray {
        val lm = p.lineMetrics
        if (lm.isEmpty()) return intArrayOf(ce)
        val out = IntArray(lm.size)
        var prev = cs
        for (i in lm.indices) {
            var e = cs + lm[i].endIndex
            if (e <= prev) e = if (i == lm.lastIndex) ce else prev + 1
            if (e > ce) e = ce
            out[i] = e
            prev = e
        }
        out[out.lastIndex] = ce
        return out
    }

    /** Changes when anything a paragraph is built from in the paint changes. */
    fun paintKey(p: TextPaint): Int {
        var h = p.color
        h = h * 31 + (p.typeface?.hashCode() ?: 0)
        h = h * 31 + p.textSize.toBits()
        h = h * 31 + p.flags
        h = h * 31 + p.letterSpacing.toBits()
        h = h * 31 + p.wordSpacing.toBits()
        h = h * 31 + (p.fontVariationSettings?.hashCode() ?: 0)
        h = h * 31 + (p.fontFeatureSettings?.hashCode() ?: 0)
        h = h * 31 + p.bgColor
        h = h * 31 + p.baselineShift
        return h
    }

    // ---- Direction ----

    fun isStrongRtl(cp: Int): Boolean =
        cp in 0x0590..0x08FF || cp in 0xFB1D..0xFDFF || cp in 0xFE70..0xFEFF || cp in 0x10800..0x10FFF || cp in 0x1E800..0x1EFFF

    fun isStrongLtr(c: Char): Boolean = c.isLetter() && !isStrongRtl(c.code)
}
