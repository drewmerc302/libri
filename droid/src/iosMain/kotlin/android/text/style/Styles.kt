package android.text.style

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.TextPaint
import android.view.View

/** Marker for spans that change how the text looks, not how big it is. */
interface UpdateAppearance

/** Marker for spans that change the text's measure. */
interface UpdateLayout : UpdateAppearance

/** Marker for spans that act on whole paragraphs. */
interface ParagraphStyle

/** A span that changes the paint characters are drawn with. */
abstract class CharacterStyle {
    abstract fun updateDrawState(tp: TextPaint)
    open fun getUnderlying(): CharacterStyle = this
}

/** A character style that changes the size or face, so the line metrics follow it. */
abstract class MetricAffectingSpan : CharacterStyle(), UpdateLayout {
    abstract fun updateMeasureState(textPaint: TextPaint)
}

open class ForegroundColorSpan(private val color: Int) : CharacterStyle(), UpdateAppearance {
    fun getForegroundColor(): Int = color
    override fun updateDrawState(tp: TextPaint) { tp.color = color }
}

open class BackgroundColorSpan(private val color: Int) : CharacterStyle(), UpdateAppearance {
    fun getBackgroundColor(): Int = color
    override fun updateDrawState(tp: TextPaint) { tp.bgColor = color }
}

open class RelativeSizeSpan(private val proportion: Float) : MetricAffectingSpan() {
    fun getSizeChange(): Float = proportion
    override fun updateDrawState(tp: TextPaint) { tp.textSize = tp.textSize * proportion }
    override fun updateMeasureState(textPaint: TextPaint) { textPaint.textSize = textPaint.textSize * proportion }
}

open class AbsoluteSizeSpan(private val size: Int, private val dip: Boolean = false) : MetricAffectingSpan() {
    fun getSize(): Int = size
    fun getDip(): Boolean = dip
    private fun px(tp: TextPaint): Float = if (dip) size * tp.density else size.toFloat()
    override fun updateDrawState(tp: TextPaint) { tp.textSize = px(tp) }
    override fun updateMeasureState(textPaint: TextPaint) { textPaint.textSize = px(textPaint) }
}

open class StyleSpan(private val style: Int) : MetricAffectingSpan() {
    fun getStyle(): Int = style
    override fun updateDrawState(tp: TextPaint) = apply(tp, style)
    override fun updateMeasureState(textPaint: TextPaint) = apply(textPaint, style)

    private companion object {
        fun apply(paint: Paint, style: Int) {
            val old = paint.typeface
            val oldStyle = old?.style ?: 0
            val want = oldStyle or style
            val tf = if (old == null) Typeface.defaultFromStyle(want) else Typeface.create(old, want)
            val fake = want and tf.style.inv()
            if (fake and Typeface.BOLD != 0) paint.isFakeBoldText = true
            if (fake and Typeface.ITALIC != 0) paint.textSkewX = -0.25f
            paint.typeface = tf
        }
    }
}

open class TypefaceSpan private constructor(private val family: String?, private val typeface: Typeface?) : MetricAffectingSpan() {
    constructor(family: String?) : this(family, null)
    constructor(typeface: Typeface) : this(null, typeface)

    fun getFamily(): String? = family
    fun getTypeface(): Typeface? = typeface
    override fun updateDrawState(tp: TextPaint) = apply(tp)
    override fun updateMeasureState(textPaint: TextPaint) = apply(textPaint)

    private fun apply(paint: Paint) {
        val tf = typeface ?: run {
            val oldStyle = paint.typeface?.style ?: 0
            Typeface.create(family, oldStyle)
        }
        val fake = (paint.typeface?.style ?: 0) and tf.style.inv()
        if (fake and Typeface.BOLD != 0) paint.isFakeBoldText = true
        if (fake and Typeface.ITALIC != 0) paint.textSkewX = -0.25f
        paint.typeface = tf
    }
}

open class UnderlineSpan : CharacterStyle(), UpdateAppearance {
    override fun updateDrawState(tp: TextPaint) { tp.isUnderlineText = true }
}

open class StrikethroughSpan : CharacterStyle(), UpdateAppearance {
    override fun updateDrawState(tp: TextPaint) { tp.isStrikeThruText = true }
}

/** Raised text: the baseline moves up by half the ascent (Android's rule). */
open class SuperscriptSpan : MetricAffectingSpan() {
    override fun updateDrawState(tp: TextPaint) { tp.baselineShift += (tp.ascent() / 2).toInt() }
    override fun updateMeasureState(textPaint: TextPaint) { textPaint.baselineShift += (textPaint.ascent() / 2).toInt() }
}

/** Lowered text: the baseline moves down by half the ascent (Android's rule). */
open class SubscriptSpan : MetricAffectingSpan() {
    override fun updateDrawState(tp: TextPaint) { tp.baselineShift -= (tp.ascent() / 2).toInt() }
    override fun updateMeasureState(textPaint: TextPaint) { textPaint.baselineShift -= (textPaint.ascent() / 2).toInt() }
}

/** A span that answers a tap: link color and underline while drawn, [onClick] when tapped. */
abstract class ClickableSpan : CharacterStyle(), UpdateAppearance {
    abstract fun onClick(widget: View)
    override fun updateDrawState(tp: TextPaint) {
        val ds = tp
        ds.color = ds.linkColor
        ds.isUnderlineText = true
    }
}

/** A margin before each line of a paragraph (the first line apart from the rest). */
interface LeadingMarginSpan : ParagraphStyle {
    fun getLeadingMargin(first: Boolean): Int
    fun drawLeadingMargin(
        c: Canvas, p: Paint, x: Int, dir: Int, top: Int, baseline: Int, bottom: Int,
        text: CharSequence, start: Int, end: Int, first: Boolean, layout: Layout?,
    )

    open class Standard(private val first: Int, private val rest: Int) : LeadingMarginSpan {
        constructor(every: Int) : this(every, every)

        override fun getLeadingMargin(first: Boolean): Int = if (first) this.first else rest
        override fun drawLeadingMargin(
            c: Canvas, p: Paint, x: Int, dir: Int, top: Int, baseline: Int, bottom: Int,
            text: CharSequence, start: Int, end: Int, first: Boolean, layout: Layout?,
        ) {}
    }
}

/** Draws behind a line of its paragraph. */
interface LineBackgroundSpan : ParagraphStyle {
    fun drawBackground(
        canvas: Canvas, paint: Paint, left: Int, right: Int, top: Int, baseline: Int, bottom: Int,
        text: CharSequence, start: Int, end: Int, lineNumber: Int,
    )
}
