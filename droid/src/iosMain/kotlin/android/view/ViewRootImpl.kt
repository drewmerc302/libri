package android.view

import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect

/** What a view knows about the window it is attached to: shared by the whole tree. */
class AttachInfo internal constructor(internal val root: ViewRootImpl) {
    internal val handler: android.os.Handler get() = root.handler
    var windowInsets: WindowInsets = WindowInsets.CONSUMED
    internal var focused: View? = null
    internal var windowFocused = true
    internal var windowVisibility = View.VISIBLE
    internal val screenOffset = IntArray(2)
}

/** The parent of a view: a ViewGroup, or (for the window's top view) the root that owns the frame. */
interface ViewParent {
    fun requestLayout()
    fun isLayoutRequested(): Boolean
    fun getParent(): ViewParent?
    fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean)
    fun invalidateChild(child: View, r: Rect?)
    fun requestChildFocus(child: View, focused: View)
    fun clearChildFocus(child: View)
    fun childDrawableStateChanged(child: View) {}
    fun bringChildToFront(child: View) {}
    fun focusSearch(v: View, direction: Int): View? = null
    fun getChildVisibleRect(child: View, r: Rect, offset: android.graphics.Point?): Boolean = false
    fun requestSendAccessibilityEvent(child: View, event: android.view.accessibility.AccessibilityEvent): Boolean = false
}

/**
 * The window's frame: sizes the top view, lays it out when something asked for a layout (or the size changed), counts
 * redraws, and passes insets down. It lives on the Choreographer: [invalidate] and [requestLayout] post one traversal
 * for the next frame, and the traversal bumps [redrawCount] and calls [onRedraw] (the host's Compose frame state).
 */
class ViewRootImpl internal constructor(val context: Context, val decorView: View) : ViewParent {
    internal val handler = android.os.Handler(android.os.Looper.getMainLooper())
    internal val attachInfo = AttachInfo(this)
    private val choreographer = Choreographer.getInstance()

    var width = 0
        private set
    var height = 0
        private set
    private var layoutPending = true
    private var dirty = true
    private var scheduled = false
    private var inTraversal = false
    private var laidOut = false
    private var attached = false
    private val traversal = Runnable { doTraversal() }

    /** How many frames redrew: the host's redraw counter. */
    var redrawCount = 0
        private set
    var layoutCount = 0
        private set
    var onRedraw: (() -> Unit)? = null

    internal val observer = ViewTreeObserver()

    /** Views in the tree that want the screen kept awake. */
    internal val keepAwake = HashSet<View>()

    fun attach() {
        if (attached) return
        attached = true
        decorView.assignParent(this)
        decorView.dispatchAttachedToWindow(attachInfo, View.VISIBLE)
        layoutPending = true
        dirty = true
        schedule()
    }

    fun detach() {
        if (!attached) return
        attached = false
        decorView.dispatchDetachedFromWindow()
        decorView.assignParent(null)
        choreographer.removeCallbacks(Choreographer.CALLBACK_TRAVERSAL, traversal, null)
        scheduled = false
        updateKeepAwake()
    }

    val isAttached: Boolean get() = attached

    fun setSize(w: Int, h: Int) {
        if (w == width && h == height) return
        width = w
        height = h
        layoutPending = true
        dirty = true
        schedule()
    }

    fun setInsets(insets: WindowInsets) {
        if (insets == attachInfo.windowInsets) return
        attachInfo.windowInsets = insets
        decorView.dispatchApplyWindowInsets(insets)
        layoutPending = true
        dirty = true
        schedule()
    }

    internal fun updateConfiguration(newConfig: Configuration) {
        decorView.dispatchConfigurationChanged(newConfig)
    }

    internal fun setWindowFocus(focus: Boolean) {
        if (attachInfo.windowFocused == focus) return
        attachInfo.windowFocused = focus
        decorView.dispatchWindowFocusChanged(focus)
        observer.dispatchWindowFocusChange(focus)
    }

    internal fun setWindowVisibility(visibility: Int) {
        if (attachInfo.windowVisibility == visibility) return
        attachInfo.windowVisibility = visibility
        decorView.dispatchWindowVisibilityChanged(visibility)
    }

    private fun schedule() {
        if (scheduled || !attached) return
        scheduled = true
        choreographer.postCallback(Choreographer.CALLBACK_TRAVERSAL, traversal, null)
    }

    internal fun invalidated() {
        dirty = true
        if (!inTraversal) schedule() else scheduleAgain = true
    }

    private var scheduleAgain = false

    // ---- ViewParent ----
    override fun requestLayout() {
        layoutPending = true
        dirty = true
        if (!inTraversal) schedule() else scheduleAgain = true
    }

    override fun isLayoutRequested(): Boolean = layoutPending
    override fun getParent(): ViewParent? = null
    override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {}
    override fun invalidateChild(child: View, r: Rect?) { invalidated() }
    override fun requestChildFocus(child: View, focused: View) {}
    override fun clearChildFocus(child: View) {}

    val needsLayout: Boolean get() = layoutPending
    val needsRedraw: Boolean get() = dirty
    val hasWork: Boolean get() = layoutPending || dirty

    /** Measures and lays out the whole tree if it was asked to (or the size changed): safe to call from a draw. */
    fun layoutIfNeeded() {
        if (!attached || width <= 0 || height <= 0) return
        if (!layoutPending && laidOut) return
        val wasIn = inTraversal
        inTraversal = true
        try {
            // Layout may ask for a layout again (a child that reacts to its size): a few rounds settle it.
            var rounds = 0
            do {
                layoutPending = false
                decorView.measure(
                    View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
                )
                decorView.layout(0, 0, decorView.measuredWidth, decorView.measuredHeight)
                laidOut = true
                layoutCount++
                observer.dispatchGlobalLayout()
                rounds++
            } while (layoutPending && rounds < 4)
        } finally {
            inTraversal = wasIn
        }
        dirty = true
    }

    private fun doTraversal() {
        scheduled = false
        if (!attached) return
        inTraversal = true
        scheduleAgain = false
        try {
            layoutIfNeeded()
            if (dirty && width > 0 && height > 0) {
                observer.dispatchPreDraw()
                dirty = false
                redrawCount++
                onRedraw?.invoke()
                observer.dispatchDraw()
            }
        } finally {
            inTraversal = false
        }
        updateKeepAwake()
        if (scheduleAgain || layoutPending) schedule()
    }

    /** Draws the tree into `canvas` (the host's), after the layout it is owed. */
    fun draw(canvas: android.graphics.Canvas) {
        val start = android.os.SystemClock.uptimeNanos()
        layoutIfNeeded()
        decorView.computeScroll()
        decorView.drawRoot(canvas)
        (decorView as? DecorView)?.frameDrawn(start, android.os.SystemClock.uptimeNanos(), !drewOnce)
        drewOnce = true
    }

    private var drewOnce = false

    private fun updateKeepAwake() {
        val on = keepAwake.isNotEmpty() && attached
        if (platform.UIKit.UIApplication.sharedApplication.idleTimerDisabled != on) platform.UIKit.UIApplication.sharedApplication.idleTimerDisabled = on
    }

    internal fun keepScreenOnChanged(view: View, on: Boolean) {
        if (on) keepAwake.add(view) else keepAwake.remove(view)
        updateKeepAwake()
    }
}

class ViewTreeObserver internal constructor() {
    fun interface OnGlobalLayoutListener { fun onGlobalLayout() }
    fun interface OnPreDrawListener { fun onPreDraw(): Boolean }
    fun interface OnDrawListener { fun onDraw() }
    fun interface OnScrollChangedListener { fun onScrollChanged() }
    fun interface OnWindowFocusChangeListener { fun onWindowFocusChanged(hasFocus: Boolean) }
    fun interface OnGlobalFocusChangeListener { fun onGlobalFocusChanged(oldFocus: View?, newFocus: View?) }

    private val layout = ArrayList<OnGlobalLayoutListener>()
    private val preDraw = ArrayList<OnPreDrawListener>()
    private val draw = ArrayList<OnDrawListener>()
    private val scroll = ArrayList<OnScrollChangedListener>()
    private val windowFocus = ArrayList<OnWindowFocusChangeListener>()
    private val focus = ArrayList<OnGlobalFocusChangeListener>()
    private var alive = true

    fun isAlive(): Boolean = alive
    val isAlive: Boolean get() = alive
    internal fun kill() { alive = false }

    fun addOnGlobalLayoutListener(l: OnGlobalLayoutListener) { layout.add(l) }
    fun removeOnGlobalLayoutListener(l: OnGlobalLayoutListener) { layout.remove(l) }
    fun addOnPreDrawListener(l: OnPreDrawListener) { preDraw.add(l) }
    fun removeOnPreDrawListener(l: OnPreDrawListener) { preDraw.remove(l) }
    fun addOnDrawListener(l: OnDrawListener) { draw.add(l) }
    fun removeOnDrawListener(l: OnDrawListener) { draw.remove(l) }
    fun addOnScrollChangedListener(l: OnScrollChangedListener) { scroll.add(l) }
    fun removeOnScrollChangedListener(l: OnScrollChangedListener) { scroll.remove(l) }
    fun addOnWindowFocusChangeListener(l: OnWindowFocusChangeListener) { windowFocus.add(l) }
    fun removeOnWindowFocusChangeListener(l: OnWindowFocusChangeListener) { windowFocus.remove(l) }
    fun addOnGlobalFocusChangeListener(l: OnGlobalFocusChangeListener) { focus.add(l) }
    fun removeOnGlobalFocusChangeListener(l: OnGlobalFocusChangeListener) { focus.remove(l) }

    fun dispatchGlobalLayout() { for (l in ArrayList(layout)) l.onGlobalLayout() }
    fun dispatchPreDraw(): Boolean { var cancel = false; for (l in ArrayList(preDraw)) if (!l.onPreDraw()) cancel = true; return cancel }
    fun dispatchDraw() { for (l in ArrayList(draw)) l.onDraw() }
    fun dispatchScroll() { for (l in ArrayList(scroll)) l.onScrollChanged() }
    fun dispatchWindowFocusChange(has: Boolean) { for (l in ArrayList(windowFocus)) l.onWindowFocusChanged(has) }
    fun dispatchFocusChange(old: View?, new: View?) { for (l in ArrayList(focus)) l.onGlobalFocusChanged(old, new) }

    internal fun merge(other: ViewTreeObserver) {
        layout.addAll(other.layout); preDraw.addAll(other.preDraw); draw.addAll(other.draw)
        scroll.addAll(other.scroll); windowFocus.addAll(other.windowFocus); focus.addAll(other.focus)
        other.layout.clear(); other.preDraw.clear(); other.draw.clear(); other.scroll.clear(); other.windowFocus.clear(); other.focus.clear()
        other.alive = false
    }
}
