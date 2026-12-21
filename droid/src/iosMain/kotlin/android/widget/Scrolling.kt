package android.widget

import android.animation.TimeInterpolator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.KeyEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

// ------------------------------------------------------------------------------------------------------ Scrollers

/**
 * The position of something being scrolled over time: a fixed-length glide (startScroll, through an interpolator) or a
 * fling that slows by Android's friction model (distance and duration from the starting speed and the screen's density).
 * `computeScrollOffset` moves it to the current moment.
 */
open class Scroller constructor(context: Context, private val interpolator: TimeInterpolator? = null, flywheel: Boolean = true) {
    private val density = context.resources.displayMetrics.density.let { if (it <= 0f) 1f else it }
    private val physicalCoeff = 9.80665f * 39.37f * density * 160f * 0.84f
    private var friction = ViewConfiguration.getScrollFriction()

    private var mode = SCROLL_MODE
    private var startX = 0
    private var startY = 0
    private var finalXValue = 0
    private var finalYValue = 0
    private var currXValue = 0
    private var currYValue = 0
    private var minX = Int.MIN_VALUE
    private var maxX = Int.MAX_VALUE
    private var minY = Int.MIN_VALUE
    private var maxY = Int.MAX_VALUE
    private var startTime = 0L
    private var durationValue = 0
    private var finished = true
    private var velocityX = 0f
    private var velocityY = 0f
    private var flingDx = 0
    private var flingDy = 0
    private var overX = 0
    private var overY = 0

    /** What time it is for this scroller; tests replace it. */
    internal var clock: () -> Long = { SystemClock.uptimeMillis() }

    fun isFinished(): Boolean = finished
    val isFinished: Boolean get() = finished
    fun forceFinished(finished: Boolean) { this.finished = finished }
    fun getDuration(): Int = durationValue
    val duration: Int get() = durationValue
    fun getCurrX(): Int = currXValue
    fun getCurrY(): Int = currYValue
    val currX: Int get() = currXValue
    val currY: Int get() = currYValue
    fun getStartX(): Int = startX
    fun getStartY(): Int = startY
    fun getFinalX(): Int = finalXValue
    fun getFinalY(): Int = finalYValue
    var finalX: Int
        get() = finalXValue
        set(value) { setFinalX(value) }
    var finalY: Int
        get() = finalYValue
        set(value) { setFinalY(value) }
    fun getCurrVelocity(): Float {
        if (finished) return 0f
        if (mode == SCROLL_MODE) return 0f
        val t = (clock() - startTime).toFloat() / max(1, durationValue)
        val rest = 1f - t.coerceIn(0f, 1f)
        return sqrt(velocityX * velocityX + velocityY * velocityY) * rest * rest
    }
    val currVelocity: Float get() = getCurrVelocity()
    fun setFriction(f: Float) { friction = f }
    fun timePassed(): Int = (clock() - startTime).toInt()

    fun setFinalX(x: Int) { finalXValue = x; flingDx = finalXValue - startX; finished = false }
    fun setFinalY(y: Int) { finalYValue = y; flingDy = finalYValue - startY; finished = false }

    fun extendDuration(extend: Int) { durationValue = timePassed() + extend; finished = false }

    open fun abortAnimation() {
        currXValue = finalXValue
        currYValue = finalYValue
        finished = true
    }

    fun startScroll(startX: Int, startY: Int, dx: Int, dy: Int) = startScroll(startX, startY, dx, dy, DEFAULT_DURATION)

    open fun startScroll(startX: Int, startY: Int, dx: Int, dy: Int, duration: Int) {
        mode = SCROLL_MODE
        finished = false
        durationValue = duration
        startTime = clock()
        this.startX = startX; this.startY = startY
        finalXValue = startX + dx; finalYValue = startY + dy
        currXValue = startX; currYValue = startY
        flingDx = dx; flingDy = dy
    }

    fun fling(startX: Int, startY: Int, velocityX: Int, velocityY: Int, minX: Int, maxX: Int, minY: Int, maxY: Int) =
        fling(startX, startY, velocityX, velocityY, minX, maxX, minY, maxY, 0, 0)

    open fun fling(startX: Int, startY: Int, velocityX: Int, velocityY: Int, minX: Int, maxX: Int, minY: Int, maxY: Int, overX: Int, overY: Int) {
        mode = FLING_MODE
        finished = false
        this.startX = startX; this.startY = startY
        this.minX = minX; this.maxX = maxX; this.minY = minY; this.maxY = maxY
        this.overX = overX; this.overY = overY
        this.velocityX = velocityX.toFloat(); this.velocityY = velocityY.toFloat()
        startTime = clock()
        val v = max(abs(velocityX), abs(velocityY)).toFloat()
        if (v == 0f) { durationValue = 0; finalXValue = startX; finalYValue = startY; currXValue = startX; currYValue = startY; finished = true; return }
        durationValue = splineDuration(v)
        val total = splineDistance(v)
        val ux = velocityX / v
        val uy = velocityY / v
        flingDx = (total * ux).roundToInt()
        flingDy = (total * uy).roundToInt()
        finalXValue = (startX + flingDx).coerceIn(minX, maxX)
        finalYValue = (startY + flingDy).coerceIn(minY, maxY)
        flingDx = finalXValue - startX
        flingDy = finalYValue - startY
        currXValue = startX; currYValue = startY
    }

    /** Moves to this moment; false when the scroll is over. */
    open fun computeScrollOffset(): Boolean {
        if (finished) return false
        val passed = (clock() - startTime).toInt()
        if (passed < durationValue) {
            val t = passed.toFloat() / durationValue
            val f = if (mode == SCROLL_MODE) (interpolator?.getInterpolation(t) ?: viscous(t)) else flingCurve(t)
            currXValue = startX + (flingDx * f).roundToInt()
            currYValue = startY + (flingDy * f).roundToInt()
        } else {
            currXValue = finalXValue
            currYValue = finalYValue
            finished = true
        }
        return true
    }

    private fun decelerationRate() = (ln(0.78) / ln(0.9)).toFloat()
    private fun splineL(v: Float): Double = ln(0.35 * abs(v) / (friction * physicalCoeff))
    private fun splineDuration(v: Float): Int = (1000.0 * exp(splineL(v) / (decelerationRate() - 1.0))).toInt()
    private fun splineDistance(v: Float): Float = (friction * physicalCoeff * exp(decelerationRate() / (decelerationRate() - 1.0) * splineL(v))).toFloat()

    /** A fling slows steadily: distance covered at fraction `t` of its time (a cubic ease-out, as the spline's shape). */
    private fun flingCurve(t: Float): Float = 1f - (1f - t).pow(3)
    private fun viscous(t: Float): Float {
        // The glide that eases out with Android's viscous fluid shape.
        val x = t * 8f
        val v = if (x < 1f) x - (1f - exp(-x)) else { val s = 0.36787945f; s + (1f - exp(1f - x)) * (1f - s) }
        return (v * VISCOUS_NORMALIZE).coerceIn(0f, 1f)
    }

    companion object {
        private const val SCROLL_MODE = 0
        private const val FLING_MODE = 1
        const val DEFAULT_DURATION = 250
        private val VISCOUS_NORMALIZE: Float = run {
            var x = 8f
            val start = 0.36787945f
            val e = 1f - exp(1f - x)
            1f / (start + e * (1f - start))
        }
    }
}

/** A Scroller that can also run past its bounds and spring back (the overscroll glow's partner). */
open class OverScroller constructor(context: Context, interpolator: TimeInterpolator? = null, flywheel: Boolean = true) : Scroller(context, interpolator, flywheel) {
    private var overScrolled = false
    fun isOverScrolled(): Boolean = overScrolled
    fun springBack(startX: Int, startY: Int, minX: Int, maxX: Int, minY: Int, maxY: Int): Boolean {
        val tx = startX.coerceIn(minX, maxX)
        val ty = startY.coerceIn(minY, maxY)
        if (tx == startX && ty == startY) return false
        startScroll(startX, startY, tx - startX, ty - startY, 200)
        overScrolled = true
        return true
    }
    fun notifyHorizontalEdgeReached(startX: Int, finalX: Int, overX: Int) { forceFinished(true) }
    fun notifyVerticalEdgeReached(startY: Int, finalY: Int, overY: Int) { forceFinished(true) }
    fun hasOverscrolled(): Boolean = overScrolled
}

// ------------------------------------------------------------------------------------------------------ EdgeEffect

/**
 * The glow at the edge of something pulled past its end. Here a plain translucent arc whose height follows the pull and
 * which fades when released; there is no stretch effect (Android 12's).
 */
class EdgeEffect(context: Context) {
    private var w = 0
    private var h = 0
    private var pull = 0f
    private var fade = 0f
    private var releasedAt = 0L
    private var state = IDLE
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    var color: Int = 0x66AAAAAA
    var maxHeight: Int = Int.MAX_VALUE

    fun setSize(width: Int, height: Int) { w = width; h = height }
    fun isFinished(): Boolean = state == IDLE
    val isFinished: Boolean get() = state == IDLE
    fun finish() { state = IDLE; pull = 0f; fade = 0f }
    fun setColor(c: Int) { color = c }
    fun getColor(): Int = color

    fun onPull(deltaDistance: Float) = onPull(deltaDistance, 0.5f)
    fun onPull(deltaDistance: Float, displacement: Float) { onPullDistance(deltaDistance, displacement) }

    /** Takes the pull (as a fraction of the size); returns how much of it the effect used. */
    fun onPullDistance(deltaDistance: Float, displacement: Float): Float {
        pull = (pull + deltaDistance).coerceIn(0f, 1f)
        fade = 1f
        state = PULL
        return deltaDistance
    }

    fun getDistance(): Float = pull
    fun onRelease() { if (state == PULL) { state = RECEDE; releasedAt = SystemClock.uptimeMillis() } }
    fun onAbsorb(velocity: Int) { pull = (velocity / 8000f).coerceIn(0.05f, 0.6f); fade = 1f; state = RECEDE; releasedAt = SystemClock.uptimeMillis() }

    /** Draws the glow at the top of the canvas (turn the canvas for another edge); true while it still changes. */
    fun draw(canvas: Canvas): Boolean {
        if (state == IDLE || w <= 0) return false
        if (state == RECEDE) {
            val t = ((SystemClock.uptimeMillis() - releasedAt) / 400f).coerceIn(0f, 1f)
            fade = 1f - t
            if (t >= 1f) { finish(); return false }
        }
        val a = ((color ushr 24) * fade * min(1f, pull * 2f + 0.3f)).toInt().coerceIn(0, 255)
        paint.color = (color and 0x00FFFFFF) or (a shl 24)
        val glow = min(h.toFloat(), maxHeight.toFloat()) * 0.25f * pull.coerceAtLeast(0.1f)
        rect.set(-w * 0.5f, -glow * 2f, w * 1.5f, glow)
        canvas.drawOval(rect, paint)
        return true
    }

    companion object {
        private const val IDLE = 0
        private const val PULL = 1
        private const val RECEDE = 2
    }
}

// -------------------------------------------------------------------------------------------------- scroll views

/**
 * The shared part of ScrollView and HorizontalScrollView: one child, measured without a limit along the scrolling axis,
 * dragged by touch, thrown by a fling, clamped to its range. (Named for what it is: it has no Android counterpart.)
 */
abstract class DroidScrollContainer(context: Context, private val vertical: Boolean) : FrameLayout(context) {
    private val scroller = OverScroller(context)
    private var tracker: VelocityTracker? = null
    private var dragging = false
    private var lastMotion = 0f
    private var activePointer = MotionEvent.INVALID_POINTER_ID
    private var fillViewport = false
    private var smoothEnabled = true
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFling = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val maxFling = ViewConfiguration.get(context).scaledMaximumFlingVelocity
    private var lastSmooth = 0L
    private val edgeStart = EdgeEffect(context)
    private val edgeEnd = EdgeEffect(context)

    var isFillViewport: Boolean
        get() = fillViewport
        set(value) { if (fillViewport != value) { fillViewport = value; requestLayout() } }
    fun isFillViewport(): Boolean = fillViewport
    fun setFillViewport(v: Boolean) { isFillViewport = v }
    var isSmoothScrollingEnabled: Boolean
        get() = smoothEnabled
        set(value) { smoothEnabled = value }
    fun isSmoothScrollingEnabled(): Boolean = smoothEnabled
    fun setSmoothScrollingEnabled(v: Boolean) { smoothEnabled = v }

    private fun axisScroll() = if (vertical) scrollY else scrollX
    private fun contentSize(): Int {
        val c = getChildAt(0) ?: return 0
        val lp = c.layoutParams as MarginLayoutParams
        return if (vertical) c.height + lp.topMargin + lp.bottomMargin else c.width + lp.leftMargin + lp.rightMargin
    }
    private fun viewport(): Int = if (vertical) height - paddingTop - paddingBottom else width - paddingLeft - paddingRight

    /** How far the content can be scrolled along the axis (0 when it fits). */
    fun getScrollRange(): Int = if (childCount == 0) 0 else max(0, contentSize() - viewport())
    val scrollRange: Int get() = getScrollRange()

    private fun moveTo(pos: Int) {
        val p = pos.coerceIn(0, getScrollRange())
        if (vertical) scrollTo(scrollX, p) else scrollTo(p, scrollY)
    }

    override fun scrollTo(x: Int, y: Int) {
        // A scroll view clamps; the child's own size is the limit.
        if (childCount == 0) { super.scrollTo(0, 0); return }
        val range = getScrollRange()
        if (vertical) super.scrollTo(0, y.coerceIn(0, range)) else super.scrollTo(x.coerceIn(0, range), 0)
    }

    // ---- measure ----
    override fun measureChild(child: View, parentWidthMeasureSpec: Int, parentHeightMeasureSpec: Int) {
        val lp = child.layoutParams!!
        if (vertical) {
            val w = getChildMeasureSpec(parentWidthMeasureSpec, paddingLeft + paddingRight, lp.width)
            val h = MeasureSpec.makeMeasureSpec(max(0, MeasureSpec.getSize(parentHeightMeasureSpec) - paddingTop - paddingBottom), MeasureSpec.UNSPECIFIED)
            child.measure(w, h)
        } else {
            val h = getChildMeasureSpec(parentHeightMeasureSpec, paddingTop + paddingBottom, lp.height)
            val w = MeasureSpec.makeMeasureSpec(max(0, MeasureSpec.getSize(parentWidthMeasureSpec) - paddingLeft - paddingRight), MeasureSpec.UNSPECIFIED)
            child.measure(w, h)
        }
    }

    override fun measureChildWithMargins(child: View, parentWidthMeasureSpec: Int, widthUsed: Int, parentHeightMeasureSpec: Int, heightUsed: Int) {
        val lp = child.layoutParams as MarginLayoutParams
        if (vertical) {
            val w = getChildMeasureSpec(parentWidthMeasureSpec, paddingLeft + paddingRight + lp.leftMargin + lp.rightMargin + widthUsed, lp.width)
            val h = MeasureSpec.makeMeasureSpec(max(0, MeasureSpec.getSize(parentHeightMeasureSpec) - (paddingTop + paddingBottom + lp.topMargin + lp.bottomMargin) - heightUsed), MeasureSpec.UNSPECIFIED)
            child.measure(w, h)
        } else {
            val h = getChildMeasureSpec(parentHeightMeasureSpec, paddingTop + paddingBottom + lp.topMargin + lp.bottomMargin + heightUsed, lp.height)
            val w = MeasureSpec.makeMeasureSpec(max(0, MeasureSpec.getSize(parentWidthMeasureSpec) - (paddingLeft + paddingRight + lp.leftMargin + lp.rightMargin) - widthUsed), MeasureSpec.UNSPECIFIED)
            child.measure(w, h)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        if (!fillViewport) return
        val axisSpec = if (vertical) heightMeasureSpec else widthMeasureSpec
        if (MeasureSpec.getMode(axisSpec) == MeasureSpec.UNSPECIFIED) return
        if (childCount > 0) {
            val child = getChildAt(0)!!
            val lp = child.layoutParams as MarginLayoutParams
            val own = if (vertical) measuredHeight else measuredWidth
            val childAxis = if (vertical) child.measuredHeight else child.measuredWidth
            if (childAxis < own) {
                if (vertical) {
                    val w = getChildMeasureSpec(widthMeasureSpec, paddingLeft + paddingRight + lp.leftMargin + lp.rightMargin, lp.width)
                    child.measure(w, MeasureSpec.makeMeasureSpec(own - paddingTop - paddingBottom - lp.topMargin - lp.bottomMargin, MeasureSpec.EXACTLY))
                } else {
                    val h = getChildMeasureSpec(heightMeasureSpec, paddingTop + paddingBottom + lp.topMargin + lp.bottomMargin, lp.height)
                    child.measure(MeasureSpec.makeMeasureSpec(own - paddingLeft - paddingRight - lp.leftMargin - lp.rightMargin, MeasureSpec.EXACTLY), h)
                }
            }
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        // A shorter child leaves the position inside the new range.
        if (childCount > 0) { if (vertical) scrollTo(scrollX, scrollY) else scrollTo(scrollX, scrollY) }
    }

    // ---- touch ----
    private fun pos(e: MotionEvent, i: Int) = if (vertical) e.getY(i) else e.getX(i)

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        val action = ev.actionMasked
        if (action == MotionEvent.ACTION_MOVE && dragging) return true
        when (action) {
            MotionEvent.ACTION_MOVE -> {
                val id = activePointer
                if (id == MotionEvent.INVALID_POINTER_ID) return false
                val i = ev.findPointerIndex(id)
                if (i < 0) return false
                val p = pos(ev, i)
                if (abs(p - lastMotion) > slop && getScrollRange() > 0) {
                    dragging = true
                    lastMotion = p
                    tracker = tracker ?: VelocityTracker.obtain()
                    tracker!!.addMovement(ev)
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
            }
            MotionEvent.ACTION_DOWN -> {
                lastMotion = pos(ev, 0)
                activePointer = ev.getPointerId(0)
                tracker?.recycle()
                tracker = VelocityTracker.obtain()
                tracker!!.addMovement(ev)
                // A touch on a gliding view stops it and is a drag at once.
                dragging = !scroller.isFinished()
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP -> {
                dragging = false
                activePointer = MotionEvent.INVALID_POINTER_ID
                tracker?.recycle(); tracker = null
            }
            MotionEvent.ACTION_POINTER_UP -> onSecondaryPointerUp(ev)
        }
        return dragging
    }

    private fun onSecondaryPointerUp(ev: MotionEvent) {
        val index = ev.actionIndex
        if (ev.getPointerId(index) == activePointer) {
            val newIndex = if (index == 0) 1 else 0
            lastMotion = pos(ev, newIndex)
            activePointer = ev.getPointerId(newIndex)
            tracker?.clear()
        }
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (tracker == null) tracker = VelocityTracker.obtain()
        tracker!!.addMovement(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (childCount == 0) return false
                dragging = !scroller.isFinished()
                if (dragging) parent?.requestDisallowInterceptTouchEvent(true)
                if (!scroller.isFinished()) scroller.abortAnimation()
                lastMotion = pos(ev, 0)
                activePointer = ev.getPointerId(0)
            }
            MotionEvent.ACTION_MOVE -> {
                val i = ev.findPointerIndex(activePointer)
                if (i < 0) return true
                val p = pos(ev, i)
                var delta = (lastMotion - p).toInt()
                if (!dragging && abs(delta) > slop && getScrollRange() > 0) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    dragging = true
                    delta = if (delta > 0) delta - slop else delta + slop
                }
                if (dragging) {
                    lastMotion = p
                    val before = axisScroll()
                    moveTo(before + delta)
                    // What the drag asked for beyond the end feeds the glow.
                    val over = before + delta - axisScroll()
                    if (over != 0) {
                        val size = (if (vertical) height else width).toFloat()
                        if (over < 0) edgeStart.onPullDistance(-over / size, 0.5f) else edgeEnd.onPullDistance(over / size, 0.5f)
                        if (overScrollMode != OVER_SCROLL_NEVER) invalidate()
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    val t = tracker!!
                    t.computeCurrentVelocity(1000, maxFling.toFloat())
                    val v = (if (vertical) t.getYVelocity(activePointer) else t.getXVelocity(activePointer)).toInt()
                    if (abs(v) > minFling) fling(-v)
                    endDrag()
                }
            }
            MotionEvent.ACTION_CANCEL -> endDrag()
            MotionEvent.ACTION_POINTER_DOWN -> {
                val index = ev.actionIndex
                lastMotion = pos(ev, index)
                activePointer = ev.getPointerId(index)
            }
            MotionEvent.ACTION_POINTER_UP -> {
                onSecondaryPointerUp(ev)
                val i = ev.findPointerIndex(activePointer)
                if (i >= 0) lastMotion = pos(ev, i)
            }
        }
        return true
    }

    private fun endDrag() {
        dragging = false
        activePointer = MotionEvent.INVALID_POINTER_ID
        tracker?.recycle(); tracker = null
        edgeStart.onRelease(); edgeEnd.onRelease()
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_SCROLL && !dragging) {
            val axis = if (vertical) MotionEvent.AXIS_VSCROLL else MotionEvent.AXIS_HSCROLL
            val v = event.getAxisValue(axis)
            if (v != 0f) {
                val delta = (-v * ViewConfiguration.get(context).scaledVerticalScrollFactor).toInt()
                moveTo(axisScroll() + delta)
                return true
            }
        }
        return super.onGenericMotionEvent(event)
    }

    // ---- fling and smooth scroll ----
    open fun fling(velocity: Int) {
        if (childCount == 0) return
        val range = getScrollRange()
        if (vertical) scroller.fling(scrollX, scrollY, 0, velocity, 0, 0, 0, range, 0, 0)
        else scroller.fling(scrollX, scrollY, velocity, 0, 0, range, 0, 0, 0, 0)
        postInvalidateOnAnimation()
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            val x = scroller.currX
            val y = scroller.currY
            if (x != scrollX || y != scrollY) scrollTo(x, y)
            if (!scroller.isFinished()) postInvalidateOnAnimation()
        }
    }

    fun smoothScrollTo(x: Int, y: Int) = smoothScrollBy(x - scrollX, y - scrollY)

    fun smoothScrollBy(dx: Int, dy: Int) {
        if (childCount == 0) return
        if (!smoothEnabled) { scrollBy(dx, dy); return }
        val range = getScrollRange()
        val now = SystemClock.uptimeMillis()
        if (now - lastSmooth > ANIMATED_SCROLL_GAP) {
            if (vertical) {
                val target = (scrollY + dy).coerceIn(0, range)
                scroller.startScroll(scrollX, scrollY, 0, target - scrollY)
            } else {
                val target = (scrollX + dx).coerceIn(0, range)
                scroller.startScroll(scrollX, scrollY, target - scrollX, 0)
            }
            postInvalidateOnAnimation()
        } else {
            if (!scroller.isFinished()) scroller.abortAnimation()
            scrollBy(dx, dy)
        }
        lastSmooth = SystemClock.uptimeMillis()
    }

    /**
     * A key that scrolls: the arrows along its axis by a step (to the end with Alt), space by a page (back with Shift),
     * page up and down by a page, home and end to the ends. Only a key going down; false when nothing can scroll.
     */
    open fun executeKeyEvent(event: KeyEvent): Boolean {
        if (getScrollRange() <= 0 || event.action != KeyEvent.ACTION_DOWN) return false
        val back = if (vertical) View.FOCUS_UP else View.FOCUS_LEFT
        val on = if (vertical) View.FOCUS_DOWN else View.FOCUS_RIGHT
        val backKey = if (vertical) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_LEFT
        val onKey = if (vertical) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_RIGHT
        return when (event.keyCode) {
            backKey -> if (event.isAltPressed()) fullScroll(back) else arrowScroll(back)
            onKey -> if (event.isAltPressed()) fullScroll(on) else arrowScroll(on)
            KeyEvent.KEYCODE_SPACE -> { pageScroll(if (event.isShiftPressed()) back else on); true }
            KeyEvent.KEYCODE_PAGE_UP -> pageScroll(back)
            KeyEvent.KEYCODE_PAGE_DOWN -> pageScroll(on)
            KeyEvent.KEYCODE_MOVE_HOME -> fullScroll(back)
            KeyEvent.KEYCODE_MOVE_END -> fullScroll(on)
            else -> false
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean = super.dispatchKeyEvent(event) || executeKeyEvent(event)

    fun fullScroll(direction: Int): Boolean {
        val down = direction == View.FOCUS_DOWN || direction == View.FOCUS_RIGHT
        val target = if (down) getScrollRange() else 0
        if (vertical) smoothScrollTo(0, target) else smoothScrollTo(target, 0)
        return axisScroll() != target
    }

    fun pageScroll(direction: Int): Boolean {
        val down = direction == View.FOCUS_DOWN || direction == View.FOCUS_RIGHT
        val page = viewport()
        val target = (axisScroll() + if (down) page else -page).coerceIn(0, getScrollRange())
        if (vertical) smoothScrollTo(0, target) else smoothScrollTo(target, 0)
        return target != axisScroll()
    }

    fun arrowScroll(direction: Int): Boolean {
        val down = direction == View.FOCUS_DOWN || direction == View.FOCUS_RIGHT
        val step = getMaxScrollAmount()
        val target = (axisScroll() + if (down) step else -step).coerceIn(0, getScrollRange())
        if (target == axisScroll()) return false
        if (vertical) smoothScrollBy(0, target - axisScroll()) else smoothScrollBy(target - axisScroll(), 0)
        return true
    }

    fun getMaxScrollAmount(): Int = (MAX_SCROLL_FACTOR * (if (vertical) height else width)).toInt()

    override fun canScrollVertically(direction: Int): Boolean = vertical && super.canScrollVertically(direction)
    override fun canScrollHorizontally(direction: Int): Boolean = !vertical && super.canScrollHorizontally(direction)
    override fun computeVerticalScrollRange(): Int = if (!vertical) super.computeVerticalScrollRange() else max(0, if (childCount == 0) height else contentSize() + paddingTop + paddingBottom)
    override fun computeVerticalScrollOffset(): Int = if (!vertical) super.computeVerticalScrollOffset() else max(0, scrollY)
    override fun computeHorizontalScrollRange(): Int = if (vertical) super.computeHorizontalScrollRange() else max(0, if (childCount == 0) width else contentSize() + paddingLeft + paddingRight)
    override fun computeHorizontalScrollOffset(): Int = if (vertical) super.computeHorizontalScrollOffset() else max(0, scrollX)

    override fun onDrawForeground(canvas: Canvas) {
        super.onDrawForeground(canvas)
        if (overScrollMode == OVER_SCROLL_NEVER) return
        if (!edgeStart.isFinished()) {
            val s = canvas.save()
            if (vertical) { canvas.translate(scrollX.toFloat(), scrollY.toFloat()) } else { canvas.translate(scrollX.toFloat(), scrollY.toFloat() + height); canvas.rotate(-90f); }
            edgeStart.setSize(if (vertical) width else height, if (vertical) height else width)
            if (edgeStart.draw(canvas)) postInvalidateOnAnimation()
            canvas.restoreToCount(s)
        }
        if (!edgeEnd.isFinished()) {
            val s = canvas.save()
            if (vertical) { canvas.translate(scrollX.toFloat() + width, scrollY.toFloat() + height); canvas.rotate(180f) }
            else { canvas.translate(scrollX.toFloat() + width, scrollY.toFloat()); canvas.rotate(90f) }
            edgeEnd.setSize(if (vertical) width else height, if (vertical) height else width)
            if (edgeEnd.draw(canvas)) postInvalidateOnAnimation()
            canvas.restoreToCount(s)
        }
    }

    override fun getAccessibilityClassName(): CharSequence = if (vertical) "android.widget.ScrollView" else "android.widget.HorizontalScrollView"

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        val range = getScrollRange()
        if (range > 0) {
            info.isScrollable = true
            if (axisScroll() > 0) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
            if (axisScroll() < range) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        }
    }

    companion object {
        private const val ANIMATED_SCROLL_GAP = 250L
        private const val MAX_SCROLL_FACTOR = 0.5f
    }
}

open class ScrollView(context: Context) : DroidScrollContainer(context, true)
open class HorizontalScrollView(context: Context) : DroidScrollContainer(context, false)
