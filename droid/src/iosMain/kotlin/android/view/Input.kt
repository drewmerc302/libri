package android.view

import android.content.Context
import android.graphics.Rect
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import platform.UIKit.UIImpactFeedbackGenerator
import platform.UIKit.UIImpactFeedbackStyle
import platform.UIKit.UINotificationFeedbackGenerator
import platform.UIKit.UINotificationFeedbackType
import platform.UIKit.UISelectionFeedbackGenerator

// ---------------------------------------------------------------------------------------------------- KeyEvent

class KeyEvent {
    private var downTimeValue = 0L
    private var eventTimeValue = 0L
    private var actionValue = 0
    private var keyCodeValue = 0
    private var repeatValue = 0
    private var metaValue = 0
    private var flagsValue = 0

    constructor(action: Int, code: Int) { actionValue = action; keyCodeValue = code }
    constructor(downTime: Long, eventTime: Long, action: Int, code: Int, repeat: Int) : this(downTime, eventTime, action, code, repeat, 0)
    constructor(downTime: Long, eventTime: Long, action: Int, code: Int, repeat: Int, metaState: Int) {
        downTimeValue = downTime; eventTimeValue = eventTime; actionValue = action; keyCodeValue = code; repeatValue = repeat; metaValue = metaState
    }
    constructor(other: KeyEvent) : this(other.downTimeValue, other.eventTimeValue, other.actionValue, other.keyCodeValue, other.repeatValue, other.metaValue)

    val action: Int get() = actionValue
    fun getAction(): Int = actionValue
    val keyCode: Int get() = keyCodeValue
    fun getKeyCode(): Int = keyCodeValue
    val repeatCount: Int get() = repeatValue
    fun getRepeatCount(): Int = repeatValue
    val metaState: Int get() = metaValue
    fun getMetaState(): Int = metaValue
    val downTime: Long get() = downTimeValue
    fun getDownTime(): Long = downTimeValue
    val eventTime: Long get() = eventTimeValue
    fun getEventTime(): Long = eventTimeValue
    val flags: Int get() = flagsValue
    fun getFlags(): Int = flagsValue
    val scanCode: Int get() = 0
    val deviceId: Int get() = 0
    val source: Int get() = 0x101
    fun getSource(): Int = source
    var unicode: Int = 0
    fun getUnicodeChar(): Int = unicode
    fun getUnicodeChar(metaState: Int): Int = unicode
    val unicodeChar: Int get() = unicode
    fun isShiftPressed(): Boolean = metaValue and META_SHIFT_ON != 0
    fun isCtrlPressed(): Boolean = metaValue and META_CTRL_ON != 0
    fun isAltPressed(): Boolean = metaValue and META_ALT_ON != 0
    fun isMetaPressed(): Boolean = metaValue and META_META_ON != 0
    val isShiftPressed: Boolean get() = isShiftPressed()
    val isCtrlPressed: Boolean get() = isCtrlPressed()
    val isAltPressed: Boolean get() = isAltPressed()
    val isMetaPressed: Boolean get() = isMetaPressed()
    fun hasModifiers(modifiers: Int): Boolean = metaValue and modifiers == modifiers
    fun hasNoModifiers(): Boolean = metaValue and (META_SHIFT_ON or META_CTRL_ON or META_ALT_ON or META_META_ON) == 0
    fun isCanceled(): Boolean = flagsValue and FLAG_CANCELED != 0
    fun isLongPress(): Boolean = flagsValue and FLAG_LONG_PRESS != 0
    fun startTracking() {}
    fun isTracking(): Boolean = false

    override fun toString(): String = "KeyEvent { action=$actionValue, keyCode=$keyCodeValue, repeatCount=$repeatValue, metaState=$metaValue }"

    companion object {
        const val ACTION_DOWN = 0
        const val ACTION_UP = 1
        const val ACTION_MULTIPLE = 2
        const val FLAG_EDITOR_ACTION = 0x10
        const val FLAG_CANCELED = 0x20
        const val FLAG_LONG_PRESS = 0x80
        const val FLAG_CANCELED_LONG_PRESS = 0x100
        const val META_SHIFT_ON = 0x1
        const val META_ALT_ON = 0x2
        const val META_SYM_ON = 0x4
        const val META_CTRL_ON = 0x1000
        const val META_META_ON = 0x10000
        const val KEYCODE_UNKNOWN = 0
        const val KEYCODE_HOME = 3
        const val KEYCODE_BACK = 4
        const val KEYCODE_0 = 7
        const val KEYCODE_9 = 16
        const val KEYCODE_DPAD_UP = 19
        const val KEYCODE_DPAD_DOWN = 20
        const val KEYCODE_DPAD_LEFT = 21
        const val KEYCODE_DPAD_RIGHT = 22
        const val KEYCODE_DPAD_CENTER = 23
        const val KEYCODE_VOLUME_UP = 24
        const val KEYCODE_VOLUME_DOWN = 25
        const val KEYCODE_A = 29
        const val KEYCODE_Z = 54
        const val KEYCODE_COMMA = 55
        const val KEYCODE_PERIOD = 56
        const val KEYCODE_TAB = 61
        const val KEYCODE_SPACE = 62
        const val KEYCODE_ENTER = 66
        const val KEYCODE_DEL = 67
        const val KEYCODE_MENU = 82
        const val KEYCODE_SEARCH = 84
        const val KEYCODE_MEDIA_PLAY_PAUSE = 85
        const val KEYCODE_MEDIA_NEXT = 87
        const val KEYCODE_MEDIA_PREVIOUS = 88
        const val KEYCODE_PAGE_UP = 92
        const val KEYCODE_PAGE_DOWN = 93
        const val KEYCODE_ESCAPE = 111
        const val KEYCODE_FORWARD_DEL = 112
        const val KEYCODE_MOVE_HOME = 122
        const val KEYCODE_MOVE_END = 123
        const val KEYCODE_MEDIA_PLAY = 126
        const val KEYCODE_MEDIA_PAUSE = 127
        const val KEYCODE_NUMPAD_ENTER = 160
    }
}

// ----------------------------------------------------------------------------------------------- VelocityTracker

/**
 * A pointer's speed from its recent positions: a quadratic least-squares fit of position over time across the last 100 ms
 * of samples, read at the newest one. A pause of 40 ms or more between samples starts the fit over.
 */
class VelocityTracker private constructor() {
    private class Track {
        val t = ArrayList<Long>()
        val x = ArrayList<Float>()
        val y = ArrayList<Float>()
    }

    private val tracks = HashMap<Int, Track>()
    private val vx = HashMap<Int, Float>()
    private val vy = HashMap<Int, Float>()

    fun clear() { tracks.clear(); vx.clear(); vy.clear() }
    fun recycle() { clear() }

    fun addMovement(event: MotionEvent) {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) clear()
        // Only the pointers still down feed it (a lifted one's speed is not asked for again).
        val n = event.pointerCount
        val h = event.historySize
        for (i in 0 until n) {
            val id = event.getPointerId(i)
            for (j in 0 until h) add(id, event.getHistoricalEventTime(j), event.getHistoricalX(i, j), event.getHistoricalY(i, j))
            add(id, event.eventTime, event.getX(i), event.getY(i))
        }
    }

    private fun add(id: Int, time: Long, x: Float, y: Float) {
        val tr = tracks.getOrPut(id) { Track() }
        if (tr.t.isNotEmpty() && time - tr.t.last() >= ASSUME_STOPPED_MS) { tr.t.clear(); tr.x.clear(); tr.y.clear() }
        tr.t.add(time); tr.x.add(x); tr.y.add(y)
        while (tr.t.size > MAX_SAMPLES) { tr.t.removeAt(0); tr.x.removeAt(0); tr.y.removeAt(0) }
    }

    fun computeCurrentVelocity(units: Int) = computeCurrentVelocity(units, Float.MAX_VALUE)

    fun computeCurrentVelocity(units: Int, maxVelocity: Float) {
        vx.clear(); vy.clear()
        for ((id, tr) in tracks) {
            val (ax, ay) = fit(tr)
            vx[id] = (ax * units / 1000f).coerceIn(-maxVelocity, maxVelocity)
            vy[id] = (ay * units / 1000f).coerceIn(-maxVelocity, maxVelocity)
        }
    }

    val xVelocity: Float get() = getXVelocity(firstId())
    val yVelocity: Float get() = getYVelocity(firstId())
    fun getXVelocity(): Float = xVelocity
    fun getYVelocity(): Float = yVelocity
    fun getXVelocity(id: Int): Float = vx[id] ?: 0f
    fun getYVelocity(id: Int): Float = vy[id] ?: 0f
    private fun firstId(): Int = tracks.keys.minOrNull() ?: 0

    /** Velocity in units per second by the track's samples inside the 100 ms horizon (x, y). */
    private fun fit(tr: Track): Pair<Float, Float> {
        val last = tr.t.lastOrNull() ?: return 0f to 0f
        val idx = tr.t.indices.filter { last - tr.t[it] <= HORIZON_MS }
        if (idx.size < 2) return 0f to 0f
        val ts = DoubleArray(idx.size) { (tr.t[idx[it]] - last) / 1000.0 }
        return slope(ts, DoubleArray(idx.size) { tr.x[idx[it]].toDouble() }).toFloat() * 1000f to
            slope(ts, DoubleArray(idx.size) { tr.y[idx[it]].toDouble() }).toFloat() * 1000f
    }

    /** d/dt at t = 0 (the newest sample, per second) of the best quadratic (a line for two samples), divided by 1000 to stay in per-ms. */
    private fun slope(t: DoubleArray, p: DoubleArray): Double {
        val n = t.size
        if (n == 2) {
            val dt = t[1] - t[0]
            return if (dt == 0.0) 0.0 else (p[1] - p[0]) / dt / 1000.0
        }
        // Normal equations for p = a + b t + c t^2.
        var s0 = n.toDouble(); var s1 = 0.0; var s2 = 0.0; var s3 = 0.0; var s4 = 0.0
        var r0 = 0.0; var r1 = 0.0; var r2 = 0.0
        for (i in 0 until n) {
            val ti = t[i]; val t2 = ti * ti
            s1 += ti; s2 += t2; s3 += t2 * ti; s4 += t2 * t2
            r0 += p[i]; r1 += p[i] * ti; r2 += p[i] * t2
        }
        val m = arrayOf(doubleArrayOf(s0, s1, s2, r0), doubleArrayOf(s1, s2, s3, r1), doubleArrayOf(s2, s3, s4, r2))
        for (c in 0 until 3) {
            var piv = c
            for (r in c + 1 until 3) if (abs(m[r][c]) > abs(m[piv][c])) piv = r
            if (abs(m[piv][c]) < 1e-12) return (p[n - 1] - p[0]) / (t[n - 1] - t[0]).let { if (it == 0.0) 1.0 else it } / 1000.0
            val tmp = m[c]; m[c] = m[piv]; m[piv] = tmp
            for (r in c + 1 until 3) {
                val f = m[r][c] / m[c][c]
                for (k in c until 4) m[r][k] -= f * m[c][k]
            }
        }
        val c2 = m[2][3] / m[2][2]
        val c1 = (m[1][3] - m[1][2] * c2) / m[1][1]
        return c1 / 1000.0
    }

    companion object {
        private const val HORIZON_MS = 100L
        private const val ASSUME_STOPPED_MS = 40L
        private const val MAX_SAMPLES = 20
        fun obtain(): VelocityTracker = VelocityTracker()
    }
}

// ------------------------------------------------------------------------------------------- ViewConfiguration

/** The touch constants of Android's defaults (dp) times this screen's density, in pixels. */
class ViewConfiguration private constructor(context: Context) {
    private val density = context.resources.displayMetrics.density.let { if (it <= 0f) 1f else it }
    private fun px(dp: Float) = (dp * density + 0.5f).toInt()

    val scaledTouchSlop: Int = px(8f)
    val scaledPagingTouchSlop: Int = px(16f)
    val scaledDoubleTapSlop: Int = px(100f)
    val scaledDoubleTapTouchSlop: Int = px(8f)
    val scaledMinimumScalingSpan: Int = px(27f)
    fun getScaledDoubleTapTouchSlop(): Int = scaledDoubleTapTouchSlop
    fun getScaledMinimumScalingSpan(): Int = scaledMinimumScalingSpan
    val scaledEdgeSlop: Int = px(12f)
    val scaledWindowTouchSlop: Int = px(16f)
    val scaledHoverSlop: Int = px(4f)
    val scaledMinimumFlingVelocity: Int = px(50f)
    val scaledMaximumFlingVelocity: Int = px(8000f)
    val scaledOverscrollDistance: Int = 0
    val scaledOverflingDistance: Int = px(6f)
    val scaledFadingEdgeLength: Int = px(12f)
    val scaledScrollBarSize: Int = px(4f)
    val scaledTouchSlopValue: Int get() = scaledTouchSlop
    val scaledMaximumDrawingCacheSize: Int = 480 * 800 * 4
    val scaledHorizontalScrollFactor: Float = 64f * density
    val scaledVerticalScrollFactor: Float = 64f * density
    val scaledAmbiguousGestureMultiplier: Float = 2f

    fun getScaledTouchSlop(): Int = scaledTouchSlop
    fun getScaledPagingTouchSlop(): Int = scaledPagingTouchSlop
    fun getScaledDoubleTapSlop(): Int = scaledDoubleTapSlop
    fun getScaledEdgeSlop(): Int = scaledEdgeSlop
    fun getScaledWindowTouchSlop(): Int = scaledWindowTouchSlop
    fun getScaledHoverSlop(): Int = scaledHoverSlop
    fun getScaledMinimumFlingVelocity(): Int = scaledMinimumFlingVelocity
    fun getScaledMaximumFlingVelocity(): Int = scaledMaximumFlingVelocity
    fun getScaledOverscrollDistance(): Int = scaledOverscrollDistance
    fun getScaledOverflingDistance(): Int = scaledOverflingDistance
    fun getScaledFadingEdgeLength(): Int = scaledFadingEdgeLength
    fun getScaledScrollBarSize(): Int = scaledScrollBarSize
    fun getScaledHorizontalScrollFactor(): Float = scaledHorizontalScrollFactor
    fun getScaledVerticalScrollFactor(): Float = scaledVerticalScrollFactor
    fun hasPermanentMenuKey(): Boolean = false

    companion object {
        private var cached: ViewConfiguration? = null
        fun get(context: Context): ViewConfiguration = cached ?: ViewConfiguration(context).also { cached = it }

        fun getTapTimeout(): Int = 100
        fun getLongPressTimeout(): Int = 500
        fun getDoubleTapTimeout(): Int = 300
        fun getDoubleTapMinTime(): Int = 40
        fun getJumpTapTimeout(): Int = 500
        fun getKeyRepeatTimeout(): Int = 400
        fun getKeyRepeatDelay(): Int = 50
        fun getPressedStateDuration(): Int = 64
        fun getScrollFriction(): Float = 0.015f
        fun getScrollBarFadeDuration(): Int = 250
        fun getScrollDefaultDelay(): Int = 300
        fun getZoomControlsTimeout(): Long = 3000L
        fun getGlobalActionKeyTimeout(): Long = 500L
        const val TAP_TIMEOUT = 100
    }
}

// -------------------------------------------------------------------------------------------------- Haptics

object HapticFeedbackConstants {
    const val NO_HAPTICS = -1
    const val LONG_PRESS = 0
    const val VIRTUAL_KEY = 1
    const val KEYBOARD_TAP = 3
    const val CLOCK_TICK = 4
    const val CALENDAR_DATE = 5
    const val CONTEXT_CLICK = 6
    const val KEYBOARD_RELEASE = 7
    const val VIRTUAL_KEY_RELEASE = 8
    const val TEXT_HANDLE_MOVE = 9
    const val GESTURE_START = 12
    const val GESTURE_END = 13
    const val CONFIRM = 16
    const val REJECT = 17
    const val TOGGLE_ON = 21
    const val TOGGLE_OFF = 22
    const val GESTURE_THRESHOLD_ACTIVATE = 23
    const val GESTURE_THRESHOLD_DEACTIVATE = 24
    const val DRAG_START = 25
    const val SEGMENT_TICK = 27
    const val SEGMENT_FREQUENT_TICK = 26
    const val FLAG_IGNORE_VIEW_SETTING = 1
    const val FLAG_IGNORE_GLOBAL_SETTING = 2
    const val KEYBOARD_PRESS = 3

    /** The UIKit feedback each constant stands for; the last one played is kept for tests. */
    var lastPlayed: Int = NO_HAPTICS
        internal set

    internal fun play(constant: Int) {
        lastPlayed = constant
        when (constant) {
            NO_HAPTICS -> {}
            LONG_PRESS, DRAG_START, GESTURE_START -> UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleMedium).impactOccurred()
            CONFIRM, TOGGLE_ON, GESTURE_END -> UINotificationFeedbackGenerator().notificationOccurred(UINotificationFeedbackType.UINotificationFeedbackTypeSuccess)
            REJECT -> UINotificationFeedbackGenerator().notificationOccurred(UINotificationFeedbackType.UINotificationFeedbackTypeError)
            CLOCK_TICK, CALENDAR_DATE, TEXT_HANDLE_MOVE, SEGMENT_TICK, SEGMENT_FREQUENT_TICK, TOGGLE_OFF,
            GESTURE_THRESHOLD_ACTIVATE, GESTURE_THRESHOLD_DEACTIVATE -> UISelectionFeedbackGenerator().selectionChanged()
            CONTEXT_CLICK -> UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleRigid).impactOccurred()
            else -> UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleLight).impactOccurred()
        }
    }
}

// --------------------------------------------------------------------------------------------------- Gravity

object Gravity {
    const val NO_GRAVITY = 0x0000
    const val AXIS_SPECIFIED = 0x0001
    const val AXIS_PULL_BEFORE = 0x0002
    const val AXIS_PULL_AFTER = 0x0004
    const val AXIS_CLIP = 0x0008
    const val AXIS_X_SHIFT = 0
    const val AXIS_Y_SHIFT = 4
    const val TOP = (AXIS_PULL_BEFORE or AXIS_SPECIFIED) shl AXIS_Y_SHIFT
    const val BOTTOM = (AXIS_PULL_AFTER or AXIS_SPECIFIED) shl AXIS_Y_SHIFT
    const val LEFT = (AXIS_PULL_BEFORE or AXIS_SPECIFIED) shl AXIS_X_SHIFT
    const val RIGHT = (AXIS_PULL_AFTER or AXIS_SPECIFIED) shl AXIS_X_SHIFT
    const val CENTER_VERTICAL = AXIS_SPECIFIED shl AXIS_Y_SHIFT
    const val FILL_VERTICAL = TOP or BOTTOM
    const val CENTER_HORIZONTAL = AXIS_SPECIFIED shl AXIS_X_SHIFT
    const val FILL_HORIZONTAL = LEFT or RIGHT
    const val CENTER = CENTER_VERTICAL or CENTER_HORIZONTAL
    const val FILL = FILL_VERTICAL or FILL_HORIZONTAL
    const val CLIP_VERTICAL = 0x80
    const val CLIP_HORIZONTAL = 0x08
    const val RELATIVE_LAYOUT_DIRECTION = 0x00800000
    const val HORIZONTAL_GRAVITY_MASK = (AXIS_SPECIFIED or AXIS_PULL_BEFORE or AXIS_PULL_AFTER) shl AXIS_X_SHIFT
    const val VERTICAL_GRAVITY_MASK = (AXIS_SPECIFIED or AXIS_PULL_BEFORE or AXIS_PULL_AFTER) shl AXIS_Y_SHIFT
    const val DISPLAY_CLIP_VERTICAL = 0x10000000
    const val DISPLAY_CLIP_HORIZONTAL = 0x01000000
    const val START = RELATIVE_LAYOUT_DIRECTION or LEFT
    const val END = RELATIVE_LAYOUT_DIRECTION or RIGHT
    const val RELATIVE_HORIZONTAL_GRAVITY_MASK = START or END

    /** Places a `w` x `h` object in `container` by `gravity` (layout direction: left to right). */
    fun apply(gravity: Int, w: Int, h: Int, container: Rect, outRect: Rect) = apply(gravity, w, h, container, 0, 0, outRect)

    fun apply(gravity: Int, w: Int, h: Int, container: Rect, xAdj: Int, yAdj: Int, outRect: Rect) {
        val g = getAbsoluteGravity(gravity, 0)
        when (g and ((AXIS_PULL_BEFORE or AXIS_PULL_AFTER) shl AXIS_X_SHIFT)) {
            0 -> {
                outRect.left = container.left + (container.right - container.left - w) / 2 + xAdj
                outRect.right = outRect.left + w
                if (g and CLIP_HORIZONTAL == CLIP_HORIZONTAL) {
                    outRect.left = max(outRect.left, container.left); outRect.right = min(outRect.right, container.right)
                }
            }
            AXIS_PULL_BEFORE shl AXIS_X_SHIFT -> {
                outRect.left = container.left + xAdj
                outRect.right = outRect.left + w
                if (g and CLIP_HORIZONTAL == CLIP_HORIZONTAL) outRect.right = min(outRect.right, container.right)
            }
            AXIS_PULL_AFTER shl AXIS_X_SHIFT -> {
                outRect.right = container.right - xAdj
                outRect.left = outRect.right - w
                if (g and CLIP_HORIZONTAL == CLIP_HORIZONTAL) outRect.left = max(outRect.left, container.left)
            }
            else -> { outRect.left = container.left + xAdj; outRect.right = container.right + xAdj }
        }
        when (g and ((AXIS_PULL_BEFORE or AXIS_PULL_AFTER) shl AXIS_Y_SHIFT)) {
            0 -> {
                outRect.top = container.top + (container.bottom - container.top - h) / 2 + yAdj
                outRect.bottom = outRect.top + h
                if (g and CLIP_VERTICAL == CLIP_VERTICAL) {
                    outRect.top = max(outRect.top, container.top); outRect.bottom = min(outRect.bottom, container.bottom)
                }
            }
            AXIS_PULL_BEFORE shl AXIS_Y_SHIFT -> {
                outRect.top = container.top + yAdj
                outRect.bottom = outRect.top + h
                if (g and CLIP_VERTICAL == CLIP_VERTICAL) outRect.bottom = min(outRect.bottom, container.bottom)
            }
            AXIS_PULL_AFTER shl AXIS_Y_SHIFT -> {
                outRect.bottom = container.bottom - yAdj
                outRect.top = outRect.bottom - h
                if (g and CLIP_VERTICAL == CLIP_VERTICAL) outRect.top = max(outRect.top, container.top)
            }
            else -> { outRect.top = container.top + yAdj; outRect.bottom = container.bottom + yAdj }
        }
    }

    /** START and END as LEFT and RIGHT (layout direction 0 is left to right; 1, right to left). */
    fun getAbsoluteGravity(gravity: Int, layoutDirection: Int): Int {
        var result = gravity
        if (result and RELATIVE_LAYOUT_DIRECTION > 0) {
            if (result and AXIS_PULL_BEFORE shl AXIS_X_SHIFT != 0) {
                result = result and (AXIS_PULL_BEFORE shl AXIS_X_SHIFT).inv()
                result = result or (if (layoutDirection == 1) RIGHT else LEFT)
            } else if (result and AXIS_PULL_AFTER shl AXIS_X_SHIFT != 0) {
                result = result and (AXIS_PULL_AFTER shl AXIS_X_SHIFT).inv()
                result = result or (if (layoutDirection == 1) LEFT else RIGHT)
            }
            result = result and RELATIVE_LAYOUT_DIRECTION.inv()
        }
        return result
    }

    fun isVertical(gravity: Int): Boolean = gravity > 0 && (gravity and VERTICAL_GRAVITY_MASK) != 0
    fun isHorizontal(gravity: Int): Boolean = gravity > 0 && (gravity and RELATIVE_HORIZONTAL_GRAVITY_MASK) != 0
}
