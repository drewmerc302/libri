package android.graphics.drawable

import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.Shader

abstract class Drawable {
    interface Callback {
        fun invalidateDrawable(who: Drawable)
        fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long)
        fun unscheduleDrawable(who: Drawable, what: Runnable)
    }

    private val boundsValue = Rect()
    private var callbackValue: Callback? = null
    private var visible = true
    private var levelValue = 0
    private var tintValue: ColorStateList? = null
    private var tintModeValue: PorterDuff.Mode = PorterDuff.Mode.SRC_IN

    abstract fun draw(canvas: Canvas)
    abstract fun setAlpha(alpha: Int)
    abstract fun setColorFilter(colorFilter: ColorFilter?)
    @Deprecated("Deprecated in Java")
    abstract fun getOpacity(): Int

    open fun getAlpha(): Int = 255
    var alpha: Int
        get() = getAlpha()
        set(value) { setAlpha(value) }

    fun setBounds(left: Int, top: Int, right: Int, bottom: Int) {
        if (boundsValue.left != left || boundsValue.top != top || boundsValue.right != right || boundsValue.bottom != bottom) {
            boundsValue.set(left, top, right, bottom)
            onBoundsChange(boundsValue)
        }
    }

    fun setBounds(bounds: Rect) = setBounds(bounds.left, bounds.top, bounds.right, bounds.bottom)
    fun copyBounds(bounds: Rect) { bounds.set(boundsValue) }
    fun copyBounds(): Rect = Rect(boundsValue)
    fun getBounds(): Rect = boundsValue
    val bounds: Rect get() = boundsValue
    protected open fun onBoundsChange(bounds: Rect) {}

    open fun getIntrinsicWidth(): Int = -1
    open fun getIntrinsicHeight(): Int = -1
    val intrinsicWidth: Int get() = getIntrinsicWidth()
    val intrinsicHeight: Int get() = getIntrinsicHeight()
    open fun getMinimumWidth(): Int = getIntrinsicWidth().coerceAtLeast(0)
    open fun getMinimumHeight(): Int = getIntrinsicHeight().coerceAtLeast(0)

    fun setCallback(cb: Callback?) { callbackValue = cb }
    fun getCallback(): Callback? = callbackValue
    var callback: Callback?
        get() = callbackValue
        set(value) { callbackValue = value }

    fun invalidateSelf() { callbackValue?.invalidateDrawable(this) }

    open fun setVisible(visible: Boolean, restart: Boolean): Boolean { val changed = this.visible != visible; this.visible = visible; return changed }
    fun isVisible(): Boolean = visible
    open fun mutate(): Drawable = this
    open fun isStateful(): Boolean = false
    open fun setLevel(level: Int): Boolean { val changed = levelValue != level; levelValue = level; return changed }
    fun getLevel(): Int = levelValue
    open fun getConstantState(): Any? = null

    open fun setTint(tintColor: Int) = setTintList(ColorStateList.valueOf(tintColor))
    open fun setTintList(tint: ColorStateList?) {
        tintValue = tint
        applyTint()
    }

    open fun setTintMode(tintMode: PorterDuff.Mode) { tintModeValue = tintMode; applyTint() }
    private fun applyTint() {
        val t = tintValue
        setColorFilter(if (t == null) null else PorterDuffColorFilter(t.defaultColor, tintModeValue))
    }
}

class ColorDrawable(color: Int = 0) : Drawable() {
    private val paint = Paint()
    private var baseColor = color
    private var alphaValue = 255

    var color: Int
        get() = (baseColor and 0x00FFFFFF) or (((baseColor ushr 24) * alphaValue / 255) shl 24)
        set(value) { baseColor = value; invalidateSelf() }

    fun getColor(): Int = color
    fun setColor(c: Int) { color = c }

    override fun draw(canvas: Canvas) {
        val c = color
        if (c ushr 24 != 0) {
            paint.color = c
            canvas.drawRect(bounds, paint)
        }
    }

    override fun getAlpha(): Int = alphaValue
    override fun setAlpha(alpha: Int) { alphaValue = alpha.coerceIn(0, 255); invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = when (color ushr 24) { 255 -> PixelFormat.OPAQUE; 0 -> PixelFormat.TRANSPARENT; else -> PixelFormat.TRANSLUCENT }
}

class BitmapDrawable(@Suppress("UNUSED_PARAMETER") res: Resources?, val bitmap: Bitmap?) : Drawable() {
    constructor(bitmap: Bitmap?) : this(null, bitmap)

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private var tileX: Shader.TileMode? = null
    private var tileY: Shader.TileMode? = null
    private var shader: BitmapShader? = null

    fun getBitmap(): Bitmap? = bitmap
    fun getPaint(): Paint = paint
    fun setTileModeXY(x: Shader.TileMode?, y: Shader.TileMode?) { tileX = x; tileY = y; shader = null; invalidateSelf() }
    fun setAntiAlias(aa: Boolean) { paint.isAntiAlias = aa; invalidateSelf() }
    fun setFilterBitmap(filter: Boolean) { paint.isFilterBitmap = filter; invalidateSelf() }

    override fun getIntrinsicWidth(): Int = bitmap?.width ?: -1
    override fun getIntrinsicHeight(): Int = bitmap?.height ?: -1

    override fun draw(canvas: Canvas) {
        val b = bitmap ?: return
        if (b.isRecycled) return
        val r = bounds
        if (tileX != null || tileY != null) {
            val s = shader ?: BitmapShader(b, tileX ?: Shader.TileMode.CLAMP, tileY ?: Shader.TileMode.CLAMP).also { shader = it }
            paint.shader = s
            canvas.drawRect(r, paint)
            paint.shader = null
        } else {
            canvas.drawBitmap(b, null, r, paint)
        }
    }

    override fun getAlpha(): Int = paint.alpha
    override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = if (bitmap == null || bitmap.hasAlpha || paint.alpha < 255) PixelFormat.TRANSLUCENT else PixelFormat.OPAQUE

}
