package android.graphics.drawable

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF

/**
 * A shape filled with a color and edged with a stroke, as Android's GradientDrawable draws its RECTANGLE and OVAL with a
 * solid color: the stroke centered on the bounds' edge inset by half its width, the corners rounded by [cornerRadius].
 * No gradients: the app sets a solid color only.
 */
class GradientDrawable : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var fillColor = 0
    private var strokeColor = 0
    private var strokeWidth = 0
    private var radius = 0f
    private var shapeValue = RECTANGLE
    private var alphaValue = 255
    private val box = RectF()

    fun setColor(argb: Int) { fillColor = argb; invalidateSelf() }
    fun setColor(colors: ColorStateList?) = setColor(colors?.defaultColor ?: 0)
    fun setStroke(width: Int, color: Int) { strokeWidth = width; strokeColor = color; invalidateSelf() }
    fun setStroke(width: Int, colors: ColorStateList?) = setStroke(width, colors?.defaultColor ?: 0)
    var cornerRadius: Float
        get() = radius
        set(value) { radius = value; invalidateSelf() }
    fun setCornerRadius(r: Float) { cornerRadius = r }
    var shape: Int
        get() = shapeValue
        set(value) { shapeValue = value; invalidateSelf() }
    fun setShape(s: Int) { shape = s }

    private fun alphaOf(color: Int): Int = (color and 0x00FFFFFF) or ((((color ushr 24) * alphaValue) / 255) shl 24)

    override fun draw(canvas: Canvas) {
        val b = bounds
        val half = strokeWidth / 2f
        box.set(b.left + half, b.top + half, b.right - half, b.bottom - half)
        if (fillColor ushr 24 != 0) {
            fill.color = alphaOf(fillColor)
            shapeOn(canvas, fill)
        }
        if (strokeWidth > 0 && strokeColor ushr 24 != 0) {
            stroke.color = alphaOf(strokeColor)
            stroke.strokeWidth = strokeWidth.toFloat()
            shapeOn(canvas, stroke)
        }
    }

    private fun shapeOn(canvas: Canvas, paint: Paint) {
        if (shapeValue == OVAL) canvas.drawOval(box, paint)
        else if (radius > 0f) canvas.drawRoundRect(box, radius, radius, paint)
        else canvas.drawRect(box, paint)
    }

    override fun getAlpha(): Int = alphaValue
    override fun setAlpha(alpha: Int) { alphaValue = alpha.coerceIn(0, 255); invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { fill.colorFilter = colorFilter; stroke.colorFilter = colorFilter; invalidateSelf() }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        const val RECTANGLE = 0
        const val OVAL = 1
    }
}
