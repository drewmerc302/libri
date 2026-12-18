package android.view

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Message
import kotlin.math.abs
import kotlin.math.sqrt

/** Turns a stream of touch events into taps, double taps, long presses, scrolls and flings. */
class GestureDetector(private val context: Context?, private val listener: OnGestureListener, handler: Handler? = null) {
    interface OnGestureListener {
        fun onDown(e: MotionEvent): Boolean
        fun onShowPress(e: MotionEvent)
        fun onSingleTapUp(e: MotionEvent): Boolean
        fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean
        fun onLongPress(e: MotionEvent)
        fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean
    }

    interface OnDoubleTapListener {
        fun onSingleTapConfirmed(e: MotionEvent): Boolean
        fun onDoubleTap(e: MotionEvent): Boolean
        fun onDoubleTapEvent(e: MotionEvent): Boolean
    }

    interface OnContextClickListener { fun onContextClick(e: MotionEvent): Boolean }

    open class SimpleOnGestureListener : OnGestureListener, OnDoubleTapListener, OnContextClickListener {
        override fun onSingleTapUp(e: MotionEvent): Boolean = false
        override fun onLongPress(e: MotionEvent) {}
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean = false
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean = false
        override fun onShowPress(e: MotionEvent) {}
        override fun onDown(e: MotionEvent): Boolean = false
        override fun onDoubleTap(e: MotionEvent): Boolean = false
        override fun onDoubleTapEvent(e: MotionEvent): Boolean = false
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean = false
        override fun onContextClick(e: MotionEvent): Boolean = false
    }

    constructor(listener: OnGestureListener) : this(null, listener, null)
    constructor(context: Context?, listener: OnGestureListener) : this(context, listener, null)

    private val handler: Handler = handler ?: Handler(Looper.getMainLooper())
    private var doubleTapListener: OnDoubleTapListener? = listener as? OnDoubleTapListener
    private var contextClickListener: OnContextClickListener? = listener as? OnContextClickListener
    private val touchSlopSq: Int
    private val doubleTapTouchSlopSq: Int
    private val doubleTapSlopSq: Int
    private val minFling: Int
    private val maxFling: Int

    private var stillDown = false
    private var deferConfirmSingleTap = false
    private var inLongPress = false
    private var alwaysInTapRegion = false
    private var alwaysInBiggerTapRegion = false
    private var ignoreNextUp = false
    private var currentDown: MotionEvent? = null
    private var previousUp: MotionEvent? = null
    private var isDoubleTapping = false
    private var lastX = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var tracker: VelocityTracker? = null
    private var isLongpressEnabledValue = true

    // Pending timers: the token of the scheduled runnable (cancelled by replacing it).
    private var showPress: Runnable? = null
    private var longPress: Runnable? = null
    private var tap: Runnable? = null

    init {
        val c = ViewConfiguration.get(context ?: android.content.DroidContext())
        val touchSlop = c.scaledTouchSlop
        val doubleTapTouchSlop = c.scaledDoubleTapTouchSlop
        val doubleTapSlop = c.scaledDoubleTapSlop
        minFling = c.scaledMinimumFlingVelocity
        maxFling = c.scaledMaximumFlingVelocity
        touchSlopSq = touchSlop * touchSlop
        doubleTapTouchSlopSq = doubleTapTouchSlop * doubleTapTouchSlop
        doubleTapSlopSq = doubleTapSlop * doubleTapSlop
    }

    fun setOnDoubleTapListener(l: OnDoubleTapListener?) { doubleTapListener = l }
    fun setContextClickListener(l: OnContextClickListener?) { contextClickListener = l }
    var isLongpressEnabled: Boolean
        get() = isLongpressEnabledValue
        set(value) { isLongpressEnabledValue = value }
    fun isLongpressEnabled(): Boolean = isLongpressEnabledValue
    fun setIsLongpressEnabled(v: Boolean) { isLongpressEnabledValue = v }

    private fun cancelTimers() {
        showPress?.let { handler.removeCallbacks(it) }; showPress = null
        longPress?.let { handler.removeCallbacks(it) }; longPress = null
        tap?.let { handler.removeCallbacks(it) }; tap = null
    }

    private fun schedule(at: Long, r: Runnable) { handler.postAtTime(r, at) }

    private fun isConsideredDoubleTap(first: MotionEvent, firstUp: MotionEvent, second: MotionEvent): Boolean {
        if (!alwaysInBiggerTapRegion) return false
        val dt = second.eventTime - firstUp.eventTime
        if (dt > ViewConfiguration.getDoubleTapTimeout() || dt < DOUBLE_TAP_MIN_TIME) return false
        val dx = (first.x - second.x).toInt()
        val dy = (first.y - second.y).toInt()
        return dx * dx + dy * dy < doubleTapSlopSq
    }

    fun onTouchEvent(ev: MotionEvent): Boolean {
        val action = ev.actionMasked
        if (tracker == null) tracker = VelocityTracker.obtain()
        tracker!!.addMovement(ev)
        val pointerUp = action == MotionEvent.ACTION_POINTER_UP
        val skipIndex = if (pointerUp) ev.actionIndex else -1
        val isGeneric = false
        var sumX = 0f
        var sumY = 0f
        var count = 0
        for (i in 0 until ev.pointerCount) {
            if (skipIndex == i) continue
            sumX += ev.getX(i); sumY += ev.getY(i); count++
        }
        val div = if (pointerUp) count else ev.pointerCount
        val focusX = sumX / div
        val focusY = sumY / div
        var handled = false

        when (action) {
            MotionEvent.ACTION_POINTER_DOWN -> {
                downX = focusX; lastX = focusX; downY = focusY; lastY = focusY
                cancelTaps()
            }
            MotionEvent.ACTION_POINTER_UP -> {
                downX = focusX; lastX = focusX; downY = focusY; lastY = focusY
                tracker!!.computeCurrentVelocity(1000, maxFling.toFloat())
                val upIndex = ev.actionIndex
                val id1 = ev.getPointerId(upIndex)
                val x1 = tracker!!.getXVelocity(id1)
                val y1 = tracker!!.getYVelocity(id1)
                for (i in 0 until ev.pointerCount) {
                    if (i == upIndex) continue
                    val id2 = ev.getPointerId(i)
                    val x = x1 * tracker!!.getXVelocity(id2)
                    val y = y1 * tracker!!.getYVelocity(id2)
                    if (x + y < 0) { tracker!!.clear(); break }
                }
            }
            MotionEvent.ACTION_DOWN -> {
                if (doubleTapListener != null) {
                    val hadTap = tap != null
                    tap?.let { handler.removeCallbacks(it) }; tap = null
                    val cd = currentDown
                    val pu = previousUp
                    if (cd != null && pu != null && hadTap && isConsideredDoubleTap(cd, pu, ev)) {
                        isDoubleTapping = true
                        handled = handled or doubleTapListener!!.onDoubleTap(cd)
                        handled = handled or doubleTapListener!!.onDoubleTapEvent(ev)
                    } else {
                        val t = Runnable { tap = null; dispatchSingleTapConfirmed() }
                        tap = t
                        schedule(ev.downTime + ViewConfiguration.getDoubleTapTimeout(), t)
                    }
                }
                downX = focusX; lastX = focusX; downY = focusY; lastY = focusY
                currentDown?.recycle()
                currentDown = MotionEvent.obtain(ev)
                alwaysInTapRegion = true
                alwaysInBiggerTapRegion = true
                stillDown = true
                inLongPress = false
                deferConfirmSingleTap = false
                if (isLongpressEnabledValue) {
                    longPress?.let { handler.removeCallbacks(it) }
                    val lp = Runnable { longPress = null; dispatchLongPress() }
                    longPress = lp
                    schedule(ev.downTime + ViewConfiguration.getTapTimeout() + ViewConfiguration.getLongPressTimeout(), lp)
                }
                showPress?.let { handler.removeCallbacks(it) }
                val sp = Runnable { showPress = null; currentDown?.let { listener.onShowPress(it) } }
                showPress = sp
                schedule(ev.downTime + ViewConfiguration.getTapTimeout(), sp)
                handled = handled or listener.onDown(ev)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!(inLongPress)) {
                    val scrollX = lastX - focusX
                    val scrollY = lastY - focusY
                    if (isDoubleTapping) {
                        handled = handled or doubleTapListener!!.onDoubleTapEvent(ev)
                    } else if (alwaysInTapRegion) {
                        val dx = (focusX - downX).toInt()
                        val dy = (focusY - downY).toInt()
                        val distance = dx * dx + dy * dy
                        if (distance > touchSlopSq) {
                            handled = listener.onScroll(currentDown, ev, scrollX, scrollY)
                            lastX = focusX; lastY = focusY
                            alwaysInTapRegion = false
                            cancelTaps()
                        }
                        if (distance > doubleTapTouchSlopSq) alwaysInBiggerTapRegion = false
                    } else if (abs(scrollX) >= 1 || abs(scrollY) >= 1) {
                        handled = listener.onScroll(currentDown, ev, scrollX, scrollY)
                        lastX = focusX; lastY = focusY
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                stillDown = false
                val currentUp = MotionEvent.obtain(ev)
                if (isDoubleTapping) {
                    handled = handled or doubleTapListener!!.onDoubleTapEvent(ev)
                } else if (inLongPress) {
                    tap?.let { handler.removeCallbacks(it) }; tap = null
                    inLongPress = false
                } else if (alwaysInTapRegion && !ignoreNextUp) {
                    handled = listener.onSingleTapUp(ev)
                    if (deferConfirmSingleTap && doubleTapListener != null) doubleTapListener!!.onSingleTapConfirmed(ev)
                } else if (!ignoreNextUp) {
                    val t = tracker!!
                    val pid = ev.getPointerId(0)
                    t.computeCurrentVelocity(1000, maxFling.toFloat())
                    val vy = t.getYVelocity(pid)
                    val vx = t.getXVelocity(pid)
                    if (abs(vy) > minFling || abs(vx) > minFling) handled = listener.onFling(currentDown, ev, vx, vy)
                }
                previousUp?.recycle()
                previousUp = currentUp
                tracker?.recycle(); tracker = null
                isDoubleTapping = false
                deferConfirmSingleTap = false
                ignoreNextUp = false
                showPress?.let { handler.removeCallbacks(it) }; showPress = null
                longPress?.let { handler.removeCallbacks(it) }; longPress = null
            }
            MotionEvent.ACTION_CANCEL -> cancel()
        }
        return handled
    }

    fun onGenericMotionEvent(ev: MotionEvent): Boolean = false

    private fun cancel() {
        cancelTimers()
        tracker?.recycle(); tracker = null
        isDoubleTapping = false
        stillDown = false
        alwaysInTapRegion = false
        alwaysInBiggerTapRegion = false
        deferConfirmSingleTap = false
        inLongPress = false
        ignoreNextUp = false
    }

    private fun cancelTaps() {
        showPress?.let { handler.removeCallbacks(it) }; showPress = null
        longPress?.let { handler.removeCallbacks(it) }; longPress = null
        tap?.let { handler.removeCallbacks(it) }; tap = null
        isDoubleTapping = false
        alwaysInTapRegion = false
        alwaysInBiggerTapRegion = false
        deferConfirmSingleTap = false
        if (inLongPress) inLongPress = false
    }

    private fun dispatchLongPress() {
        tap?.let { handler.removeCallbacks(it) }; tap = null
        deferConfirmSingleTap = false
        inLongPress = true
        currentDown?.let { listener.onLongPress(it) }
    }

    private fun dispatchSingleTapConfirmed() {
        val l = doubleTapListener ?: return
        if (!stillDown) currentDown?.let { l.onSingleTapConfirmed(it) } else deferConfirmSingleTap = true
    }

    companion object {
        private const val DOUBLE_TAP_MIN_TIME = 40
    }
}

/** Reads two-finger pinches: a scale factor between events and the focal point. */
class ScaleGestureDetector(private val context: Context, private val listener: OnScaleGestureListener) {
    interface OnScaleGestureListener {
        fun onScale(detector: ScaleGestureDetector): Boolean
        fun onScaleBegin(detector: ScaleGestureDetector): Boolean
        fun onScaleEnd(detector: ScaleGestureDetector)
    }

    open class SimpleOnScaleGestureListener : OnScaleGestureListener {
        override fun onScale(detector: ScaleGestureDetector): Boolean = false
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean = true
        override fun onScaleEnd(detector: ScaleGestureDetector) {}
    }

    var focusX = 0f; private set
    var focusY = 0f; private set
    var currentSpan = 0f; private set
    var previousSpan = 0f; private set
    var currentSpanX = 0f; private set
    var currentSpanY = 0f; private set
    var previousSpanX = 0f; private set
    var previousSpanY = 0f; private set
    private var initialSpan = 0f
    var eventTime = 0L; private set
    var previousEventTime = 0L; private set
    var isInProgress = false; private set
    var isQuickScaleEnabled = false
    var isStylusScaleEnabled = false
    private var spanSlop = ViewConfiguration.get(context).scaledTouchSlop * 2
    private var minSpan = ViewConfiguration.get(context).scaledMinimumScalingSpan
    private var inProgressPointer = false

    fun getFocusX(): Float = focusX
    fun getFocusY(): Float = focusY
    fun getCurrentSpan(): Float = currentSpan
    fun getPreviousSpan(): Float = previousSpan
    fun getCurrentSpanX(): Float = currentSpanX
    fun getCurrentSpanY(): Float = currentSpanY
    fun getPreviousSpanX(): Float = previousSpanX
    fun getPreviousSpanY(): Float = previousSpanY
    fun getEventTime(): Long = eventTime
    fun getTimeDelta(): Long = eventTime - previousEventTime
    fun isInProgress(): Boolean = isInProgress
    fun getScaleFactor(): Float = scaleFactor
    val scaleFactor: Float get() = if (previousSpan > 0f) currentSpan / previousSpan else 1f
    fun getMinSpan(): Int = minSpan
    fun setMinSpan(v: Int) { minSpan = v }
    fun getSpanSlop(): Int = spanSlop
    fun setSpanSlop(v: Int) { spanSlop = v }

    fun onTouchEvent(event: MotionEvent): Boolean {
        eventTime = event.eventTime
        val action = event.actionMasked
        val streamComplete = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
        if (action == MotionEvent.ACTION_DOWN || streamComplete) {
            if (isInProgress) { listener.onScaleEnd(this); isInProgress = false; initialSpan = 0f }
            if (streamComplete) return true
        }
        val pointerUp = action == MotionEvent.ACTION_POINTER_UP
        val skip = if (pointerUp) event.actionIndex else -1
        val div = if (pointerUp) event.pointerCount - 1 else event.pointerCount
        var sx = 0f; var sy = 0f
        for (i in 0 until event.pointerCount) { if (i == skip) continue; sx += event.getX(i); sy += event.getY(i) }
        val fx = sx / div
        val fy = sy / div
        var devX = 0f; var devY = 0f
        for (i in 0 until event.pointerCount) { if (i == skip) continue; devX += abs(event.getX(i) - fx); devY += abs(event.getY(i) - fy) }
        val spanX = devX / div * 2
        val spanY = devY / div * 2
        val span = sqrt(spanX * spanX + spanY * spanY)
        val wasInProgress = isInProgress
        focusX = fx; focusY = fy
        if (isInProgress && (span < minSpan || div < 2)) { listener.onScaleEnd(this); isInProgress = false; initialSpan = span }
        if (pointerUp || action == MotionEvent.ACTION_POINTER_DOWN) {
            previousSpanX = spanX; currentSpanX = spanX; previousSpanY = spanY; currentSpanY = spanY; previousSpan = span; currentSpan = span
        }
        if (!isInProgress && span >= minSpan && div >= 2 && (wasInProgress || abs(span - initialSpan) > spanSlop)) {
            previousSpanX = spanX; currentSpanX = spanX; previousSpanY = spanY; currentSpanY = spanY; previousSpan = span; currentSpan = span
            previousEventTime = eventTime
            isInProgress = listener.onScaleBegin(this)
        }
        if (action == MotionEvent.ACTION_MOVE) {
            currentSpanX = spanX; currentSpanY = spanY; currentSpan = span
            var update = true
            if (isInProgress) update = listener.onScale(this)
            if (update) { previousSpanX = currentSpanX; previousSpanY = currentSpanY; previousSpan = currentSpan; previousEventTime = eventTime }
        }
        return true
    }
}
