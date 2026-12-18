package android.view

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Point
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import kotlin.math.max

/** A view that holds other views: places them (layout), draws them in order and hands them touches. */
abstract class ViewGroup(context: Context) : View(context), ViewParent {
    open class LayoutParams(width: Int, height: Int) {
        var width: Int = width
        var height: Int = height

        constructor(source: LayoutParams) : this(source.width, source.height)

        companion object {
            const val FILL_PARENT = -1
            const val MATCH_PARENT = -1
            const val WRAP_CONTENT = -2
        }
    }

    open class MarginLayoutParams(width: Int, height: Int) : LayoutParams(width, height) {
        // Java's statics are inherited by a subclass (`LinearLayout.LayoutParams.MATCH_PARENT`); Kotlin's companion consts
        // are not, so each LayoutParams class repeats them.
        companion object {
            const val MATCH_PARENT = -1
            const val WRAP_CONTENT = -2
        }

        var leftMargin = 0
        var topMargin = 0
        var rightMargin = 0
        var bottomMargin = 0
        var marginStart: Int
            get() = leftMargin
            set(value) { leftMargin = value }
        var marginEnd: Int
            get() = rightMargin
            set(value) { rightMargin = value }

        constructor(source: LayoutParams) : this(source.width, source.height) {
            if (source is MarginLayoutParams) { leftMargin = source.leftMargin; topMargin = source.topMargin; rightMargin = source.rightMargin; bottomMargin = source.bottomMargin }
        }

        constructor(source: MarginLayoutParams) : this(source.width, source.height) {
            leftMargin = source.leftMargin; topMargin = source.topMargin; rightMargin = source.rightMargin; bottomMargin = source.bottomMargin
        }

        fun setMargins(left: Int, top: Int, right: Int, bottom: Int) { leftMargin = left; topMargin = top; rightMargin = right; bottomMargin = bottom }
        fun getMarginStart(): Int = leftMargin
        fun getMarginEnd(): Int = rightMargin
        fun setMarginStart(v: Int) { leftMargin = v }
        fun setMarginEnd(v: Int) { rightMargin = v }
        fun setLayoutDirection(direction: Int) {}
        fun resolveLayoutDirection(direction: Int) {}
    }

    fun interface OnHierarchyChangeListener {
        fun onChildViewAdded(parent: View, child: View)
    }

    private val children = ArrayList<View>()
    private var clipChildrenValue = true
    private var clipToPaddingValue = true
    private var disallowInterceptValue = false
    private var firstTouchTarget: TouchTarget? = null
    private var hoverTarget: View? = null
    private var splitEvents = true
    private var hierarchyListener: OnHierarchyChangeListener? = null
    private var transitionDisabled = false
    private var groupOverlay: ViewGroupOverlay? = null

    init {
        // Like Android's: a group draws nothing of its own until it has a background or is asked to.
        setSkipDraw(true)
    }

    val childCount: Int get() = children.size
    fun getChildCount(): Int = children.size
    /** Android returns null for an index with no child; here that is an IndexOutOfBoundsException (the app uses it as non-null). */
    fun getChildAt(index: Int): View = children[index]
    fun indexOfChild(child: View?): Int = children.indexOf(child)

    var clipChildren: Boolean
        get() = clipChildrenValue
        set(value) { clipChildrenValue = value; invalidate() }
    fun getClipChildren(): Boolean = clipChildrenValue
    fun setClipChildren(v: Boolean) { clipChildren = v }
    var clipToPadding: Boolean
        get() = clipToPaddingValue
        set(value) { clipToPaddingValue = value; invalidate() }
    fun getClipToPadding(): Boolean = clipToPaddingValue
    fun setClipToPadding(v: Boolean) { clipToPadding = v }
    var isMotionEventSplittingEnabled: Boolean
        get() = splitEvents
        set(value) { splitEvents = value }
    fun setOnHierarchyChangeListener(l: OnHierarchyChangeListener?) { hierarchyListener = l }
    fun setLayoutTransition(t: Any?) {}
    var descendantFocusability: Int = FOCUS_BEFORE_DESCENDANTS

    // ------------------------------------------------------------------------------------------ children
    fun addView(child: View?) = addView(child, -1)

    fun addView(child: View?, index: Int) {
        var params = child!!.layoutParams
        if (params == null) {
            params = generateDefaultLayoutParams()
            if (params == null) throw IllegalArgumentException("generateDefaultLayoutParams() cannot return null")
        }
        addView(child, index, params)
    }

    fun addView(child: View?, width: Int, height: Int) {
        val params = generateDefaultLayoutParams()
        params.width = width
        params.height = height
        addView(child, -1, params)
    }

    fun addView(child: View?, params: LayoutParams) = addView(child, -1, params)

    open fun addView(child: View?, index: Int, params: LayoutParams) {
        requestLayout()
        invalidate()
        addViewInner(child!!, index, params, false)
    }

    protected fun addViewInLayout(child: View, index: Int, params: LayoutParams): Boolean = addViewInLayout(child, index, params, false)
    protected fun addViewInLayout(child: View, index: Int, params: LayoutParams, preventRequestLayout: Boolean): Boolean {
        return addViewInner(child, index, params, preventRequestLayout)
    }

    protected fun addViewInner(child: View, index: Int, params: LayoutParams, preventRequestLayout: Boolean): Boolean {
        if (child.parent != null) throw IllegalStateException("The specified child already has a parent. You must call removeView() on the child's parent first.")
        var p = params
        if (!checkLayoutParams(p)) p = generateLayoutParams(p)
        if (preventRequestLayout) child.setLayoutParamsRaw(p) else child.layoutParams = p
        val at = if (index < 0) children.size else index
        children.add(at, child)
        child.assignParent(this)
        val info = attachInfo
        if (info != null) child.dispatchAttachedToWindow(info, info.windowVisibility)
        if (child.isFocused) requestChildFocus(child, child)
        onViewAdded(child)
        hierarchyListener?.onChildViewAdded(this, child)
        return true
    }

    open fun onViewAdded(child: View) {}
    open fun onViewRemoved(child: View) {}

    fun removeView(view: View?) { if (removeViewInternal(view!!)) { requestLayout(); invalidate() } }
    fun removeViewAt(index: Int) { children.getOrNull(index)?.let { removeViewInternal(it); requestLayout(); invalidate() } }
    fun removeViewInLayout(view: View?) { removeViewInternal(view!!) }
    fun removeViews(start: Int, count: Int) {
        if (start < 0 || count < 0 || start + count > children.size) throw IndexOutOfBoundsException()
        for (i in 0 until count) removeViewInternal(children[start])
        requestLayout(); invalidate()
    }
    fun removeViewsInLayout(start: Int, count: Int) {
        for (i in 0 until count) children.getOrNull(start)?.let { removeViewInternal(it) }
    }
    open fun removeAllViews() { removeAllViewsInLayout(); requestLayout(); invalidate() }
    fun removeAllViewsInLayout() { while (children.isNotEmpty()) removeViewInternal(children.last()) }
    fun detachViewFromParent(child: View) { removeViewInternal(child) }

    private fun removeViewInternal(view: View): Boolean {
        val index = children.indexOf(view)
        if (index < 0) return false
        // A touch target loses a child that is taken away (it is told ACTION_CANCEL by the next event's dispatch).
        removeFromTouchTargets(view)
        if (hoverTarget === view) hoverTarget = null
        children.removeAt(index)
        if (view.isAttachedToWindow) view.dispatchDetachedFromWindow()
        view.assignParent(null)
        onViewRemoved(view)
        return true
    }

    override fun bringChildToFront(child: View) {
        val i = children.indexOf(child)
        if (i >= 0 && i != children.size - 1) { children.removeAt(i); children.add(child); requestLayout(); invalidate() }
    }

    open fun generateDefaultLayoutParams(): LayoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
    protected open fun generateLayoutParams(p: LayoutParams): LayoutParams = p
    protected open fun checkLayoutParams(p: LayoutParams?): Boolean = p != null
    internal open fun onSetLayoutParams(child: View, params: LayoutParams) {}

    override fun findViewById(id: Int): View? {
        if (id != NO_ID && id == this.id) return this
        for (c in children) c.findViewById(id)?.let { return it }
        return null
    }

    override fun findViewWithTag(tag: Any): View? {
        if (tag == this.tag) return this
        for (c in children) c.findViewWithTag(tag)?.let { return it }
        return null
    }

    // ------------------------------------------------------------------------------------------ measure
    protected open fun measureChildren(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        for (child in ArrayList(children)) if (child.visibility != GONE) measureChild(child, widthMeasureSpec, heightMeasureSpec)
    }

    protected open fun measureChild(child: View, parentWidthMeasureSpec: Int, parentHeightMeasureSpec: Int) {
        val lp = child.layoutParams!!
        val w = getChildMeasureSpec(parentWidthMeasureSpec, paddingLeft + paddingRight, lp.width)
        val h = getChildMeasureSpec(parentHeightMeasureSpec, paddingTop + paddingBottom, lp.height)
        child.measure(w, h)
    }

    protected open fun measureChildWithMargins(child: View, parentWidthMeasureSpec: Int, widthUsed: Int, parentHeightMeasureSpec: Int, heightUsed: Int) {
        val lp = child.layoutParams as MarginLayoutParams
        val w = getChildMeasureSpec(parentWidthMeasureSpec, paddingLeft + paddingRight + lp.leftMargin + lp.rightMargin + widthUsed, lp.width)
        val h = getChildMeasureSpec(parentHeightMeasureSpec, paddingTop + paddingBottom + lp.topMargin + lp.bottomMargin + heightUsed, lp.height)
        child.measure(w, h)
    }

    // ------------------------------------------------------------------------------------------ layout
    abstract override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int)

    override fun requestChildFocus(child: View, focused: View) { (parent)?.requestChildFocus(this, focused) }
    override fun clearChildFocus(child: View) { parent?.clearChildFocus(this) }
    override fun invalidateChild(child: View, r: Rect?) { invalidate() }

    /**
     * A child asks to send an event: this group's delegate may refuse, the event goes up the parents, and the topmost group
     * hands it to the accessibility manager (once, whatever the depth).
     */
    override fun requestSendAccessibilityEvent(child: View, event: android.view.accessibility.AccessibilityEvent): Boolean {
        if (!onRequestSendAccessibilityEvent(child, event)) return false
        val p = parent
        if (p != null && p.requestSendAccessibilityEvent(this, event)) return true
        android.view.accessibility.AccessibilityManager.deliver(context, child, event)
        return true
    }
    open fun onRequestSendAccessibilityEvent(child: View, event: android.view.accessibility.AccessibilityEvent): Boolean =
        accessibilityDelegate?.onRequestSendAccessibilityEvent(this, child, event) ?: true
    override fun childDrawableStateChanged(child: View) {}

    open fun shouldDelayChildPressedState(): Boolean = true

    override fun dispatchSetPressed(pressed: Boolean) {
        for (c in children) if (!pressed || (!c.isClickable && !c.isLongClickable)) c.isPressed = pressed
    }

    override fun dispatchSetSelected(selected: Boolean) { for (c in children) c.isSelected = selected }
    override fun setSelected(s: Boolean) { super.setSelected(s); dispatchSetSelected(s) }

    // ------------------------------------------------------------------------------------------ drawing
    override fun dispatchDraw(canvas: Canvas) {
        val saved = canvas.save()
        val pad = clipToPaddingValue && (paddingLeft or paddingTop or paddingRight or paddingBottom) != 0
        if (pad) {
            canvas.clipRect(
                (scrollX + paddingLeft).toFloat(), (scrollY + paddingTop).toFloat(),
                (scrollX + width - paddingRight).toFloat(), (scrollY + height - paddingBottom).toFloat(),
            )
        }
        // A child may remove views while drawing (a listener): draw from a copy.
        val list = orderedChildren()
        for (child in list) drawChild(canvas, child, 0L)
        canvas.restoreToCount(saved)
        groupOverlay?.drawViews(canvas)
    }

    /** When true, [getChildDrawingOrder] says which child is drawn (and hit) at each position, last on top. */
    var isChildrenDrawingOrderEnabled: Boolean = false
    protected open fun getChildDrawingOrder(childCount: Int, drawingPosition: Int): Int = drawingPosition

    /** The children in drawing order (a copy: a child may remove views while drawing). */
    private fun orderedChildren(): List<View> {
        if (children.size <= 1) return children
        if (!isChildrenDrawingOrderEnabled) return ArrayList(children)
        val n = children.size
        return List(n) { children[getChildDrawingOrder(n, it).coerceIn(0, n - 1)] }
    }

    protected open fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean = child.drawAsChild(canvas, this)

    // ------------------------------------------------------------------------------------------ touch
    private class TouchTarget(val child: View, var idBits: Int) { var next: TouchTarget? = null }

    open fun onInterceptTouchEvent(ev: MotionEvent): Boolean = false

    override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
        if (disallowIntercept == disallowInterceptValue) return
        disallowInterceptValue = disallowIntercept
        parent?.requestDisallowInterceptTouchEvent(disallowIntercept)
    }

    private fun resetTouchState() {
        clearTouchTargets()
        disallowInterceptValue = false
    }

    private fun clearTouchTargets() { firstTouchTarget = null }

    private fun cancelAndClearTouchTargets(ev: MotionEvent?) {
        if (firstTouchTarget != null) {
            val cancel = ev?.withAction(MotionEvent.ACTION_CANCEL) ?: return
            var t = firstTouchTarget
            while (t != null) { dispatchTransformedTouchEvent(cancel, true, t.child, t.idBits); t = t.next }
            clearTouchTargets()
        }
    }

    private fun removeFromTouchTargets(view: View) {
        var prev: TouchTarget? = null
        var t = firstTouchTarget
        while (t != null) {
            if (t.child === view) { if (prev == null) firstTouchTarget = t.next else prev.next = t.next; return }
            prev = t; t = t.next
        }
    }

    private fun getTouchTarget(child: View): TouchTarget? {
        var t = firstTouchTarget
        while (t != null) { if (t.child === child) return t; t = t.next }
        return null
    }

    private fun addTouchTarget(child: View, idBits: Int): TouchTarget {
        val t = TouchTarget(child, idBits)
        t.next = firstTouchTarget
        firstTouchTarget = t
        return t
    }

    private fun removePointersFromTouchTargets(idBits: Int) {
        var prev: TouchTarget? = null
        var t = firstTouchTarget
        while (t != null) {
            val next = t.next
            if (t.idBits and idBits != 0) {
                t.idBits = t.idBits and idBits.inv()
                if (t.idBits == 0) { if (prev == null) firstTouchTarget = next else prev.next = next; t = next; continue }
            }
            prev = t; t = next
        }
    }

    private fun canReceivePointerEvents(child: View): Boolean = child.visibility == VISIBLE

    private fun pointInChild(x: Float, y: Float, child: View): Boolean {
        val pt = floatArrayOf(x + scrollX - child.left, y + scrollY - child.top)
        if (child.hasTransform()) {
            val inv = Matrix()
            if (!child.getMatrix().invert(inv)) return false
            inv.mapPoints(pt)
        }
        return pt[0] >= 0f && pt[1] >= 0f && pt[0] < child.width && pt[1] < child.height
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (!onFilterTouchEventForSecurity(ev)) return false
        var handled = false
        val masked = ev.actionMasked
        if (masked == MotionEvent.ACTION_DOWN) {
            cancelAndClearTouchTargets(ev)
            resetTouchState()
        }
        val intercepted = if (masked == MotionEvent.ACTION_DOWN || firstTouchTarget != null) {
            if (!disallowInterceptValue) onInterceptTouchEvent(ev) else false
        } else true
        val canceled = masked == MotionEvent.ACTION_CANCEL
        var newTarget: TouchTarget? = null
        var alreadyDispatchedToNew = false
        if (!canceled && !intercepted) {
            if (masked == MotionEvent.ACTION_DOWN || (splitEvents && masked == MotionEvent.ACTION_POINTER_DOWN)) {
                val actionIndex = ev.actionIndex
                val assign = if (splitEvents) 1 shl ev.getPointerId(actionIndex) else ALL_POINTER_IDS
                removePointersFromTouchTargets(assign)
                if (children.isNotEmpty()) {
                    val x = ev.getX(actionIndex)
                    val y = ev.getY(actionIndex)
                    val order = orderedChildren()
                    for (i in order.size - 1 downTo 0) {
                        val child = order[i]
                        if (!canReceivePointerEvents(child) || !pointInChild(x, y, child)) continue
                        newTarget = getTouchTarget(child)
                        if (newTarget != null) { newTarget.idBits = newTarget.idBits or assign; break }
                        if (dispatchTransformedTouchEvent(ev, false, child, assign)) {
                            newTarget = addTouchTarget(child, assign)
                            alreadyDispatchedToNew = true
                            break
                        }
                    }
                }
                if (newTarget == null && firstTouchTarget != null) {
                    // No child took it: the pointer goes to the least recently added target.
                    var last = firstTouchTarget!!
                    while (last.next != null) last = last.next!!
                    last.idBits = last.idBits or assign
                    newTarget = last
                }
            }
        }
        if (firstTouchTarget == null) {
            handled = dispatchTransformedTouchEvent(ev, canceled, null, ALL_POINTER_IDS)
        } else {
            var prev: TouchTarget? = null
            var t = firstTouchTarget
            while (t != null) {
                val next = t.next
                if (alreadyDispatchedToNew && t === newTarget) {
                    handled = true
                } else {
                    val cancelChild = intercepted
                    if (dispatchTransformedTouchEvent(ev, cancelChild, t.child, t.idBits)) handled = true
                    if (cancelChild) {
                        if (prev == null) firstTouchTarget = next else prev.next = next
                        t = next
                        continue
                    }
                }
                prev = t
                t = next
            }
        }
        if (canceled || masked == MotionEvent.ACTION_UP) resetTouchState()
        else if (splitEvents && masked == MotionEvent.ACTION_POINTER_UP) removePointersFromTouchTargets(1 shl ev.getPointerId(ev.actionIndex))
        return handled
    }

    private fun dispatchTransformedTouchEvent(event: MotionEvent, cancel: Boolean, child: View?, desiredIdBits: Int): Boolean {
        val handled: Boolean
        val oldAction = event.action
        if (cancel || oldAction == MotionEvent.ACTION_CANCEL) {
            event.action = MotionEvent.ACTION_CANCEL
            handled = if (child == null) super.dispatchTouchEvent(event) else sendToChild(event, child)
            event.action = oldAction
            return handled
        }
        val oldIdBits = event.idBits()
        val newIdBits = oldIdBits and desiredIdBits
        if (newIdBits == 0) return false
        if (newIdBits == oldIdBits) {
            if (child == null) return super.dispatchTouchEvent(event)
            return sendToChild(event, child)
        }
        val transformed = event.split(newIdBits)
        return if (child == null) super.dispatchTouchEvent(transformed) else sendToChild(transformed, child)
    }

    /** Moves the event into the child's space (its place, our scroll, its transform), sends it, and moves it back. */
    private fun sendToChild(event: MotionEvent, child: View): Boolean {
        val dx = (scrollX - child.left).toFloat()
        val dy = (scrollY - child.top).toFloat()
        if (!child.hasTransform()) {
            event.offsetLocation(dx, dy)
            val r = child.dispatchTouchEvent(event)
            event.offsetLocation(-dx, -dy)
            return r
        }
        val copy = MotionEvent.obtain(event)
        copy.offsetLocation(dx, dy)
        val inv = Matrix()
        if (child.getMatrix().invert(inv)) copy.transform(inv)
        return child.dispatchTouchEvent(copy)
    }

    // ------------------------------------------------------------------------------------------ hover and generic motion
    override fun dispatchHoverEvent(event: MotionEvent): Boolean {
        val a = event.actionMasked
        if (a == MotionEvent.ACTION_HOVER_EXIT) {
            val old = hoverTarget
            hoverTarget = null
            if (old != null) sendHoverTo(old, event.withAction(MotionEvent.ACTION_HOVER_EXIT))
            return super.dispatchHoverEvent(event)
        }
        val x = event.x
        val y = event.y
        var hit: View? = null
        val order = orderedChildren()
        for (i in order.size - 1 downTo 0) {
            val c = order[i]
            if (canReceivePointerEvents(c) && pointInChild(x, y, c)) { hit = c; break }
        }
        var handled = false
        if (hit !== hoverTarget) {
            hoverTarget?.let { sendHoverTo(it, event.withAction(MotionEvent.ACTION_HOVER_EXIT)) }
            hoverTarget = hit
            if (hit != null) handled = sendHoverTo(hit, event.withAction(MotionEvent.ACTION_HOVER_ENTER))
        } else if (hit != null) {
            handled = sendHoverTo(hit, event)
        }
        if (!handled) handled = super.dispatchHoverEvent(event)
        return handled
    }

    private fun sendHoverTo(child: View, event: MotionEvent): Boolean {
        val copy = MotionEvent.obtain(event)
        copy.offsetLocation((scrollX - child.left).toFloat(), (scrollY - child.top).toFloat())
        if (child.hasTransform()) { val inv = Matrix(); if (child.getMatrix().invert(inv)) copy.transform(inv) }
        return child.dispatchHoverEvent(copy)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.isHoverEvent()) return dispatchHoverEvent(event)
        val x = event.x
        val y = event.y
        val order = orderedChildren()
        for (i in order.size - 1 downTo 0) {
            val c = order[i]
            if (!canReceivePointerEvents(c) || !pointInChild(x, y, c)) continue
            val copy = MotionEvent.obtain(event)
            copy.offsetLocation((scrollX - c.left).toFloat(), (scrollY - c.top).toFloat())
            if (c.dispatchGenericMotionEvent(copy)) return true
            break
        }
        return super.dispatchGenericMotionEvent(event)
    }

    // ------------------------------------------------------------------------------------------ keys
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val info = attachInfo
        val f = info?.focused
        if (f != null && f !== this && isDescendant(f)) { if (f.dispatchKeyEvent(event)) return true }
        return super.dispatchKeyEvent(event)
    }

    private fun isDescendant(v: View): Boolean { var p: ViewParent? = v.parent; while (p != null) { if (p === this) return true; p = p.getParent() }; return false }

    override fun findFocus(): View? {
        if (isFocused) return this
        for (c in children) c.findFocus()?.let { return it }
        return null
    }

    override fun clearFocus() { super.clearFocus(); for (c in children) c.clearFocus() }

    // ------------------------------------------------------------------------------------------ window
    internal override fun dispatchAttachedToWindow(info: AttachInfo, visibility: Int) {
        super.dispatchAttachedToWindow(info, visibility)
        for (c in ArrayList(children)) c.dispatchAttachedToWindow(info, visibility)
    }

    internal override fun dispatchDetachedFromWindow() {
        for (c in ArrayList(children)) c.dispatchDetachedFromWindow()
        super.dispatchDetachedFromWindow()
    }

    internal override fun dispatchWindowFocusChanged(has: Boolean) {
        super.dispatchWindowFocusChanged(has)
        for (c in children) c.dispatchWindowFocusChanged(has)
    }

    internal override fun updateAggregated() {
        super.updateAggregated()
        for (c in children) c.updateAggregated()
    }

    internal override fun dispatchWindowVisibilityChanged(visibility: Int) {
        super.dispatchWindowVisibilityChanged(visibility)
        for (c in children) c.dispatchWindowVisibilityChanged(visibility)
    }

    internal override fun dispatchConfigurationChanged(newConfig: Configuration) {
        super.dispatchConfigurationChanged(newConfig)
        for (c in ArrayList(children)) c.dispatchConfigurationChanged(newConfig)
    }

    override fun dispatchApplyWindowInsets(insets: WindowInsets): WindowInsets {
        var result = super.dispatchApplyWindowInsets(insets)
        // Since Android 11 every child sees the insets the group itself did not take.
        for (c in ArrayList(children)) c.dispatchApplyWindowInsets(result)
        return result
    }

    override fun getChildVisibleRect(child: View, r: Rect, offset: Point?): Boolean = child.getGlobalVisibleRect(r, offset)

    val overlayGroup: ViewGroupOverlay get() = groupOverlay ?: ViewGroupOverlay(this).also { groupOverlay = it }

    protected open fun onChildVisibilityChanged(child: View, oldVisibility: Int, newVisibility: Int) {}

    companion object {
        const val FOCUS_BEFORE_DESCENDANTS = 0x20000
        const val FOCUS_AFTER_DESCENDANTS = 0x40000
        const val FOCUS_BLOCK_DESCENDANTS = 0x60000
        internal const val ALL_POINTER_IDS = -1

        /** The spec a child is measured with, from the parent's spec, the room the parent already spent, and the child's asked size. */
        fun getChildMeasureSpec(spec: Int, padding: Int, childDimension: Int): Int {
            val specMode = MeasureSpec.getMode(spec)
            val specSize = MeasureSpec.getSize(spec)
            val size = max(0, specSize - padding)
            var resultSize = 0
            var resultMode = 0
            when (specMode) {
                MeasureSpec.EXACTLY -> when {
                    childDimension >= 0 -> { resultSize = childDimension; resultMode = MeasureSpec.EXACTLY }
                    childDimension == LayoutParams.MATCH_PARENT -> { resultSize = size; resultMode = MeasureSpec.EXACTLY }
                    childDimension == LayoutParams.WRAP_CONTENT -> { resultSize = size; resultMode = MeasureSpec.AT_MOST }
                }
                MeasureSpec.AT_MOST -> when {
                    childDimension >= 0 -> { resultSize = childDimension; resultMode = MeasureSpec.EXACTLY }
                    childDimension == LayoutParams.MATCH_PARENT -> { resultSize = size; resultMode = MeasureSpec.AT_MOST }
                    childDimension == LayoutParams.WRAP_CONTENT -> { resultSize = size; resultMode = MeasureSpec.AT_MOST }
                }
                MeasureSpec.UNSPECIFIED -> when {
                    childDimension >= 0 -> { resultSize = childDimension; resultMode = MeasureSpec.EXACTLY }
                    else -> { resultSize = 0; resultMode = MeasureSpec.UNSPECIFIED }
                }
            }
            return MeasureSpec.makeMeasureSpec(resultSize, resultMode)
        }
    }
}

/** What is drawn over a view: drawables (and, for a group, views that only draw). */
open class ViewOverlay internal constructor(private val host: View) {
    private val drawables = ArrayList<android.graphics.drawable.Drawable>()
    open fun add(drawable: android.graphics.drawable.Drawable) { if (!drawables.contains(drawable)) { drawables.add(drawable); drawable.setCallback(host); host.invalidate() } }
    open fun remove(drawable: android.graphics.drawable.Drawable) { if (drawables.remove(drawable)) { drawable.setCallback(null); host.invalidate() } }
    open fun clear() { for (d in drawables) d.setCallback(null); drawables.clear(); host.invalidate() }
    internal open fun draw(canvas: Canvas) { for (d in ArrayList(drawables)) d.draw(canvas) }
}

class ViewGroupOverlay internal constructor(private val group: ViewGroup) : ViewOverlay(group) {
    private val views = ArrayList<View>()
    fun add(view: View) { if (!views.contains(view)) { views.add(view); group.invalidate() } }
    fun remove(view: View) { if (views.remove(view)) group.invalidate() }
    internal fun drawViews(canvas: Canvas) { for (v in ArrayList(views)) v.draw(canvas) }
}
