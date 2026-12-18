package android.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import kotlin.math.max
import kotlin.math.min

// ----------------------------------------------------------------------------------------------------- ImageView

open class ImageView(context: Context) : View(context) {
    enum class ScaleType { MATRIX, FIT_XY, FIT_START, FIT_CENTER, FIT_END, CENTER, CENTER_CROP, CENTER_INSIDE }

    private var drawableValue: Drawable? = null
    private var scaleTypeValue = ScaleType.FIT_CENTER
    private val drawMatrix = Matrix()
    private var userMatrix = Matrix()
    private var adjust = false
    private var maxW = Int.MAX_VALUE
    private var maxH = Int.MAX_VALUE
    private var alphaInt = 255
    private var filter: ColorFilter? = null

    var scaleType: ScaleType
        get() = scaleTypeValue
        set(value) { if (scaleTypeValue != value) { scaleTypeValue = value; requestLayout(); invalidate() } }
    fun getScaleType(): ScaleType = scaleTypeValue
    fun setScaleType(t: ScaleType) { scaleType = t }
    var adjustViewBounds: Boolean
        get() = adjust
        set(value) { adjust = value; requestLayout() }
    fun getAdjustViewBounds(): Boolean = adjust
    fun setAdjustViewBounds(v: Boolean) { adjustViewBounds = v }
    var maxWidth: Int
        get() = maxW
        set(value) { maxW = value; requestLayout() }
    var maxHeight: Int
        get() = maxH
        set(value) { maxH = value; requestLayout() }
    var imageAlpha: Int
        get() = alphaInt
        set(value) { alphaInt = value.coerceIn(0, 255); drawableValue?.setAlpha(alphaInt); invalidate() }
    fun getImageAlpha(): Int = alphaInt
    fun setImageAlpha(a: Int) { imageAlpha = a }
    var colorFilter: ColorFilter?
        get() = filter
        set(value) { filter = value; drawableValue?.setColorFilter(value); invalidate() }
    fun getColorFilter(): ColorFilter? = filter
    fun setColorFilter(f: ColorFilter?) { colorFilter = f }
    fun setColorFilter(color: Int) { colorFilter = android.graphics.PorterDuffColorFilter(color, android.graphics.PorterDuff.Mode.SRC_ATOP) }
    fun clearColorFilter() { colorFilter = null }
    var imageMatrix: Matrix
        get() = userMatrix
        set(value) { userMatrix = value; invalidate() }
    fun getImageMatrix(): Matrix = userMatrix
    fun setImageMatrix(m: Matrix) { imageMatrix = m }

    var drawable: Drawable?
        get() = drawableValue
        set(value) { setImageDrawable(value) }
    fun getDrawable(): Drawable? = drawableValue

    open fun setImageDrawable(d: Drawable?) {
        if (drawableValue === d) return
        val oldW = drawableValue?.intrinsicWidth ?: -1
        val oldH = drawableValue?.intrinsicHeight ?: -1
        drawableValue?.setCallback(null)
        drawableValue = d
        if (d != null) {
            d.setCallback(this)
            d.setAlpha(alphaInt)
            if (filter != null) d.setColorFilter(filter)
        }
        if (d == null || d.intrinsicWidth != oldW || d.intrinsicHeight != oldH) requestLayout()
        configureBounds()
        invalidate()
    }

    open fun setImageBitmap(bm: Bitmap?) { setImageDrawable(if (bm == null) null else BitmapDrawable(resources, bm)) }
    open fun setImageResource(resId: Int) { setImageDrawable(if (resId == 0) null else context.getDrawable(resId)) }

    override fun invalidateDrawable(who: Drawable) { if (who === drawableValue) invalidate() else super.invalidateDrawable(who) }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val d = drawableValue
        var w = 0
        var h = 0
        var resizeW = false
        var resizeH = false
        val wMode = MeasureSpec.getMode(widthMeasureSpec)
        val hMode = MeasureSpec.getMode(heightMeasureSpec)
        if (d == null || d.intrinsicWidth < 0 || d.intrinsicHeight < 0) {
            w = 0; h = 0
        } else {
            w = d.intrinsicWidth; h = d.intrinsicHeight
            if (w <= 0) w = 1
            if (h <= 0) h = 1
            if (adjust) { resizeW = wMode != MeasureSpec.EXACTLY; resizeH = hMode != MeasureSpec.EXACTLY }
        }
        val padW = paddingLeft + paddingRight
        val padH = paddingTop + paddingBottom
        var wSize: Int
        var hSize: Int
        if (resizeW || resizeH) {
            wSize = resolveAdjusted(w + padW, maxW, widthMeasureSpec)
            hSize = resolveAdjusted(h + padH, maxH, heightMeasureSpec)
            if (resizeW && resizeH && h > 0 && w > 0) {
                // Keep the picture's proportions, the width first.
                val desired = (hSize - padH).toFloat() * w / h
                val actual = wSize - padW
                if (resizeW && kotlin.math.abs(desired - actual) > 1e-3f) {
                    val newW = (desired + padW).toInt()
                    if (newW <= wSize) wSize = newW
                }
            }
        } else {
            w = max(w + padW, getSuggestedMinimumWidth())
            h = max(h + padH, getSuggestedMinimumHeight())
            wSize = resolveSizeAndState(w, widthMeasureSpec, 0) and MEASURED_SIZE_MASK
            hSize = resolveSizeAndState(h, heightMeasureSpec, 0) and MEASURED_SIZE_MASK
        }
        setMeasuredDimension(wSize, hSize)
    }

    private fun resolveAdjusted(desired: Int, max: Int, spec: Int): Int {
        val mode = MeasureSpec.getMode(spec)
        val size = MeasureSpec.getSize(spec)
        return when (mode) {
            MeasureSpec.UNSPECIFIED -> min(desired, max)
            MeasureSpec.AT_MOST -> min(min(desired, max), size)
            else -> size
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { configureBounds() }

    private fun configureBounds() {
        val d = drawableValue ?: return
        val dw = d.intrinsicWidth
        val dh = d.intrinsicHeight
        val vw = width - paddingLeft - paddingRight
        val vh = height - paddingTop - paddingBottom
        val fits = (dw < 0 || vw == dw) && (dh < 0 || vh == dh)
        if (dw <= 0 || dh <= 0 || scaleTypeValue == ScaleType.FIT_XY) {
            d.setBounds(0, 0, vw, vh)
            drawMatrix.reset()
            return
        }
        d.setBounds(0, 0, dw, dh)
        when {
            scaleTypeValue == ScaleType.MATRIX -> drawMatrix.set(userMatrix)
            fits -> drawMatrix.reset()
            scaleTypeValue == ScaleType.CENTER -> drawMatrix.setTranslate(((vw - dw) * 0.5f).toInt().toFloat(), ((vh - dh) * 0.5f).toInt().toFloat())
            scaleTypeValue == ScaleType.CENTER_CROP -> {
                val scale: Float
                var dx = 0f
                var dy = 0f
                if (dw * vh > vw * dh) { scale = vh.toFloat() / dh; dx = (vw - dw * scale) * 0.5f } else { scale = vw.toFloat() / dw; dy = (vh - dh * scale) * 0.5f }
                drawMatrix.setScale(scale, scale)
                drawMatrix.postTranslate((dx + 0.5f).toInt().toFloat(), (dy + 0.5f).toInt().toFloat())
            }
            scaleTypeValue == ScaleType.CENTER_INSIDE -> {
                val scale = if (dw <= vw && dh <= vh) 1f else min(vw.toFloat() / dw, vh.toFloat() / dh)
                val dx = ((vw - dw * scale) * 0.5f + 0.5f).toInt().toFloat()
                val dy = ((vh - dh * scale) * 0.5f + 0.5f).toInt().toFloat()
                drawMatrix.setScale(scale, scale)
                drawMatrix.postTranslate(dx, dy)
            }
            else -> {
                val src = RectF(0f, 0f, dw.toFloat(), dh.toFloat())
                val dst = RectF(0f, 0f, vw.toFloat(), vh.toFloat())
                val mode = when (scaleTypeValue) {
                    ScaleType.FIT_START -> Matrix.ScaleToFit.START
                    ScaleType.FIT_END -> Matrix.ScaleToFit.END
                    else -> Matrix.ScaleToFit.CENTER
                }
                drawMatrix.setRectToRect(src, dst, mode)
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        val d = drawableValue ?: return
        if (width == 0 || height == 0) return
        val vw = width - paddingLeft - paddingRight
        val vh = height - paddingTop - paddingBottom
        if (paddingTop == 0 && paddingLeft == 0 && d.intrinsicWidth > 0 && drawMatrix.isIdentity() && vw == d.intrinsicWidth) { d.draw(canvas); return }
        val saved = canvas.save()
        if (clipToPadding(this)) canvas.clipRect(paddingLeft.toFloat(), paddingTop.toFloat(), (width - paddingRight).toFloat(), (height - paddingBottom).toFloat())
        canvas.translate(paddingLeft.toFloat(), paddingTop.toFloat())
        if (!drawMatrix.isIdentity()) canvas.concat(drawMatrix)
        d.draw(canvas)
        canvas.restoreToCount(saved)
    }

    private fun clipToPadding(v: View) = v.paddingLeft or v.paddingTop or v.paddingRight or v.paddingBottom != 0

    override fun getAccessibilityClassName(): CharSequence = "android.widget.ImageView"
}

// ---------------------------------------------------------------------------------------------------- PopupWindow

/**
 * A view floating above the window's content, positioned in window coordinates. Here it is a layer added on top of the
 * decor view (so it is drawn and hit before everything else); a focusable popup takes every touch and closes on one that
 * lands outside it.
 */
open class PopupWindow(contentView: View? = null, width: Int = ViewGroup.LayoutParams.WRAP_CONTENT, height: Int = ViewGroup.LayoutParams.WRAP_CONTENT, focusable: Boolean = false) {
    fun interface OnDismissListener { fun onDismiss() }

    constructor(context: Context) : this(null, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, false)
    constructor(contentView: View?, width: Int, height: Int) : this(contentView, width, height, false)

    private var content: View? = contentView
    private var backgroundValue: Drawable? = null
    private var layer: PopupLayer? = null
    private var dismissListener: OnDismissListener? = null
    private var touchInterceptor: View.OnTouchListener? = null
    private var shownAt: Triple<Int, Int, Int>? = null
    private var dropAnchor: View? = null
    private var dropGravity = 0

    var width: Int = width
    var height: Int = height
    var isFocusable: Boolean = focusable
    var isOutsideTouchable: Boolean = false
    var isClippingEnabled: Boolean = true
    var elevation: Float = 0f
    var animationStyle: Int = -1
    var inputMethodMode: Int = 0
    var softInputMode: Int = 0
    var isTouchable: Boolean = true
    var isSplitTouchEnabled: Boolean = true
    var overlapAnchor: Boolean = false

    var contentView: View?
        get() = content
        set(value) { content = value }
    fun getContentView(): View? = content
    fun setContentView(v: View?) { content = v }
    fun getWidth(): Int = width
    fun getHeight(): Int = height
    fun setWidth(w: Int) { width = w }
    fun setHeight(h: Int) { height = h }
    fun isFocusable(): Boolean = isFocusable
    fun setFocusable(f: Boolean) { isFocusable = f }
    fun isOutsideTouchable(): Boolean = isOutsideTouchable
    fun setOutsideTouchable(o: Boolean) { isOutsideTouchable = o }
    fun isClippingEnabled(): Boolean = isClippingEnabled
    fun setClippingEnabled(c: Boolean) { isClippingEnabled = c }
    fun getElevation(): Float = elevation
    fun setElevation(e: Float) { elevation = e }
    fun getAnimationStyle(): Int = animationStyle
    fun setAnimationStyle(s: Int) { animationStyle = s }
    fun setTouchable(t: Boolean) { isTouchable = t }
    fun setInputMethodMode(m: Int) { inputMethodMode = m }
    fun setSoftInputMode(m: Int) { softInputMode = m }
    fun setOverlapAnchor(o: Boolean) { overlapAnchor = o }
    fun setBackgroundDrawable(d: Drawable?) { backgroundValue = d }
    fun getBackground(): Drawable? = backgroundValue
    fun setOnDismissListener(l: OnDismissListener?) { dismissListener = l }
    fun setTouchInterceptor(l: View.OnTouchListener?) { touchInterceptor = l }
    fun isShowing(): Boolean = layer != null
    val isShowing: Boolean get() = layer != null

    open fun showAtLocation(parent: View, gravity: Int, x: Int, y: Int) {
        shownAt = Triple(gravity, x, y)
        dropAnchor = null
        show(parent)
    }

    fun showAsDropDown(anchor: View) = showAsDropDown(anchor, 0, 0, Gravity.TOP or Gravity.START)
    fun showAsDropDown(anchor: View, xoff: Int, yoff: Int) = showAsDropDown(anchor, xoff, yoff, Gravity.TOP or Gravity.START)

    open fun showAsDropDown(anchor: View, xoff: Int, yoff: Int, gravity: Int) {
        val at = IntArray(2)
        anchor.getLocationInWindow(at)
        dropAnchor = anchor
        dropGravity = gravity
        shownAt = Triple(Gravity.NO_GRAVITY, xoff, yoff)
        show(anchor)
    }

    private fun show(anchorView: View) {
        val c = content ?: throw IllegalStateException("The content view must not be null")
        if (layer != null) dismiss()
        val root = anchorView.rootView as? ViewGroup ?: return
        val l = PopupLayer(anchorView.context, this)
        layer = l
        c.layoutParams?.let { } // placed by the layer, not by params
        l.addView(c, FrameLayoutParams(width, height))
        l.shown(root)
        root.addView(l, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        l.bringToFront()
        l.elevation = elevation
    }

    private fun FrameLayoutParams(w: Int, h: Int) = FrameLayout.LayoutParams(w, h)

    open fun update(x: Int, y: Int, width: Int, height: Int) {
        shownAt = Triple(Gravity.NO_GRAVITY, x, y)
        dropAnchor = null
        if (width >= 0) this.width = width
        if (height >= 0) this.height = height
        layer?.let { l -> (content?.layoutParams as? FrameLayout.LayoutParams)?.let { it.width = this.width; it.height = this.height }; l.requestLayout() }
    }

    fun update(width: Int, height: Int) { this.width = width; this.height = height; layer?.requestLayout() }

    open fun dismiss() {
        val l = layer ?: return
        layer = null
        (l.parent as? ViewGroup)?.removeView(l)
        l.removeAllViews()
        dismissListener?.onDismiss()
    }

    internal fun position(layer: PopupLayer, w: Int, h: Int, space: Rect): Rect {
        val (gravity, x, y) = shownAt ?: Triple(Gravity.NO_GRAVITY, 0, 0)
        val out = Rect()
        val anchor = dropAnchor
        if (anchor != null) {
            val at = IntArray(2)
            anchor.getLocationInWindow(at)
            val ax = at[0]; val ay = at[1]
            val left = if (Gravity.getAbsoluteGravity(dropGravity, 0) and Gravity.HORIZONTAL_GRAVITY_MASK == Gravity.RIGHT) ax + anchor.width - w + x
            else if (Gravity.getAbsoluteGravity(dropGravity, 0) and Gravity.HORIZONTAL_GRAVITY_MASK == Gravity.CENTER_HORIZONTAL) ax + (anchor.width - w) / 2 + x
            else ax + x
            val top = (if (overlapAnchor) ay else ay + anchor.height) + y
            out.set(left, top, left + w, top + h)
        } else if (gravity == Gravity.NO_GRAVITY) {
            out.set(x, y, x + w, y + h)
        } else {
            Gravity.apply(gravity, w, h, space, x, y, out)
        }
        if (isClippingEnabled) {
            // Moved to stand whole inside the window.
            if (out.right > space.right) out.offset(space.right - out.right, 0)
            if (out.bottom > space.bottom) out.offset(0, space.bottom - out.bottom)
            if (out.left < space.left) out.offset(space.left - out.left, 0)
            if (out.top < space.top) out.offset(0, space.top - out.top)
        }
        return out
    }

    internal fun outsideTouch(event: MotionEvent): Boolean {
        touchInterceptor?.let { if (content != null && it.onTouch(content!!, event)) return true }
        if (event.actionMasked == MotionEvent.ACTION_DOWN && (isFocusable || isOutsideTouchable)) { dismiss(); return true }
        return isFocusable
    }

    internal class PopupLayer(context: Context, private val popup: PopupWindow) : FrameLayout(context) {
        private var space = Rect()

        fun shown(root: ViewGroup) { space.set(0, 0, root.width, root.height) }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            val h = MeasureSpec.getSize(heightMeasureSpec)
            space.set(0, 0, w, h)
            val c = getChildAt(0)
            if (c != null) {
                val lp = c.layoutParams!!
                val ws = when (lp.width) {
                    ViewGroup.LayoutParams.MATCH_PARENT -> MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY)
                    ViewGroup.LayoutParams.WRAP_CONTENT -> MeasureSpec.makeMeasureSpec(w, MeasureSpec.AT_MOST)
                    else -> MeasureSpec.makeMeasureSpec(lp.width, MeasureSpec.EXACTLY)
                }
                val hs = when (lp.height) {
                    ViewGroup.LayoutParams.MATCH_PARENT -> MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
                    ViewGroup.LayoutParams.WRAP_CONTENT -> MeasureSpec.makeMeasureSpec(h, MeasureSpec.AT_MOST)
                    else -> MeasureSpec.makeMeasureSpec(lp.height, MeasureSpec.EXACTLY)
                }
                c.measure(ws, hs)
            }
            setMeasuredDimension(w, h)
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            val c = getChildAt(0) ?: return
            val r = popup.position(this, c.measuredWidth, c.measuredHeight, space)
            c.layout(r.left, r.top, r.right, r.bottom)
        }

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            val c = getChildAt(0)
            if (c != null && event.actionMasked == MotionEvent.ACTION_DOWN) {
                val x = event.x
                val y = event.y
                inside = x >= c.left && x < c.right && y >= c.top && y < c.bottom
            }
            if (inside) return super.dispatchTouchEvent(event)
            // A touch outside: a focusable popup takes it (and closes on its press), others let it through.
            val taken = popup.outsideTouch(event)
            return taken
        }

        private var inside = false
    }
}
