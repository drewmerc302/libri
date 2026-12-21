package android.view

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Path
import android.graphics.Point
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import kotlin.math.max
import kotlin.math.min

/**
 * The base of everything drawn: a rectangle in its parent with a measure/layout/draw cycle, touch handling, state and
 * transforms. Sizes and coordinates are pixels. See docs/ios/droid-views.md for the differences from Android's.
 */
open class View(val context: Context) : Drawable.Callback {
    // ---- listeners ----
    fun interface OnClickListener { fun onClick(v: View) }
    fun interface OnLongClickListener { fun onLongClick(v: View): Boolean }
    fun interface OnTouchListener { fun onTouch(v: View, event: MotionEvent): Boolean }
    fun interface OnHoverListener { fun onHover(v: View, event: MotionEvent): Boolean }
    fun interface OnGenericMotionListener { fun onGenericMotion(v: View, event: MotionEvent): Boolean }
    fun interface OnKeyListener { fun onKey(v: View, keyCode: Int, event: KeyEvent): Boolean }
    fun interface OnFocusChangeListener { fun onFocusChange(v: View, hasFocus: Boolean) }
    fun interface OnScrollChangeListener { fun onScrollChange(v: View, scrollX: Int, scrollY: Int, oldScrollX: Int, oldScrollY: Int) }
    fun interface OnApplyWindowInsetsListener { fun onApplyWindowInsets(v: View, insets: WindowInsets): WindowInsets }
    fun interface OnLayoutChangeListener {
        fun onLayoutChange(v: View, left: Int, top: Int, right: Int, bottom: Int, oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int)
    }
    interface OnAttachStateChangeListener {
        fun onViewAttachedToWindow(v: View)
        fun onViewDetachedFromWindow(v: View)
    }

    /** What a view lends its accessibility behavior to (the host of a custom item tree, for one). The defaults are the view's own. */
    open class AccessibilityDelegate {
        open fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) = host.onInitializeAccessibilityNodeInfoInternal(info)
        open fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean = host.performAccessibilityActionInternal(action, args)
        open fun sendAccessibilityEvent(host: View, eventType: Int) = host.sendAccessibilityEventInternal(eventType)
        open fun sendAccessibilityEventUnchecked(host: View, event: AccessibilityEvent) = host.sendAccessibilityEventUncheckedInternal(event)
        open fun getAccessibilityNodeProvider(host: View): AccessibilityNodeProvider? = null
        open fun onInitializeAccessibilityEvent(host: View, event: AccessibilityEvent) = host.onInitializeAccessibilityEventInternal(event)
        open fun onPopulateAccessibilityEvent(host: View, event: AccessibilityEvent) {}
        open fun dispatchPopulateAccessibilityEvent(host: View, event: AccessibilityEvent): Boolean = false
        open fun onRequestSendAccessibilityEvent(host: ViewGroup, child: View, event: AccessibilityEvent): Boolean = true
        open fun addExtraDataToAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo, extraDataKey: String, arguments: Bundle?) {}
    }

    object MeasureSpec {
        const val UNSPECIFIED = 0
        const val EXACTLY = 1 shl 30
        const val AT_MOST = 2 shl 30
        private const val MODE_MASK = 3 shl 30

        fun makeMeasureSpec(size: Int, mode: Int): Int = (size and MODE_MASK.inv()) or (mode and MODE_MASK)
        fun getMode(measureSpec: Int): Int = measureSpec and MODE_MASK
        fun getSize(measureSpec: Int): Int = measureSpec and MODE_MASK.inv()
        fun adjust(measureSpec: Int, delta: Int): Int {
            val mode = getMode(measureSpec)
            var size = getSize(measureSpec)
            if (mode == UNSPECIFIED) return makeMeasureSpec(size, UNSPECIFIED)
            size += delta
            if (size < 0) size = 0
            return makeMeasureSpec(size, mode)
        }
        fun toString(measureSpec: Int): String {
            val m = when (getMode(measureSpec)) { UNSPECIFIED -> "UNSPECIFIED"; EXACTLY -> "EXACTLY"; AT_MOST -> "AT_MOST"; else -> "?" }
            return "MeasureSpec: $m ${getSize(measureSpec)}"
        }
    }

    // ---- geometry and layout ----
    private var leftValue = 0
    private var topValue = 0
    private var rightValue = 0
    private var bottomValue = 0
    private var scrollXValue = 0
    private var scrollYValue = 0
    private var measuredW = 0
    private var measuredH = 0
    private var measuredState = 0
    private var oldWidthSpec = Int.MIN_VALUE
    private var oldHeightSpec = Int.MIN_VALUE
    private var measureDimensionSet = false
    private var forceLayout = true
    private var layoutRequiredFlag = false
    private var laidOutOnce = false
    private var minWidthValue = 0
    private var minHeightValue = 0
    private var paddingL = 0
    private var paddingT = 0
    private var paddingR = 0
    private var paddingB = 0
    private var layoutParamsValue: ViewGroup.LayoutParams? = null
    private var parentValue: ViewParent? = null
    internal var attachInfo: AttachInfo? = null
    private var attachedFlag = false

    // ---- appearance ----
    private var visibilityValue = VISIBLE
    private var alphaValue = 1f
    private var translationXValue = 0f
    private var translationYValue = 0f
    private var translationZValue = 0f
    private var elevationValue = 0f
    private var scaleXValue = 1f
    private var scaleYValue = 1f
    private var rotationValue = 0f
    private var rotationXValue = 0f
    private var rotationYValue = 0f
    private var pivotXValue = 0f
    private var pivotYValue = 0f
    private var pivotExplicit = false
    private var backgroundValue: Drawable? = null
    private var foregroundValue: Drawable? = null
    private var willNotDrawValue = false
    private var layerTypeValue = LAYER_TYPE_NONE
    private var clipToOutlineValue = false
    private var outlineProviderValue: ViewOutlineProvider? = ViewOutlineProvider.BACKGROUND
    private var overlayValue: ViewOverlay? = null
    private val outline = Outline()
    private var drawStates = IntArray(0)
    private var drawStatesDirty = true

    // ---- state ----
    private var idValue = NO_ID
    private var tagValue: Any? = null
    private var tagsMap: HashMap<Int, Any?>? = null
    private var enabledValue = true
    private var clickableValue = false
    private var longClickableValue = false
    private var contextClickableValue = false
    private var focusableValue = false
    private var focusableInTouchModeValue = false
    private var focusedValue = false
    private var selectedValue = false
    private var pressedValue = false
    private var activatedValue = false
    private var hoveredValue = false
    private var checkedLongPress = false
    private var hasPerformedLongPress = false
    private var pendingPressed: Runnable? = null
    private var pendingLongPress: Runnable? = null
    private var preventClick = false
    private var keepScreenOnValue = false
    private var hapticEnabled = true
    private var soundEnabled = true
    private var saveEnabledValue = true
    private var forceDarkAllowedValue = true
    private var filterObscured = false
    private var overScrollModeValue = OVER_SCROLL_IF_CONTENT_SCROLLS
    private var verticalScrollBar = false
    private var horizontalScrollBar = false
    private var scrollbarFading = true
    private var gestureExclusion: List<Rect> = emptyList()
    private var rootInsetsListener: OnApplyWindowInsetsListener? = null
    private var systemUiVisibilityValue = 0

    // ---- accessibility ----
    private var contentDescriptionValue: CharSequence? = null
    private var importantForAccessibilityValue = IMPORTANT_FOR_ACCESSIBILITY_AUTO
    private var liveRegionValue = ACCESSIBILITY_LIVE_REGION_NONE
    private var accessibilityDelegateValue: AccessibilityDelegate? = null
    private var accessibilityHeadingValue = false
    private var screenReaderFocusableValue = false
    private var stateDescriptionValue: CharSequence? = null
    private var tooltipValue: CharSequence? = null
    private var labelForValue = NO_ID
    private var accessibilityFocusedValue = false
    private var paneTitleValue: CharSequence? = null

    // ---- listeners held ----
    private var onClick: OnClickListener? = null
    private var onLongClick: OnLongClickListener? = null
    private var onTouch: OnTouchListener? = null
    private var onHover: OnHoverListener? = null
    private var onGenericMotion: OnGenericMotionListener? = null
    private var onKey: OnKeyListener? = null
    private var onFocusChange: OnFocusChangeListener? = null
    private var onScrollChange: OnScrollChangeListener? = null
    private var onInsets: OnApplyWindowInsetsListener? = null
    private var layoutChangeListeners: ArrayList<OnLayoutChangeListener>? = null
    private var attachListeners: ArrayList<OnAttachStateChangeListener>? = null
    private var floatingObserver: ViewTreeObserver? = null
    private var pendingPosts: ArrayList<Runnable>? = null
    private var animator: ViewPropertyAnimator? = null

    init {
        // A view with no frame yet is "force layout" until the first layout, as Android's.
    }


    fun getContext(): Context = context
    val resources: Resources get() = context.resources
    fun getResources(): Resources = context.resources

    // =============================================================================================== identity
    var id: Int
        get() = idValue
        set(value) { idValue = value }
    fun getId(): Int = idValue
    fun setId(v: Int) { idValue = v }

    var tag: Any?
        get() = tagValue
        set(value) { tagValue = value }
    fun getTag(): Any? = tagValue
    fun setTag(t: Any?) { tagValue = t }
    fun getTag(key: Int): Any? = tagsMap?.get(key)
    fun setTag(key: Int, tag: Any?) { (tagsMap ?: HashMap<Int, Any?>().also { tagsMap = it })[key] = tag }

    open fun findViewById(id: Int): View? = if (id != NO_ID && id == idValue) this else null
    open fun findViewWithTag(tag: Any): View? = if (tag == tagValue) this else null
    fun <T : View> requireViewById(id: Int): T { @Suppress("UNCHECKED_CAST") return (findViewById(id) as T?) ?: throw IllegalArgumentException("ID does not reference a View inside this View") }

    // =============================================================================================== tree
    val parent: ViewParent? get() = parentValue
    open fun getParent(): ViewParent? = parentValue
    internal fun assignParent(p: ViewParent?) {
        if (p != null && parentValue != null && parentValue !== p) throw IllegalStateException("The specified child already has a parent. You must call removeView() on the child's parent first.")
        parentValue = p
    }
    val parentForAccessibility: ViewParent? get() = parentValue
    fun getParentForAccessibility(): ViewParent? = parentValue

    val rootView: View get() { var v: View = this; while (true) { val p = v.parentValue as? View ?: return v; v = p } }
    fun getRootView(): View = rootView
    fun isAttachedToWindow(): Boolean = attachedFlag
    val isAttachedToWindow: Boolean get() = attachedFlag
    val windowToken: Any? get() = if (attachedFlag) attachInfo else null
    fun getWindowToken(): Any? = windowToken
    val applicationWindowToken: Any? get() = windowToken
    val handler: Handler? get() = attachInfo?.handler
    fun getHandler(): Handler? = handler
    fun hasWindowFocus(): Boolean = attachInfo?.windowFocused == true
    fun getWindowVisibility(): Int = attachInfo?.windowVisibility ?: GONE
    val windowVisibility: Int get() = getWindowVisibility()
    fun isShown(): Boolean {
        var v: View = this
        while (true) {
            if (v.visibilityValue != VISIBLE) return false
            val p = v.parentValue
            if (p == null) return v.attachedFlag
            if (p !is View) return true
            v = p
        }
    }
    val isShown: Boolean get() = isShown()
    fun isLaidOut(): Boolean = laidOutOnce
    val isLaidOut: Boolean get() = laidOutOnce
    fun isInEditMode(): Boolean = false

    // =============================================================================================== frame
    val left: Int get() = leftValue
    val top: Int get() = topValue
    val right: Int get() = rightValue
    val bottom: Int get() = bottomValue
    fun getLeft(): Int = leftValue
    fun getTop(): Int = topValue
    fun getRight(): Int = rightValue
    fun getBottom(): Int = bottomValue
    fun setLeft(v: Int) { setFrame(v, topValue, rightValue, bottomValue) }
    fun setTop(v: Int) { setFrame(leftValue, v, rightValue, bottomValue) }
    fun setRight(v: Int) { setFrame(leftValue, topValue, v, bottomValue) }
    fun setBottom(v: Int) { setFrame(leftValue, topValue, rightValue, v) }
    val width: Int get() = rightValue - leftValue
    val height: Int get() = bottomValue - topValue
    fun getWidth(): Int = width
    fun getHeight(): Int = height
    val measuredWidth: Int get() = measuredW and MEASURED_SIZE_MASK
    val measuredHeight: Int get() = measuredH and MEASURED_SIZE_MASK
    fun getMeasuredWidth(): Int = measuredWidth
    fun getMeasuredHeight(): Int = measuredHeight
    fun getMeasuredState(): Int = (measuredW and MEASURED_STATE_MASK) or ((measuredH shr MEASURED_HEIGHT_STATE_SHIFT) and (MEASURED_STATE_MASK shr MEASURED_HEIGHT_STATE_SHIFT))
    val measuredWidthAndState: Int get() = measuredW
    val measuredHeightAndState: Int get() = measuredH
    fun getMeasuredWidthAndState(): Int = measuredW
    fun getMeasuredHeightAndState(): Int = measuredH
    val x: Float get() = leftValue + translationXValue
    val y: Float get() = topValue + translationYValue
    fun getX(): Float = x
    fun getY(): Float = y
    fun setX(v: Float) { setTranslationX(v - leftValue) }
    fun setY(v: Float) { setTranslationY(v - topValue) }
    val z: Float get() = elevationValue + translationZValue
    fun getZ(): Float = z
    fun setZ(v: Float) { translationZValue = v - elevationValue }
    var minimumWidth: Int
        get() = minWidthValue
        set(value) { minWidthValue = value; requestLayout() }
    var minimumHeight: Int
        get() = minHeightValue
        set(value) { minHeightValue = value; requestLayout() }
    fun getMinimumWidth(): Int = minWidthValue
    fun getMinimumHeight(): Int = minHeightValue
    fun setMinimumWidth(v: Int) { minimumWidth = v }
    fun setMinimumHeight(v: Int) { minimumHeight = v }

    val paddingLeft: Int get() = paddingL
    val paddingTop: Int get() = paddingT
    val paddingRight: Int get() = paddingR
    val paddingBottom: Int get() = paddingB
    val paddingStart: Int get() = paddingL
    val paddingEnd: Int get() = paddingR
    fun getPaddingLeft(): Int = paddingL
    fun getPaddingTop(): Int = paddingT
    fun getPaddingRight(): Int = paddingR
    fun getPaddingBottom(): Int = paddingB
    fun getPaddingStart(): Int = paddingL
    fun getPaddingEnd(): Int = paddingR
    open fun setPadding(left: Int, top: Int, right: Int, bottom: Int) {
        if (paddingL != left || paddingT != top || paddingR != right || paddingB != bottom) {
            paddingL = left; paddingT = top; paddingR = right; paddingB = bottom
            requestLayout()
            invalidate()
        }
    }
    open fun setPaddingRelative(start: Int, top: Int, end: Int, bottom: Int) = setPadding(start, top, end, bottom)

    var layoutParams: ViewGroup.LayoutParams?
        get() = layoutParamsValue
        set(value) { setLayoutParams(value ?: throw NullPointerException("Layout parameters cannot be null")) }
    open fun getLayoutParams(): ViewGroup.LayoutParams? = layoutParamsValue
    open fun setLayoutParams(params: ViewGroup.LayoutParams) {
        layoutParamsValue = params
        resolveLayoutParams()
        parentValue?.let { (it as? ViewGroup)?.onSetLayoutParams(this, params) }
        requestLayout()
    }
    protected open fun resolveLayoutParams() {}
    internal fun setLayoutParamsRaw(p: ViewGroup.LayoutParams) { layoutParamsValue = p; resolveLayoutParams() }

    open fun getLayoutDirection(): Int = LAYOUT_DIRECTION_LTR
    val layoutDirection: Int get() = getLayoutDirection()
    fun isLayoutRtl(): Boolean = false

    // =============================================================================================== measure
    fun measure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val changed = widthMeasureSpec != oldWidthSpec || heightMeasureSpec != oldHeightSpec
        if (forceLayout || changed) {
            measureDimensionSet = false
            onMeasure(widthMeasureSpec, heightMeasureSpec)
            if (!measureDimensionSet) {
                throw IllegalStateException("View with id $idValue: ${this::class.simpleName}#onMeasure() did not set the measured dimension by calling setMeasuredDimension()")
            }
            layoutRequiredFlag = true
        }
        oldWidthSpec = widthMeasureSpec
        oldHeightSpec = heightMeasureSpec
    }

    protected open fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            getDefaultSize(getSuggestedMinimumWidth(), widthMeasureSpec),
            getDefaultSize(getSuggestedMinimumHeight(), heightMeasureSpec),
        )
    }

    protected fun setMeasuredDimension(measuredWidth: Int, measuredHeight: Int) {
        measuredW = measuredWidth
        measuredH = measuredHeight
        measureDimensionSet = true
    }

    protected open fun getSuggestedMinimumWidth(): Int = max(minWidthValue, backgroundValue?.getMinimumWidth() ?: 0)
    protected open fun getSuggestedMinimumHeight(): Int = max(minHeightValue, backgroundValue?.getMinimumHeight() ?: 0)

    // =============================================================================================== layout
    fun layout(l: Int, t: Int, r: Int, b: Int) {
        val oldL = leftValue; val oldT = topValue; val oldR = rightValue; val oldB = bottomValue
        val changed = setFrame(l, t, r, b)
        if (changed || layoutRequiredFlag) {
            onLayout(changed, l, t, r, b)
            layoutRequiredFlag = false
            laidOutOnce = true
            val ls = layoutChangeListeners
            if (ls != null && changed) for (x in ArrayList(ls)) x.onLayoutChange(this, l, t, r, b, oldL, oldT, oldR, oldB)
        }
        forceLayout = false
    }

    /** True if the frame moved or resized. */
    protected fun setFrame(left: Int, top: Int, right: Int, bottom: Int): Boolean {
        if (leftValue == left && topValue == top && rightValue == right && bottomValue == bottom) return false
        val oldW = rightValue - leftValue
        val oldH = bottomValue - topValue
        invalidate()
        leftValue = left; topValue = top; rightValue = right; bottomValue = bottom
        val sizeChanged = (right - left) != oldW || (bottom - top) != oldH
        if (sizeChanged) {
            if (!pivotExplicit) { pivotXValue = (right - left) / 2f; pivotYValue = (bottom - top) / 2f }
            backgroundValue?.setBounds(0, 0, right - left, bottom - top)
            foregroundValue?.setBounds(0, 0, right - left, bottom - top)
            outlineDirty = true
            onSizeChanged(right - left, bottom - top, oldW, oldH)
        }
        invalidate()
        return true
    }

    protected open fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {}
    protected open fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {}

    /** Draws this view over its siblings (and moves it last among them for touches). */
    fun bringToFront() { parent?.bringChildToFront(this) }

    open fun requestLayout() {
        forceLayout = true
        oldWidthSpec = Int.MIN_VALUE
        oldHeightSpec = Int.MIN_VALUE
        val p = parentValue
        if (p != null && !p.isLayoutRequested()) p.requestLayout()
        else if (p == null) attachInfo?.root?.requestLayout()
    }

    fun forceLayout() { forceLayout = true }
    open fun isLayoutRequested(): Boolean = forceLayout

    fun addOnLayoutChangeListener(l: OnLayoutChangeListener) { (layoutChangeListeners ?: ArrayList<OnLayoutChangeListener>().also { layoutChangeListeners = it }).add(l) }
    fun removeOnLayoutChangeListener(l: OnLayoutChangeListener) { layoutChangeListeners?.remove(l) }

    // =============================================================================================== draw
    var background: Drawable?
        get() = backgroundValue
        set(value) { setBackground(value) }
    fun getBackground(): Drawable? = backgroundValue
    open fun setBackground(d: Drawable?) {
        if (backgroundValue === d) return
        backgroundValue?.setCallback(null)
        backgroundValue = d
        if (d != null) {
            d.setCallback(this)
            d.setBounds(0, 0, width, height)
            skipDraw = false
        }
        requestLayout()
        invalidate()
    }
    @Deprecated("Use setBackground")
    fun setBackgroundDrawable(d: Drawable?) = setBackground(d)
    open fun setBackgroundColor(color: Int) {
        val b = backgroundValue
        if (b is ColorDrawable) { b.color = color } else setBackground(ColorDrawable(color))
    }
    fun setBackgroundResource(resid: Int) { setBackground(if (resid == 0) null else context.getDrawable(resid)) }

    var foreground: Drawable?
        get() = foregroundValue
        set(value) { setForeground(value) }
    fun getForeground(): Drawable? = foregroundValue
    open fun setForeground(d: Drawable?) {
        if (foregroundValue === d) return
        foregroundValue?.setCallback(null)
        foregroundValue = d
        if (d != null) { d.setCallback(this); d.setBounds(0, 0, width, height); skipDraw = false }
        invalidate()
    }

    private var skipDraw = false
    internal fun setSkipDraw(on: Boolean) { skipDraw = on }
    fun setWillNotDraw(willNotDraw: Boolean) { willNotDrawValue = willNotDraw; skipDraw = willNotDraw }
    fun willNotDraw(): Boolean = skipDraw

    override fun invalidateDrawable(who: Drawable) { if (who === backgroundValue || who === foregroundValue) invalidate() }
    override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) { postDelayed(what, max(0L, `when` - SystemClock.uptimeMillis())) }
    override fun unscheduleDrawable(who: Drawable, what: Runnable) { removeCallbacks(what) }

    open fun invalidate() {
        val info = attachInfo ?: return
        if (visibilityValue != VISIBLE && parentValue != null) {
            // An invisible view draws nothing but may still reveal what is behind it.
        }
        info.root.invalidated()
    }
    fun invalidate(dirty: Rect?) = invalidate()
    fun invalidate(l: Int, t: Int, r: Int, b: Int) = invalidate()
    fun postInvalidate() { post { invalidate() } }
    fun postInvalidate(l: Int, t: Int, r: Int, b: Int) = postInvalidate()
    fun postInvalidateDelayed(delayMillis: Long) { postDelayed({ invalidate() }, delayMillis) }
    fun postInvalidateOnAnimation() { postOnAnimation { invalidate() } }
    fun postInvalidateOnAnimation(l: Int, t: Int, r: Int, b: Int) = postInvalidateOnAnimation()
    fun invalidateOutline() { outlineDirty = true; invalidate() }

    /** Draws this view as the window's top view (no parent to place it). */
    internal fun drawRoot(canvas: Canvas) {
        val c = canvas.save()
        canvas.translate(-scrollXValue.toFloat(), -scrollYValue.toFloat())
        draw(canvas)
        canvas.restoreToCount(c)
    }

    /** Draws this view as the child of `parent`: its place, transform, clip and alpha. */
    internal fun drawAsChild(canvas: Canvas, parent: ViewGroup): Boolean {
        if (visibilityValue != VISIBLE) return false
        computeScroll()
        val w = width
        val h = height
        val saved = canvas.save()
        canvas.translate(leftValue.toFloat(), topValue.toFloat())
        if (translationXValue != 0f || translationYValue != 0f) canvas.translate(translationXValue, translationYValue)
        if (rotationValue != 0f) canvas.rotate(rotationValue, pivotXValue, pivotYValue)
        if (scaleXValue != 1f || scaleYValue != 1f) canvas.scale(scaleXValue, scaleYValue, pivotXValue, pivotYValue)
        // A view with a layer is drawn into a surface of its own size on Android: whatever it paints stays inside it.
        if (parent.clipChildren || layerTypeValue != LAYER_TYPE_NONE) canvas.clipRect(0f, 0f, w.toFloat(), h.toFloat())
        if (clipToOutlineValue) clipOutline(canvas)
        clipBoundsValue?.let { canvas.clipRect(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat()) }
        if (alphaValue < 1f) {
            if (alphaValue <= 0f) { canvas.restoreToCount(saved); return true }
            canvas.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), (alphaValue * 255f + 0.5f).toInt())
        }
        canvas.translate(-scrollXValue.toFloat(), -scrollYValue.toFloat())
        if (skipDraw) dispatchDraw(canvas) else draw(canvas)
        if (overlayValue != null && skipDraw) overlayValue?.draw(canvas)
        canvas.restoreToCount(saved)
        return true
    }

    private var outlineDirty = true
    private var outlineValid = false

    private fun clipOutline(canvas: Canvas) {
        val provider = outlineProviderValue ?: return
        if (outlineDirty) {
            outline.setEmpty()
            provider.getOutline(this, outline)
            outlineDirty = false
            outlineValid = !outline.isEmpty()
        }
        if (!outlineValid) return
        val r = outline.boundsOrNull() ?: return
        val radius = outline.cornerRadius()
        if (radius > 0f || outline.isOval()) {
            val p = Path()
            if (outline.isOval()) p.addOval(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat(), Path.Direction.CW)
            else p.addRoundRect(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat(), radius, radius, Path.Direction.CW)
            canvas.clipPath(p)
        } else canvas.clipRect(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat())
    }

    open fun draw(canvas: Canvas) {
        drawBackground(canvas)
        onDraw(canvas)
        dispatchDraw(canvas)
        onDrawForeground(canvas)
        overlayValue?.draw(canvas)
    }

    private fun drawBackground(canvas: Canvas) {
        val b = backgroundValue ?: return
        if (scrollXValue != 0 || scrollYValue != 0) {
            canvas.translate(scrollXValue.toFloat(), scrollYValue.toFloat())
            b.draw(canvas)
            canvas.translate(-scrollXValue.toFloat(), -scrollYValue.toFloat())
        } else b.draw(canvas)
    }

    protected open fun onDraw(canvas: Canvas) {}
    protected open fun dispatchDraw(canvas: Canvas) {}
    open fun onDrawForeground(canvas: Canvas) {
        val f = foregroundValue ?: return
        canvas.translate(scrollXValue.toFloat(), scrollYValue.toFloat())
        f.draw(canvas)
        canvas.translate(-scrollXValue.toFloat(), -scrollYValue.toFloat())
    }

    val overlay: ViewOverlay get() = overlayValue ?: ViewOverlay(this).also { overlayValue = it }
    fun getOverlay(): ViewOverlay = overlay

    open fun computeScroll() {}

    // =============================================================================================== visuals
    var visibility: Int
        get() = visibilityValue
        set(value) { setVisibility(value) }
    fun getVisibility(): Int = visibilityValue
    open fun setVisibility(v: Int) {
        val old = visibilityValue
        if (old == v) return
        visibilityValue = v
        if ((old == GONE) != (v == GONE)) requestLayout()
        onVisibilityChanged(this, v)
        dispatchVisibilityChanged(this, v)
        updateAggregated()
        invalidate()
    }

    private var aggregatedVisible = false

    /** Whether this view and everything above it is visible, in a window that is (Android's aggregated visibility). */
    internal open fun updateAggregated() {
        var visible = attachedFlag && attachInfo?.windowVisibility == VISIBLE
        var v: View? = this
        while (visible && v != null) { if (v.visibilityValue != VISIBLE) visible = false; v = v.parentValue as? View }
        if (visible != aggregatedVisible) { aggregatedVisible = visible; onVisibilityAggregated(visible) }
    }

    open fun onVisibilityAggregated(isVisible: Boolean) {}
    protected open fun onVisibilityChanged(changedView: View, visibility: Int) {}
    protected open fun dispatchVisibilityChanged(changedView: View, visibility: Int) {}

    var alpha: Float
        get() = alphaValue
        set(value) { setAlpha(value) }
    open fun getAlpha(): Float = alphaValue
    open fun setAlpha(a: Float) { if (alphaValue != a) { alphaValue = a; invalidate() } }

    var translationX: Float
        get() = translationXValue
        set(value) { setTranslationX(value) }
    var translationY: Float
        get() = translationYValue
        set(value) { setTranslationY(value) }
    var translationZ: Float
        get() = translationZValue
        set(value) { translationZValue = value }
    var elevation: Float
        get() = elevationValue
        set(value) { elevationValue = value }
    fun getTranslationX(): Float = translationXValue
    fun getTranslationY(): Float = translationYValue
    fun getTranslationZ(): Float = translationZValue
    fun getElevation(): Float = elevationValue
    fun setTranslationX(v: Float) { if (translationXValue != v) { invalidate(); translationXValue = v; invalidate() } }
    fun setTranslationY(v: Float) { if (translationYValue != v) { invalidate(); translationYValue = v; invalidate() } }
    fun setTranslationZ(v: Float) { translationZValue = v }
    fun setElevation(v: Float) { elevationValue = v }
    var scaleX: Float
        get() = scaleXValue
        set(value) { setScaleX(value) }
    var scaleY: Float
        get() = scaleYValue
        set(value) { setScaleY(value) }
    fun getScaleX(): Float = scaleXValue
    fun getScaleY(): Float = scaleYValue
    fun setScaleX(v: Float) { if (scaleXValue != v) { invalidate(); scaleXValue = v; invalidate() } }
    fun setScaleY(v: Float) { if (scaleYValue != v) { invalidate(); scaleYValue = v; invalidate() } }
    var rotation: Float
        get() = rotationValue
        set(value) { setRotation(value) }
    fun getRotation(): Float = rotationValue
    fun setRotation(v: Float) { if (rotationValue != v) { invalidate(); rotationValue = v; invalidate() } }
    var rotationX: Float
        get() = rotationXValue
        set(value) { rotationXValue = value }
    var rotationY: Float
        get() = rotationYValue
        set(value) { rotationYValue = value }
    var pivotX: Float
        get() = pivotXValue
        set(value) { setPivotX(value) }
    var pivotY: Float
        get() = pivotYValue
        set(value) { setPivotY(value) }
    fun getPivotX(): Float = pivotXValue
    fun getPivotY(): Float = pivotYValue
    fun setPivotX(v: Float) { pivotExplicit = true; pivotXValue = v; invalidate() }
    fun setPivotY(v: Float) { pivotExplicit = true; pivotYValue = v; invalidate() }
    fun resetPivot() { pivotExplicit = false; pivotXValue = width / 2f; pivotYValue = height / 2f }

    /** The view's own transform (translation, rotation, scale), not its place in the parent. */
    fun getMatrix(): Matrix {
        val m = Matrix()
        m.setTranslate(translationXValue, translationYValue)
        m.preRotate(rotationValue, pivotXValue, pivotYValue)
        m.preScale(scaleXValue, scaleYValue, pivotXValue, pivotYValue)
        return m
    }
    val matrix: Matrix get() = getMatrix()
    internal fun hasTransform(): Boolean = translationXValue != 0f || translationYValue != 0f || rotationValue != 0f || scaleXValue != 1f || scaleYValue != 1f

    fun setLayerType(layerType: Int, paint: android.graphics.Paint?) { layerTypeValue = layerType }
    fun getLayerType(): Int = layerTypeValue
    val layerType: Int get() = layerTypeValue
    fun isHardwareAccelerated(): Boolean = true
    val isHardwareAccelerated: Boolean get() = true
    fun setForceDarkAllowed(allow: Boolean) { forceDarkAllowedValue = allow }
    fun isForceDarkAllowed(): Boolean = forceDarkAllowedValue
    var isForceDarkAllowed: Boolean
        get() = forceDarkAllowedValue
        set(value) { forceDarkAllowedValue = value }
    open fun hasOverlappingRendering(): Boolean = true

    private var clipBoundsValue: Rect? = null
    /** A rectangle in the view's own coordinates its drawing is clipped to; null for none. Set copies it. */
    var clipBounds: Rect?
        get() = clipBoundsValue?.let { Rect(it) }
        set(value) {
            if (value == clipBoundsValue) return
            clipBoundsValue = value?.let { Rect(it) }
            invalidate()
        }
    fun getClipBounds(): Rect? = clipBounds
    fun getClipBounds(outRect: Rect): Boolean { val c = clipBoundsValue ?: return false; outRect.set(c); return true }
    fun setClipBounds(r: Rect?) { clipBounds = r }

    /** The least size the view asks for: its minimum, or its background's when that is larger. */
    protected val suggestedMinimumHeight: Int get() = getSuggestedMinimumHeight()
    protected val suggestedMinimumWidth: Int get() = getSuggestedMinimumWidth()

    /** Android's highlight of a focused view that has no focused look of its own; droid draws none, so only kept. */
    var defaultFocusHighlightEnabled: Boolean = true

    var clipToOutline: Boolean
        get() = clipToOutlineValue
        set(value) { clipToOutlineValue = value; invalidate() }
    fun getClipToOutline(): Boolean = clipToOutlineValue
    fun setClipToOutline(v: Boolean) { clipToOutline = v }
    var outlineProvider: ViewOutlineProvider?
        get() = outlineProviderValue
        set(value) { outlineProviderValue = value; outlineDirty = true; invalidate() }
    fun getOutlineProvider(): ViewOutlineProvider? = outlineProviderValue
    fun setOutlineProvider(p: ViewOutlineProvider?) { outlineProvider = p }
    fun getOutline(out: Outline) { outlineProviderValue?.getOutline(this, out) }

    fun animate(): ViewPropertyAnimator = animator ?: ViewPropertyAnimator(this).also { animator = it }
    internal fun animatorOrNull(): ViewPropertyAnimator? = animator

    var keepScreenOn: Boolean
        get() = keepScreenOnValue
        set(value) { setKeepScreenOn(value) }
    fun getKeepScreenOn(): Boolean = keepScreenOnValue
    fun setKeepScreenOn(on: Boolean) { keepScreenOnValue = on; attachInfo?.root?.keepScreenOnChanged(this, on) }

    var overScrollMode: Int
        get() = overScrollModeValue
        set(value) { overScrollModeValue = value }
    fun getOverScrollMode(): Int = overScrollModeValue
    fun setOverScrollMode(m: Int) { overScrollModeValue = m }
    var isVerticalScrollBarEnabled: Boolean
        get() = verticalScrollBar
        set(value) { setVerticalScrollBarEnabled(value) }
    var isHorizontalScrollBarEnabled: Boolean
        get() = horizontalScrollBar
        set(value) { horizontalScrollBar = value }
    fun isVerticalScrollBarEnabled(): Boolean = verticalScrollBar
    fun isHorizontalScrollBarEnabled(): Boolean = horizontalScrollBar
    open fun setVerticalScrollBarEnabled(verticalScrollBarEnabled: Boolean) { verticalScrollBar = verticalScrollBarEnabled }
    fun setHorizontalScrollBarEnabled(on: Boolean) { horizontalScrollBar = on }
    private var scrollBarStyleValue = SCROLLBARS_INSIDE_OVERLAY
    var scrollBarStyle: Int
        get() = scrollBarStyleValue
        set(value) { scrollBarStyleValue = value }
    // Scroll bars are not drawn by this layer: what is set is kept and read back.
    var verticalScrollbarPosition: Int = SCROLLBAR_POSITION_DEFAULT
    fun getVerticalScrollbarPosition(): Int = verticalScrollbarPosition
    fun setVerticalScrollbarPosition(p: Int) { verticalScrollbarPosition = p }
    var scrollBarSize: Int = 0
    fun getScrollBarSize(): Int = scrollBarSize
    fun setScrollBarSize(s: Int) { scrollBarSize = s }
    var verticalScrollbarThumbDrawable: android.graphics.drawable.Drawable? = null
    var verticalScrollbarTrackDrawable: android.graphics.drawable.Drawable? = null
    var horizontalScrollbarThumbDrawable: android.graphics.drawable.Drawable? = null
    var horizontalScrollbarTrackDrawable: android.graphics.drawable.Drawable? = null
    fun getVerticalScrollbarThumbDrawable(): android.graphics.drawable.Drawable? = verticalScrollbarThumbDrawable
    fun setVerticalScrollbarThumbDrawable(d: android.graphics.drawable.Drawable?) { verticalScrollbarThumbDrawable = d }
    fun getVerticalScrollbarTrackDrawable(): android.graphics.drawable.Drawable? = verticalScrollbarTrackDrawable
    fun setVerticalScrollbarTrackDrawable(d: android.graphics.drawable.Drawable?) { verticalScrollbarTrackDrawable = d }
    fun getScrollBarStyle(): Int = scrollBarStyleValue
    fun setScrollBarStyle(s: Int) { scrollBarStyleValue = s }
    var isScrollbarFadingEnabled: Boolean
        get() = scrollbarFading
        set(value) { scrollbarFading = value }
    fun setScrollbarFadingEnabled(on: Boolean) { scrollbarFading = on }
    fun isScrollbarFadingEnabled(): Boolean = scrollbarFading
    protected open fun awakenScrollBars(): Boolean = false
    var systemGestureExclusionRects: List<Rect>
        get() = gestureExclusion
        set(value) { gestureExclusion = value }
    fun getSystemGestureExclusionRects(): List<Rect> = gestureExclusion
    fun setSystemGestureExclusionRects(r: List<Rect>) { gestureExclusion = r }
    fun setSaveEnabled(on: Boolean) { saveEnabledValue = on }
    fun setHapticFeedbackEnabled(on: Boolean) { hapticEnabled = on }
    fun isHapticFeedbackEnabled(): Boolean = hapticEnabled
    fun setSoundEffectsEnabled(on: Boolean) { soundEnabled = on }
    fun isSoundEffectsEnabled(): Boolean = soundEnabled
    fun setFilterTouchesWhenObscured(on: Boolean) { filterObscured = on }
    fun playSoundEffect(effectId: Int) {}
    @Deprecated("Deprecated in Java")
    fun setSystemUiVisibility(v: Int) { systemUiVisibilityValue = v }
    @Deprecated("Deprecated in Java")
    fun getSystemUiVisibility(): Int = systemUiVisibilityValue
    var systemUiVisibility: Int
        get() = systemUiVisibilityValue
        set(value) { systemUiVisibilityValue = value }

    // =============================================================================================== scroll
    val scrollX: Int get() = scrollXValue
    val scrollY: Int get() = scrollYValue
    fun getScrollX(): Int = scrollXValue
    fun getScrollY(): Int = scrollYValue
    open fun scrollTo(x: Int, y: Int) {
        if (scrollXValue != x || scrollYValue != y) {
            val ox = scrollXValue; val oy = scrollYValue
            scrollXValue = x; scrollYValue = y
            invalidate()
            onScrollChanged(x, y, ox, oy)
        }
    }
    open fun scrollBy(x: Int, y: Int) = scrollTo(scrollXValue + x, scrollYValue + y)
    protected open fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        onScrollChange?.onScrollChange(this, l, t, oldl, oldt)
        attachInfo?.root?.observer?.dispatchScroll()
    }
    fun setOnScrollChangeListener(l: OnScrollChangeListener?) { onScrollChange = l }
    open fun canScrollVertically(direction: Int): Boolean {
        val offset = computeVerticalScrollOffset()
        val range = computeVerticalScrollRange() - computeVerticalScrollExtent()
        if (range == 0) return false
        return if (direction < 0) offset > 0 else offset < range - 1
    }
    open fun canScrollHorizontally(direction: Int): Boolean {
        val offset = computeHorizontalScrollOffset()
        val range = computeHorizontalScrollRange() - computeHorizontalScrollExtent()
        if (range == 0) return false
        return if (direction < 0) offset > 0 else offset < range - 1
    }
    protected open fun computeHorizontalScrollRange(): Int = width
    protected open fun computeHorizontalScrollOffset(): Int = scrollXValue
    protected open fun computeHorizontalScrollExtent(): Int = width
    protected open fun computeVerticalScrollRange(): Int = height
    protected open fun computeVerticalScrollOffset(): Int = scrollYValue
    protected open fun computeVerticalScrollExtent(): Int = height

    // =============================================================================================== state
    var isEnabled: Boolean
        get() = enabledValue
        set(value) { setEnabled(value) }
    open fun isEnabled(): Boolean = enabledValue
    open fun setEnabled(e: Boolean) { if (enabledValue != e) { enabledValue = e; refreshDrawableState(); invalidate() } }
    var isClickable: Boolean
        get() = clickableValue
        set(value) { clickableValue = value }
    fun isClickable(): Boolean = clickableValue
    fun setClickable(c: Boolean) { clickableValue = c }
    var isLongClickable: Boolean
        get() = longClickableValue
        set(value) { longClickableValue = value }
    fun isLongClickable(): Boolean = longClickableValue
    fun setLongClickable(c: Boolean) { longClickableValue = c }
    var isContextClickable: Boolean
        get() = contextClickableValue
        set(value) { contextClickableValue = value }
    var isFocusable: Boolean
        get() = focusableValue
        set(value) { setFocusable(value) }
    open fun isFocusable(): Boolean = focusableValue
    open fun setFocusable(f: Boolean) { focusableValue = f; if (!f) { focusableInTouchModeValue = false; if (focusedValue) clearFocus() } }
    var isFocusableInTouchMode: Boolean
        get() = focusableInTouchModeValue
        set(value) { focusableInTouchModeValue = value; if (value) focusableValue = true }
    fun isFocusableInTouchMode(): Boolean = focusableInTouchModeValue
    fun setFocusableInTouchMode(f: Boolean) { isFocusableInTouchMode = f }
    var isFocused: Boolean
        get() = focusedValue
        set(value) { focusedValue = value }
    open fun isFocused(): Boolean = focusedValue
    open fun hasFocus(): Boolean = focusedValue
    fun hasFocusable(): Boolean = focusableValue
    fun setDefaultFocusHighlightEnabled(on: Boolean) { defaultFocusHighlightEnabled = on }
    var isSelected: Boolean
        get() = selectedValue
        set(value) { setSelected(value) }
    open fun isSelected(): Boolean = selectedValue
    open fun setSelected(s: Boolean) { if (selectedValue != s) { selectedValue = s; refreshDrawableState(); invalidate() } }
    var isPressed: Boolean
        get() = pressedValue
        set(value) { setPressed(value) }
    open fun isPressed(): Boolean = pressedValue
    open fun setPressed(p: Boolean) {
        if (pressedValue != p) {
            pressedValue = p
            dispatchSetPressed(p)
            refreshDrawableState()
            invalidate()
        }
    }
    protected open fun dispatchSetPressed(pressed: Boolean) {}
    var isActivated: Boolean
        get() = activatedValue
        set(value) { setActivated(value) }
    open fun isActivated(): Boolean = activatedValue
    open fun setActivated(a: Boolean) { if (activatedValue != a) { activatedValue = a; refreshDrawableState(); invalidate() } }
    var isHovered: Boolean
        get() = hoveredValue
        set(value) { hoveredValue = value; refreshDrawableState() }
    fun isHovered(): Boolean = hoveredValue
    fun setHovered(h: Boolean) { isHovered = h }
    open fun isDuplicateParentStateEnabled(): Boolean = false

    open fun getDrawableState(): IntArray {
        if (drawStatesDirty) { drawStates = onCreateDrawableState(0); drawStatesDirty = false }
        return drawStates
    }
    val drawableState: IntArray get() = getDrawableState()
    protected open fun onCreateDrawableState(extraSpace: Int): IntArray {
        val s = ArrayList<Int>()
        if (pressedValue) s.add(STATE_PRESSED)
        if (enabledValue) s.add(STATE_ENABLED)
        if (selectedValue) s.add(STATE_SELECTED)
        if (focusedValue) s.add(STATE_FOCUSED)
        if (activatedValue) s.add(STATE_ACTIVATED)
        if (hoveredValue) s.add(STATE_HOVERED)
        if (attachInfo?.windowFocused == true) s.add(STATE_WINDOW_FOCUSED)
        return IntArray(s.size + extraSpace) { if (it < s.size) s[it] else 0 }
    }
    open fun refreshDrawableState() {
        drawStatesDirty = true
        drawableStateChanged()
        (parentValue as? ViewGroup)?.childDrawableStateChanged(this)
    }
    protected open fun drawableStateChanged() {
    }
    open fun jumpDrawablesToCurrentState() {}

    // =============================================================================================== touch
    fun setOnClickListener(l: OnClickListener?) { if (!clickableValue) clickableValue = true; onClick = l }
    fun setOnLongClickListener(l: OnLongClickListener?) { if (!longClickableValue) longClickableValue = true; onLongClick = l }
    fun setOnTouchListener(l: OnTouchListener?) { onTouch = l }
    fun setOnHoverListener(l: OnHoverListener?) { onHover = l }
    fun setOnGenericMotionListener(l: OnGenericMotionListener?) { onGenericMotion = l }
    fun setOnKeyListener(l: OnKeyListener?) { onKey = l }
    fun setOnFocusChangeListener(l: OnFocusChangeListener?) { onFocusChange = l }
    fun getOnFocusChangeListener(): OnFocusChangeListener? = onFocusChange
    fun hasOnClickListeners(): Boolean = onClick != null

    open fun performClick(): Boolean {
        val l = onClick
        if (l != null) {
            l.onClick(this)
            sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_CLICKED)
            return true
        }
        return false
    }
    fun callOnClick(): Boolean = onClick?.let { it.onClick(this); true } ?: false

    open fun performLongClick(): Boolean {
        sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_LONG_CLICKED)
        val l = onLongClick
        var handled = l?.onLongClick(this) ?: false
        if (!handled) handled = onLongClickDefault()
        if (handled) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        return handled
    }
    open fun performLongClick(x: Float, y: Float): Boolean = performLongClick()
    protected open fun onLongClickDefault(): Boolean = false

    open fun performHapticFeedback(feedbackConstant: Int): Boolean = performHapticFeedback(feedbackConstant, 0)
    open fun performHapticFeedback(feedbackConstant: Int, flags: Int): Boolean {
        if (feedbackConstant == HapticFeedbackConstants.NO_HAPTICS) return false
        if (!hapticEnabled && flags and HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING == 0) return false
        HapticFeedbackConstants.play(feedbackConstant)
        return true
    }

    open fun onFilterTouchEventForSecurity(event: MotionEvent): Boolean = true

    open fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (!onFilterTouchEventForSecurity(event)) return false
        var result = false
        val l = onTouch
        if (l != null && enabledValue && l.onTouch(this, event)) result = true
        if (!result && onTouchEvent(event)) result = true
        return result
    }

    open fun onTouchEvent(event: MotionEvent): Boolean {
        val viewFlagsClickable = clickableValue || longClickableValue || contextClickableValue
        if (!enabledValue) {
            // A disabled view that would take clicks still takes the touch (and shows no press).
            if (event.actionMasked == MotionEvent.ACTION_UP && pressedValue) setPressed(false)
            return viewFlagsClickable
        }
        if (!viewFlagsClickable) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                hasPerformedLongPress = false
                preventClick = false
                if (isInScrollingContainer()) {
                    val r = Runnable { setPressed(true); pendingPressed = null }
                    pendingPressed = r
                    postDelayed(r, ViewConfiguration.getTapTimeout().toLong())
                } else {
                    setPressed(true)
                }
                if (longClickableValue || onLongClick != null) {
                    val lp = Runnable { if (pressedValue && parentValue != null) { hasPerformedLongPress = performLongClick() } ; pendingLongPress = null }
                    pendingLongPress = lp
                    postDelayed(lp, ViewConfiguration.getLongPressTimeout().toLong())
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (!pointInView(event.x, event.y, ViewConfiguration.get(context).scaledTouchSlop.toFloat())) {
                    removeTapCallback()
                    removeLongPressCallback()
                    if (pressedValue) setPressed(false)
                }
            }
            MotionEvent.ACTION_UP -> {
                val wasPressed = pressedValue || pendingPressed != null
                if (wasPressed) {
                    if (pendingPressed != null) { removeTapCallback(); setPressed(true) }
                    if (!hasPerformedLongPress && !preventClick) {
                        removeLongPressCallback()
                        performClick()
                    }
                    // The pressed look stays for a moment on a quick tap, as Android's does.
                    if (pressedValue) {
                        val un = Runnable { setPressed(false) }
                        postDelayed(un, ViewConfiguration.getPressedStateDuration().toLong())
                    }
                }
                removeLongPressCallback()
            }
            MotionEvent.ACTION_CANCEL -> {
                setPressed(false)
                removeTapCallback()
                removeLongPressCallback()
            }
        }
        return true
    }

    private fun removeTapCallback() { pendingPressed?.let { removeCallbacks(it); pendingPressed = null } }
    private fun removeLongPressCallback() { pendingLongPress?.let { removeCallbacks(it); pendingLongPress = null } }

    private fun isInScrollingContainer(): Boolean {
        var p = parentValue
        while (p is ViewGroup) { if (p.shouldDelayChildPressedState()) return true; p = p.getParent() }
        return false
    }

    /** Whether a touch point (in this view's space) is inside, allowing `slop` pixels around. */
    protected fun pointInView(localX: Float, localY: Float, slop: Float): Boolean =
        localX >= -slop && localY >= -slop && localX < (rightValue - leftValue) + slop && localY < (bottomValue - topValue) + slop

    open fun onHoverEvent(event: MotionEvent): Boolean {
        val a = event.actionMasked
        if (a == MotionEvent.ACTION_HOVER_ENTER) { isHovered = true } else if (a == MotionEvent.ACTION_HOVER_EXIT) { isHovered = false }
        return false
    }

    open fun dispatchHoverEvent(event: MotionEvent): Boolean {
        val l = onHover
        if (l != null && l.onHover(this, event)) return true
        return onHoverEvent(event)
    }

    open fun onGenericMotionEvent(event: MotionEvent): Boolean = false
    open fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val l = onGenericMotion
        if (l != null && enabledValue && l.onGenericMotion(this, event)) return true
        return onGenericMotionEvent(event)
    }

    open fun onInterceptHoverEvent(event: MotionEvent): Boolean = false

    open fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val l = onKey
        if (l != null && enabledValue && l.onKey(this, event.keyCode, event)) return true
        return when (event.action) {
            KeyEvent.ACTION_DOWN -> onKeyDown(event.keyCode, event)
            KeyEvent.ACTION_UP -> onKeyUp(event.keyCode, event)
            else -> false
        }
    }

    open fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) && enabledValue && clickableValue && event.repeatCount == 0) {
            setPressed(true)
            return true
        }
        return false
    }

    open fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) && enabledValue && clickableValue && pressedValue) {
            setPressed(false)
            performClick()
            return true
        }
        return false
    }

    open fun onKeyLongPress(keyCode: Int, event: KeyEvent): Boolean = false
    open fun onKeyMultiple(keyCode: Int, repeatCount: Int, event: KeyEvent): Boolean = false

    // =============================================================================================== focus
    open fun requestFocus(): Boolean = requestFocus(FOCUS_DOWN)
    open fun requestFocus(direction: Int): Boolean {
        if (!focusableValue || visibilityValue != VISIBLE || !enabledValue) return false
        val info = attachInfo
        val old = info?.focused
        if (old === this) return true
        old?.let { it.setFocusedInternal(false) }
        setFocusedInternal(true)
        info?.focused = this
        parentValue?.requestChildFocus(this, this)
        info?.root?.observer?.dispatchFocusChange(old, this)
        return true
    }
    internal fun setFocusedInternal(f: Boolean) {
        if (focusedValue == f) return
        focusedValue = f
        refreshDrawableState()
        onFocusChanged(f, FOCUS_DOWN, null)
        onFocusChange?.onFocusChange(this, f)
        invalidate()
    }
    protected open fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {}
    open fun clearFocus() {
        if (focusedValue) {
            setFocusedInternal(false)
            val info = attachInfo
            if (info?.focused === this) info.focused = null
            parentValue?.clearChildFocus(this)
            info?.root?.observer?.dispatchFocusChange(this, null)
        }
    }
    open fun findFocus(): View? = if (focusedValue) this else null
    open fun focusSearch(direction: Int): View? = null

    // =============================================================================================== attach
    internal open fun dispatchAttachedToWindow(info: AttachInfo, visibility: Int) {
        attachInfo = info
        attachedFlag = true
        floatingObserver?.let { info.root.observer.merge(it); floatingObserver = null }
        if (keepScreenOnValue) info.root.keepScreenOnChanged(this, true)
        val posts = pendingPosts
        pendingPosts = null
        onAttachedToWindow()
        attachListeners?.let { for (l in ArrayList(it)) l.onViewAttachedToWindow(this) }
        onWindowVisibilityChanged(visibility)
        updateAggregated()
        if (posts != null) for (r in posts) info.handler.post(r)
        refreshDrawableState()
        if (info.windowInsets !== WindowInsets.CONSUMED && parentValue is View) { /* insets arrive through the parent's dispatch */ }
    }

    internal open fun dispatchDetachedFromWindow() {
        val info = attachInfo
        if (focusedValue) clearFocus()
        removeTapCallback(); removeLongPressCallback()
        onDetachedFromWindow()
        attachListeners?.let { for (l in ArrayList(it)) l.onViewDetachedFromWindow(this) }
        if (keepScreenOnValue) info?.root?.keepScreenOnChanged(this, false)
        attachedFlag = false
        attachInfo = null
        updateAggregated()
    }

    protected open fun onAttachedToWindow() {}
    protected open fun onDetachedFromWindow() {}
    protected open fun onWindowVisibilityChanged(visibility: Int) {}
    open fun onWindowFocusChanged(hasWindowFocus: Boolean) { refreshDrawableState() }
    internal open fun dispatchWindowFocusChanged(has: Boolean) { onWindowFocusChanged(has) }
    internal open fun dispatchWindowVisibilityChanged(visibility: Int) { onWindowVisibilityChanged(visibility); updateAggregated() }
    protected open fun onConfigurationChanged(newConfig: Configuration) {}
    internal open fun dispatchConfigurationChanged(newConfig: Configuration) { onConfigurationChanged(newConfig) }

    fun addOnAttachStateChangeListener(l: OnAttachStateChangeListener) { (attachListeners ?: ArrayList<OnAttachStateChangeListener>().also { attachListeners = it }).add(l) }
    fun removeOnAttachStateChangeListener(l: OnAttachStateChangeListener) { attachListeners?.remove(l) }

    val viewTreeObserver: ViewTreeObserver
        get() = attachInfo?.root?.observer ?: floatingObserver ?: ViewTreeObserver().also { floatingObserver = it }
    fun getViewTreeObserver(): ViewTreeObserver = viewTreeObserver

    // =============================================================================================== insets
    fun setOnApplyWindowInsetsListener(l: OnApplyWindowInsetsListener?) { onInsets = l }
    open fun onApplyWindowInsets(insets: WindowInsets): WindowInsets = insets
    open fun dispatchApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val l = onInsets
        return if (l != null) l.onApplyWindowInsets(this, insets) else onApplyWindowInsets(insets)
    }
    fun requestApplyInsets() { attachInfo?.let { dispatchApplyWindowInsets(it.windowInsets) }; requestLayout() }
    fun getRootWindowInsets(): WindowInsets? = attachInfo?.windowInsets
    val rootWindowInsets: WindowInsets? get() = attachInfo?.windowInsets
    val windowInsetsController: WindowInsetsController? get() = null

    // =============================================================================================== posting
    fun post(action: Runnable): Boolean {
        val info = attachInfo
        if (info != null) return info.handler.post(action)
        (pendingPosts ?: ArrayList<Runnable>().also { pendingPosts = it }).add(action)
        return true
    }

    fun postDelayed(action: Runnable, delayMillis: Long): Boolean {
        val info = attachInfo
        if (info != null) return info.handler.postDelayed(action, delayMillis)
        return viewHandler().postDelayed(action, delayMillis)
    }

    fun postOnAnimation(action: Runnable) { Choreographer.getInstance().postCallback(Choreographer.CALLBACK_ANIMATION, action, null) }
    fun postOnAnimationDelayed(action: Runnable, delayMillis: Long) { Choreographer.getInstance().postCallbackDelayed(Choreographer.CALLBACK_ANIMATION, action, null, delayMillis) }

    fun removeCallbacks(action: Runnable?): Boolean {
        if (action == null) return false
        pendingPosts?.remove(action)
        attachInfo?.handler?.removeCallbacks(action)
        viewHandlerOrNull()?.removeCallbacks(action)
        Choreographer.getInstance().removeCallbacks(Choreographer.CALLBACK_ANIMATION, action, null)
        return true
    }

    private var detachedHandler: Handler? = null
    private fun viewHandler(): Handler = detachedHandler ?: Handler(Looper.getMainLooper()).also { detachedHandler = it }
    private fun viewHandlerOrNull(): Handler? = detachedHandler

    // =============================================================================================== positions
    fun getLocationInWindow(outLocation: IntArray) {
        // Through each view's own transform and place, less each parent's scroll, up to the window's top view.
        val pt = floatArrayOf(0f, 0f)
        var cur: View? = this
        while (cur != null) {
            if (cur.hasTransform()) cur.getMatrix().mapPoints(pt)
            pt[0] += cur.leftValue.toFloat(); pt[1] += cur.topValue.toFloat()
            val p = cur.parentValue as? View
            if (p != null) { pt[0] -= p.scrollXValue; pt[1] -= p.scrollYValue }
            cur = p
        }
        outLocation[0] = Math_round(pt[0])
        outLocation[1] = Math_round(pt[1])
    }

    fun getLocationOnScreen(outLocation: IntArray) {
        getLocationInWindow(outLocation)
        val off = attachInfo?.screenOffset
        if (off != null) { outLocation[0] += off[0]; outLocation[1] += off[1] }
    }

    fun getHitRect(outRect: Rect) { outRect.set(leftValue, topValue, rightValue, bottomValue) }
    fun getDrawingRect(outRect: Rect) { outRect.set(scrollXValue, scrollYValue, scrollXValue + width, scrollYValue + height) }
    fun getFocusedRect(r: Rect) { getDrawingRect(r) }
    fun getLocalVisibleRect(r: Rect): Boolean {
        val off = Point()
        val ok = getGlobalVisibleRect(r, off)
        if (ok) r.offset(-off.x, -off.y)
        return ok
    }
    fun getGlobalVisibleRect(r: Rect): Boolean = getGlobalVisibleRect(r, null)
    open fun getGlobalVisibleRect(r: Rect, globalOffset: Point?): Boolean {
        val w = width
        val h = height
        r.set(0, 0, w, h)
        if (w <= 0 || h <= 0) return false
        val pos = IntArray(2)
        getLocationInWindow(pos)
        // Clipped by each ancestor that clips its children (to their padding box when it clips to padding).
        val loc = floatArrayOf(0f, 0f)
        var cur: View = this
        var l = pos[0]; var t = pos[1]; var rr = pos[0] + w; var b = pos[1] + h
        var anc = parentValue as? ViewGroup
        val clip = Rect(l, t, rr, b)
        var ox = 0; var oy = 0
        while (anc != null) {
            val ap = IntArray(2)
            anc.getLocationInWindow(ap)
            val box = Rect(ap[0], ap[1], ap[0] + anc.width, ap[1] + anc.height)
            if (anc.clipChildren) { if (!clip.intersect(box)) { r.setEmpty(); return false } }
            anc = anc.parent as? ViewGroup
        }
        r.set(clip)
        globalOffset?.set(0, 0)
        return !r.isEmpty()
    }
    fun getWindowVisibleDisplayFrame(outRect: Rect) { outRect.set(0, 0, attachInfo?.root?.width ?: width, attachInfo?.root?.height ?: height) }
    fun getBoundsOnScreen(outRect: Rect) { val p = IntArray(2); getLocationOnScreen(p); outRect.set(p[0], p[1], p[0] + width, p[1] + height) }

    open fun isOpaque(): Boolean = false
    open fun getBaseline(): Int = -1

    // =============================================================================================== accessibility
    var contentDescription: CharSequence?
        get() = contentDescriptionValue
        set(value) { setContentDescription(value) }
    open fun getContentDescription(): CharSequence? = contentDescriptionValue
    open fun setContentDescription(d: CharSequence?) { if (contentDescriptionValue != d) { contentDescriptionValue = d; a11yChanged(AccessibilityEvent.CONTENT_CHANGE_TYPE_CONTENT_DESCRIPTION) } }
    var importantForAccessibility: Int
        get() = importantForAccessibilityValue
        set(value) { setImportantForAccessibility(value) }
    fun getImportantForAccessibility(): Int = importantForAccessibilityValue
    fun setImportantForAccessibility(v: Int) { if (importantForAccessibilityValue != v) { importantForAccessibilityValue = v; a11yChanged(AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE) } }
    /** Android's rule: yes and no are as set; auto is important when the view has something to say or do. */
    fun isImportantForAccessibility(): Boolean = when (importantForAccessibilityValue) {
        IMPORTANT_FOR_ACCESSIBILITY_YES -> true
        IMPORTANT_FOR_ACCESSIBILITY_AUTO ->
            contentDescriptionValue != null || clickableValue || longClickableValue || focusableValue || liveRegionValue != ACCESSIBILITY_LIVE_REGION_NONE ||
                paneTitleValue != null || accessibilityHeadingValue || screenReaderFocusableValue || accessibilityDelegateValue != null || getAccessibilityNodeProvider() != null
        else -> false
    }
    var accessibilityLiveRegion: Int
        get() = liveRegionValue
        set(value) { setAccessibilityLiveRegion(value) }
    fun getAccessibilityLiveRegion(): Int = liveRegionValue
    fun setAccessibilityLiveRegion(v: Int) { if (liveRegionValue != v) { liveRegionValue = v; a11yChanged(AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE) } }
    var accessibilityDelegate: AccessibilityDelegate?
        get() = accessibilityDelegateValue
        set(value) { setAccessibilityDelegate(value) }
    fun getAccessibilityDelegate(): AccessibilityDelegate? = accessibilityDelegateValue
    fun setAccessibilityDelegate(d: AccessibilityDelegate?) { accessibilityDelegateValue = d; a11yChanged(AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE) }
    var isAccessibilityHeading: Boolean
        get() = accessibilityHeadingValue
        set(value) { if (accessibilityHeadingValue != value) { accessibilityHeadingValue = value; a11yChanged(AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE) } }
    var isScreenReaderFocusable: Boolean
        get() = screenReaderFocusableValue
        set(value) { if (screenReaderFocusableValue != value) { screenReaderFocusableValue = value; a11yChanged(AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE) } }
    var stateDescription: CharSequence?
        get() = stateDescriptionValue
        set(value) { setStateDescription(value) }
    fun getStateDescription(): CharSequence? = stateDescriptionValue
    fun setStateDescription(s: CharSequence?) { if (stateDescriptionValue != s) { stateDescriptionValue = s; a11yChanged(AccessibilityEvent.CONTENT_CHANGE_TYPE_STATE_DESCRIPTION) } }
    var tooltipText: CharSequence?
        get() = tooltipValue
        set(value) { tooltipValue = value }
    var accessibilityPaneTitle: CharSequence?
        get() = paneTitleValue
        set(value) { setAccessibilityPaneTitle(value) }
    fun getAccessibilityPaneTitle(): CharSequence? = paneTitleValue
    fun setAccessibilityPaneTitle(t: CharSequence?) { if (paneTitleValue != t) { paneTitleValue = t; a11yChanged(AccessibilityEvent.CONTENT_CHANGE_TYPE_PANE_TITLE) } }
    fun setLabelFor(id: Int) { labelForValue = id }
    fun getLabelFor(): Int = labelForValue
    fun isAccessibilityFocused(): Boolean = accessibilityFocusedValue
    val isAccessibilityFocused: Boolean get() = accessibilityFocusedValue

    /** A property the screen reader shows changed: tells the accessibility bridge (nothing happens while no screen reader runs). */
    internal fun a11yChanged(changeType: Int) { android.view.accessibility.AccessibilityManager.contentChanged(this, changeType) }

    open fun getAccessibilityClassName(): CharSequence = "android.view.View"
    open fun getAccessibilityNodeProvider(): AccessibilityNodeProvider? = accessibilityDelegateValue?.getAccessibilityNodeProvider(this)

    open fun createAccessibilityNodeInfo(): AccessibilityNodeInfo {
        val p = getAccessibilityNodeProvider()
        if (p != null) p.createAccessibilityNodeInfo(AccessibilityNodeProvider.HOST_VIEW_ID)?.let { return it }
        val info = AccessibilityNodeInfo(this)
        onInitializeAccessibilityNodeInfo(info)
        return info
    }

    /** Fills `info` for this view (through the delegate when there is one). Subclasses add to it after calling super. */
    open fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        val d = accessibilityDelegateValue
        if (d != null) d.onInitializeAccessibilityNodeInfo(this, info) else onInitializeAccessibilityNodeInfoInternal(info)
    }

    open fun onInitializeAccessibilityNodeInfoInternal(info: AccessibilityNodeInfo) {
        info.setSource(this)
        info.className = getAccessibilityClassName()
        info.packageName = context.packageName
        info.contentDescription = contentDescriptionValue
        info.isEnabled = enabledValue
        info.isClickable = clickableValue
        info.isLongClickable = longClickableValue
        info.isFocusable = focusableValue
        info.isFocused = focusedValue
        info.isSelected = selectedValue
        info.isVisibleToUser = isShown
        info.isAccessibilityFocused = accessibilityFocusedValue
        info.isScreenReaderFocusable = screenReaderFocusableValue
        info.isHeading = accessibilityHeadingValue
        info.stateDescription = stateDescriptionValue
        info.paneTitle = paneTitleValue
        info.liveRegion = liveRegionValue
        info.isImportantForAccessibility = isImportantForAccessibility()
        val r = Rect()
        getBoundsOnScreen(r)
        info.setBoundsInScreen(r)
        val w = Rect()
        val p = IntArray(2)
        getLocationInWindow(p)
        w.set(p[0], p[1], p[0] + width, p[1] + height)
        info.setBoundsInWindow(w)
        val pr = Rect(0, 0, width, height)
        pr.offset(leftValue, topValue)
        info.setBoundsInParent(pr)
        (parentValue as? View)?.let { info.setParent(it) }
        if (clickableValue) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
        if (longClickableValue) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK)
    }

    /** Does what an accessibility service asks of this view (through the delegate when there is one). */
    open fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        val d = accessibilityDelegateValue
        return if (d != null) d.performAccessibilityAction(this, action, arguments) else performAccessibilityActionInternal(action, arguments)
    }

    open fun performAccessibilityActionInternal(action: Int, arguments: Bundle?): Boolean {
        return when (action) {
            AccessibilityNodeInfo.ACTION_CLICK -> if (clickableValue && enabledValue) { performClick(); true } else false
            AccessibilityNodeInfo.ACTION_LONG_CLICK -> if (longClickableValue && enabledValue) performLongClick() else false
            AccessibilityNodeInfo.ACTION_SELECT -> { isSelected = true; true }
            AccessibilityNodeInfo.ACTION_CLEAR_SELECTION -> { isSelected = false; true }
            AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS -> { if (accessibilityFocusedValue) false else { accessibilityFocusedValue = true; sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED); true } }
            AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS -> { if (!accessibilityFocusedValue) false else { accessibilityFocusedValue = false; sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED); true } }
            else -> false
        }
    }

    open fun sendAccessibilityEvent(eventType: Int) {
        val d = accessibilityDelegateValue
        if (d != null) d.sendAccessibilityEvent(this, eventType) else sendAccessibilityEventInternal(eventType)
    }
    open fun sendAccessibilityEventInternal(eventType: Int) {
        val e = AccessibilityEvent(eventType)
        onInitializeAccessibilityEvent(e)
        sendAccessibilityEventUnchecked(e)
    }
    open fun sendAccessibilityEventUnchecked(event: AccessibilityEvent) {
        val d = accessibilityDelegateValue
        if (d != null) d.sendAccessibilityEventUnchecked(this, event) else sendAccessibilityEventUncheckedInternal(event)
    }
    open fun sendAccessibilityEventUncheckedInternal(event: AccessibilityEvent) { android.view.accessibility.AccessibilityManager.deliver(context, this, event) }
    open fun onInitializeAccessibilityEvent(event: AccessibilityEvent) {
        val d = accessibilityDelegateValue
        if (d != null) d.onInitializeAccessibilityEvent(this, event) else onInitializeAccessibilityEventInternal(event)
    }
    open fun onInitializeAccessibilityEventInternal(event: AccessibilityEvent) {
        event.className = getAccessibilityClassName()
        event.packageName = context.packageName
        event.source = this
        event.isEnabled = enabledValue
        event.contentDescription = contentDescriptionValue
    }
    open fun announceForAccessibility(text: CharSequence?) {
        val e = AccessibilityEvent(AccessibilityEvent.TYPE_ANNOUNCEMENT)
        e.text.add(text)
        e.className = getAccessibilityClassName()
        e.packageName = context.packageName
        e.source = this
        android.view.accessibility.AccessibilityManager.deliver(context, this, e)
    }
    fun notifySubtreeAccessibilityStateChanged(child: View, source: View, changeType: Int) { a11yChanged(changeType) }
    open fun dispatchPopulateAccessibilityEvent(event: AccessibilityEvent): Boolean = false

    open fun dispatchSetSelected(selected: Boolean) {}

    override fun toString(): String = "${this::class.simpleName}{id=$idValue, ${leftValue},${topValue}-${rightValue},${bottomValue}}"

    companion object {
        const val VISIBLE = 0
        const val INVISIBLE = 4
        const val GONE = 8
        const val NO_ID = -1
        const val LAYER_TYPE_NONE = 0
        const val LAYER_TYPE_SOFTWARE = 1
        const val LAYER_TYPE_HARDWARE = 2
        const val OVER_SCROLL_ALWAYS = 0
        const val OVER_SCROLL_IF_CONTENT_SCROLLS = 1
        const val OVER_SCROLL_NEVER = 2
        const val SCROLLBARS_INSIDE_OVERLAY = 0
        const val SCROLLBARS_INSIDE_INSET = 0x01000000
        const val SCROLLBARS_OUTSIDE_OVERLAY = 0x02000000
        const val SCROLLBARS_OUTSIDE_INSET = 0x03000000
        const val IMPORTANT_FOR_ACCESSIBILITY_AUTO = 0
        const val IMPORTANT_FOR_ACCESSIBILITY_YES = 1
        const val IMPORTANT_FOR_ACCESSIBILITY_NO = 2
        const val IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS = 4
        const val ACCESSIBILITY_LIVE_REGION_NONE = 0
        const val ACCESSIBILITY_LIVE_REGION_POLITE = 1
        const val ACCESSIBILITY_LIVE_REGION_ASSERTIVE = 2
        const val LAYOUT_DIRECTION_LTR = 0
        const val LAYOUT_DIRECTION_RTL = 1
        const val LAYOUT_DIRECTION_INHERIT = 2
        const val LAYOUT_DIRECTION_LOCALE = 3
        const val FOCUS_BACKWARD = 1
        const val FOCUS_FORWARD = 2
        const val FOCUS_LEFT = 17
        const val FOCUS_UP = 33
        const val FOCUS_RIGHT = 66
        const val FOCUS_DOWN = 130
        const val MEASURED_SIZE_MASK = 0x00ffffff
        const val MEASURED_STATE_MASK = -0x1000000
        const val MEASURED_HEIGHT_STATE_SHIFT = 16
        const val MEASURED_STATE_TOO_SMALL = 0x01000000
        const val SCROLLBAR_POSITION_DEFAULT = 0
        const val SCROLLBAR_POSITION_LEFT = 1
        const val SCROLLBAR_POSITION_RIGHT = 2
        const val SYSTEM_UI_FLAG_LAYOUT_STABLE = 0x100
        const val SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION = 0x200
        const val SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN = 0x400
        const val SYSTEM_UI_FLAG_HIDE_NAVIGATION = 0x2
        const val SYSTEM_UI_FLAG_FULLSCREEN = 0x4
        const val SYSTEM_UI_FLAG_IMMERSIVE_STICKY = 0x1000
        const val SYSTEM_UI_FLAG_LIGHT_STATUS_BAR = 0x2000
        const val SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR = 0x10
        const val STATE_PRESSED = 0x10100a7
        const val STATE_ENABLED = 0x101009e
        const val STATE_SELECTED = 0x10100a1
        const val STATE_FOCUSED = 0x101009c
        const val STATE_WINDOW_FOCUSED = 0x101009d
        const val STATE_ACTIVATED = 0x10102fe
        const val STATE_HOVERED = 0x1010367

        private var nextGenerated = 1
        fun generateViewId(): Int = nextGenerated++

        fun getDefaultSize(size: Int, measureSpec: Int): Int {
            val specMode = MeasureSpec.getMode(measureSpec)
            val specSize = MeasureSpec.getSize(measureSpec)
            return when (specMode) {
                MeasureSpec.UNSPECIFIED -> size
                MeasureSpec.AT_MOST, MeasureSpec.EXACTLY -> specSize
                else -> size
            }
        }

        fun resolveSize(size: Int, measureSpec: Int): Int = resolveSizeAndState(size, measureSpec, 0) and MEASURED_SIZE_MASK

        fun resolveSizeAndState(size: Int, measureSpec: Int, childMeasuredState: Int): Int {
            val specMode = MeasureSpec.getMode(measureSpec)
            val specSize = MeasureSpec.getSize(measureSpec)
            val result = when (specMode) {
                MeasureSpec.AT_MOST -> if (specSize < size) specSize or MEASURED_STATE_TOO_SMALL else size
                MeasureSpec.EXACTLY -> specSize
                else -> size
            }
            return result or (childMeasuredState and MEASURED_STATE_MASK)
        }

        fun combineMeasuredStates(curState: Int, newState: Int): Int = curState or newState

        internal fun Math_round(f: Float): Int = kotlin.math.floor(f + 0.5f).toInt()
    }
}
