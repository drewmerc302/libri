package android.text

import android.graphics.Paint

/** A Paint with the extra state spans work through: link color, background, baseline shift, density. */
open class TextPaint : Paint {
    var bgColor: Int = 0
    var baselineShift: Int = 0
    var linkColor: Int = 0
    var drawableState: IntArray? = null
    var density: Float = 1.0f
    var underlineColor: Int = 0
    var underlineThickness: Float = 0f

    constructor() : super()
    constructor(flags: Int) : super(flags)
    constructor(p: Paint) : super() {
        set(p)
        if (p is TextPaint) copyExtras(p)
    }

    /** Copies every field of `tp`, the TextPaint ones too. */
    fun set(tp: TextPaint) {
        set(tp as Paint)
        copyExtras(tp)
    }

    private fun copyExtras(tp: TextPaint) {
        bgColor = tp.bgColor
        baselineShift = tp.baselineShift
        linkColor = tp.linkColor
        drawableState = tp.drawableState
        density = tp.density
        underlineColor = tp.underlineColor
        underlineThickness = tp.underlineThickness
    }

    fun setUnderlineText(color: Int, thickness: Float) {
        underlineColor = color
        underlineThickness = thickness
    }
}
