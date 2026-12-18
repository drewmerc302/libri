package android.view

import android.graphics.Matrix

/**
 * A touch, mouse or hover event: an action, the pointers that are down with their positions (pixels), and the samples
 * that came between the last event and this one (the history). Coordinates are in the receiving view's space: a parent
 * moves an event into a child's space with [offsetLocation] before it hands it down.
 */
class MotionEvent private constructor() {
    class PointerCoords() {
        var x = 0f
        var y = 0f
        var pressure = 1f
        var size = 1f
        constructor(other: PointerCoords) : this() { copyFrom(other) }
        fun copyFrom(other: PointerCoords) { x = other.x; y = other.y; pressure = other.pressure; size = other.size }
        fun getAxisValue(axis: Int): Float = when (axis) { AXIS_X -> x; AXIS_Y -> y; AXIS_PRESSURE -> pressure; AXIS_SIZE -> size; else -> 0f }
        fun setAxisValue(axis: Int, value: Float) { when (axis) { AXIS_X -> x = value; AXIS_Y -> y = value; AXIS_PRESSURE -> pressure = value; AXIS_SIZE -> size = value } }
        fun clear() { x = 0f; y = 0f; pressure = 1f; size = 1f }
    }

    class PointerProperties() {
        var id = 0
        var toolType = TOOL_TYPE_UNKNOWN
        constructor(other: PointerProperties) : this() { copyFrom(other) }
        fun copyFrom(other: PointerProperties) { id = other.id; toolType = other.toolType }
        fun clear() { id = 0; toolType = TOOL_TYPE_UNKNOWN }
    }

    /** One moment: the time and, per pointer in order, x, y, pressure, size (raw: before the location offset). */
    internal class Sample(val time: Long, val x: FloatArray, val y: FloatArray, val pressure: FloatArray, val size: FloatArray) {
        fun copy() = Sample(time, x.copyOf(), y.copyOf(), pressure.copyOf(), size.copyOf())
    }

    private var actionValue = 0
    private var downTimeValue = 0L
    private var metaStateValue = 0
    private var buttonStateValue = 0
    private var edgeFlagsValue = 0
    private var flagsValue = 0
    private var sourceValue = SOURCE_TOUCHSCREEN
    private var deviceIdValue = 0
    private var actionButtonValue = 0
    private var ids = IntArray(0)
    private var tools = IntArray(0)
    private var samples = ArrayList<Sample>()
    private var offX = 0f
    private var offY = 0f
    private var vscroll = 0f
    private var hscroll = 0f

    // ---- the event ----
    var action: Int
        get() = actionValue
        set(value) { actionValue = value }
    fun getAction(): Int = actionValue
    fun setAction(a: Int) { actionValue = a }
    val actionMasked: Int get() = actionValue and ACTION_MASK
    fun getActionMasked(): Int = actionMasked
    val actionIndex: Int get() = (actionValue and ACTION_POINTER_INDEX_MASK) shr ACTION_POINTER_INDEX_SHIFT
    fun getActionIndex(): Int = actionIndex
    val downTime: Long get() = downTimeValue
    fun getDownTime(): Long = downTimeValue
    val eventTime: Long get() = samples.last().time
    fun getEventTime(): Long = eventTime
    val metaState: Int get() = metaStateValue
    fun getMetaState(): Int = metaStateValue
    val buttonState: Int get() = buttonStateValue
    fun getButtonState(): Int = buttonStateValue
    fun isButtonPressed(button: Int): Boolean = button != 0 && (buttonStateValue and button) == button
    val actionButton: Int get() = actionButtonValue
    fun getActionButton(): Int = actionButtonValue
    val edgeFlags: Int get() = edgeFlagsValue
    fun getEdgeFlags(): Int = edgeFlagsValue
    fun setEdgeFlags(f: Int) { edgeFlagsValue = f }
    val flags: Int get() = flagsValue
    fun getFlags(): Int = flagsValue
    var source: Int
        get() = sourceValue
        set(value) { sourceValue = value }
    fun getSource(): Int = sourceValue
    fun setSource(s: Int) { sourceValue = s }
    fun isFromSource(s: Int): Boolean = (sourceValue and s) == s
    val deviceId: Int get() = deviceIdValue
    fun getDeviceId(): Int = deviceIdValue
    val xPrecision: Float get() = 1f
    val yPrecision: Float get() = 1f
    fun getXPrecision(): Float = 1f
    fun getYPrecision(): Float = 1f
    fun isHoverEvent(): Boolean = actionMasked == ACTION_HOVER_MOVE || actionMasked == ACTION_HOVER_ENTER || actionMasked == ACTION_HOVER_EXIT

    // ---- pointers ----
    val pointerCount: Int get() = ids.size
    fun getPointerCount(): Int = ids.size
    fun getPointerId(pointerIndex: Int): Int = ids[pointerIndex]
    fun getToolType(pointerIndex: Int): Int = tools[pointerIndex]
    fun findPointerIndex(pointerId: Int): Int = ids.indexOf(pointerId)

    private fun now() = samples.last()
    val x: Float get() = getX(0)
    val y: Float get() = getY(0)
    fun getX(): Float = getX(0)
    fun getY(): Float = getY(0)
    fun getX(pointerIndex: Int): Float = now().x[pointerIndex] + offX
    fun getY(pointerIndex: Int): Float = now().y[pointerIndex] + offY
    val rawX: Float get() = getRawX(0)
    val rawY: Float get() = getRawY(0)
    fun getRawX(): Float = getRawX(0)
    fun getRawY(): Float = getRawY(0)
    fun getRawX(pointerIndex: Int): Float = now().x[pointerIndex]
    fun getRawY(pointerIndex: Int): Float = now().y[pointerIndex]
    val pressure: Float get() = getPressure(0)
    fun getPressure(): Float = getPressure(0)
    fun getPressure(pointerIndex: Int): Float = now().pressure[pointerIndex]
    val size: Float get() = getSize(0)
    fun getSize(): Float = getSize(0)
    fun getSize(pointerIndex: Int): Float = now().size[pointerIndex]

    fun getAxisValue(axis: Int): Float = getAxisValue(axis, 0)
    fun getAxisValue(axis: Int, pointerIndex: Int): Float = when (axis) {
        AXIS_X -> getX(pointerIndex); AXIS_Y -> getY(pointerIndex)
        AXIS_PRESSURE -> getPressure(pointerIndex); AXIS_SIZE -> getSize(pointerIndex)
        AXIS_VSCROLL -> vscroll; AXIS_HSCROLL -> hscroll
        else -> 0f
    }

    fun getPointerCoords(pointerIndex: Int, outPointerCoords: PointerCoords) {
        outPointerCoords.x = getX(pointerIndex); outPointerCoords.y = getY(pointerIndex)
        outPointerCoords.pressure = getPressure(pointerIndex); outPointerCoords.size = getSize(pointerIndex)
    }

    fun getPointerProperties(pointerIndex: Int, outPointerProperties: PointerProperties) {
        outPointerProperties.id = ids[pointerIndex]; outPointerProperties.toolType = tools[pointerIndex]
    }

    // ---- history ----
    val historySize: Int get() = samples.size - 1
    fun getHistorySize(): Int = historySize
    fun getHistoricalEventTime(pos: Int): Long = samples[pos].time
    fun getHistoricalX(pos: Int): Float = getHistoricalX(0, pos)
    fun getHistoricalY(pos: Int): Float = getHistoricalY(0, pos)
    fun getHistoricalX(pointerIndex: Int, pos: Int): Float = samples[pos].x[pointerIndex] + offX
    fun getHistoricalY(pointerIndex: Int, pos: Int): Float = samples[pos].y[pointerIndex] + offY
    fun getHistoricalPressure(pointerIndex: Int, pos: Int): Float = samples[pos].pressure[pointerIndex]
    fun getHistoricalSize(pointerIndex: Int, pos: Int): Float = samples[pos].size[pointerIndex]
    fun getHistoricalAxisValue(axis: Int, pointerIndex: Int, pos: Int): Float = when (axis) {
        AXIS_X -> getHistoricalX(pointerIndex, pos); AXIS_Y -> getHistoricalY(pointerIndex, pos)
        AXIS_PRESSURE -> getHistoricalPressure(pointerIndex, pos); AXIS_SIZE -> getHistoricalSize(pointerIndex, pos)
        else -> 0f
    }

    // ---- moving it ----
    fun offsetLocation(deltaX: Float, deltaY: Float) { offX += deltaX; offY += deltaY }
    fun setLocation(x: Float, y: Float) { offX = x - now().x[0]; offY = y - now().y[0] }

    /** Maps every point (and the history) through the matrix. */
    fun transform(matrix: Matrix) {
        for (s in samples) {
            for (i in s.x.indices) {
                val p = floatArrayOf(s.x[i] + offX, s.y[i] + offY)
                matrix.mapPoints(p)
                s.x[i] = p[0] - offX; s.y[i] = p[1] - offY
            }
        }
    }

    fun addBatch(eventTime: Long, x: Float, y: Float, pressure: Float, size: Float, metaState: Int) {
        val n = ids.size
        val last = now()
        val s = last.copy()
        s.x[0] = x - offX; s.y[0] = y - offY
        if (n > 0) { s.pressure[0] = pressure; s.size[0] = size }
        samples.add(Sample(eventTime, s.x, s.y, s.pressure, s.size))
    }

    // ---- copies ----
    fun recycle() {}
    fun copy(): MotionEvent = obtain(this)
    fun clone(): MotionEvent = obtain(this)

    /** This event as the given pointers only (an id mask), with an action to match: the part one child is told. */
    internal fun split(idBits: Int): MotionEvent {
        val keep = ids.indices.filter { (idBits and (1 shl ids[it])) != 0 }
        val e = MotionEvent()
        e.actionValue = actionValue
        e.downTimeValue = downTimeValue; e.metaStateValue = metaStateValue; e.buttonStateValue = buttonStateValue
        e.edgeFlagsValue = edgeFlagsValue; e.flagsValue = flagsValue; e.sourceValue = sourceValue; e.deviceIdValue = deviceIdValue
        e.offX = offX; e.offY = offY
        e.ids = IntArray(keep.size) { ids[keep[it]] }
        e.tools = IntArray(keep.size) { tools[keep[it]] }
        e.samples = ArrayList(samples.map { s ->
            Sample(s.time, FloatArray(keep.size) { s.x[keep[it]] }, FloatArray(keep.size) { s.y[keep[it]] },
                FloatArray(keep.size) { s.pressure[keep[it]] }, FloatArray(keep.size) { s.size[keep[it]] })
        })
        val masked = actionMasked
        if (masked == ACTION_POINTER_DOWN || masked == ACTION_POINTER_UP) {
            val changed = ids[actionIndex]
            val newIndex = e.findPointerIndex(changed)
            e.actionValue = if (newIndex < 0) ACTION_MOVE
            else if (e.ids.size == 1) (if (masked == ACTION_POINTER_DOWN) ACTION_DOWN else ACTION_UP)
            else masked or (newIndex shl ACTION_POINTER_INDEX_SHIFT)
        }
        return e
    }

    /** Which pointer ids this event has, as a bit mask. */
    internal fun idBits(): Int { var b = 0; for (id in ids) b = b or (1 shl id); return b }

    /** The id of the pointer an ACTION_POINTER_* names, as a one-bit mask. */
    internal fun actionIdBit(): Int = 1 shl ids[actionIndex]

    /** The event as the same one for a different action (for ACTION_CANCEL to a child). */
    internal fun withAction(a: Int): MotionEvent { val e = obtain(this); e.actionValue = a; return e }

    internal fun setScroll(h: Float, v: Float) { hscroll = h; vscroll = v }

    override fun toString(): String {
        val sb = StringBuilder("MotionEvent { action=").append(actionToString(actionValue))
        for (i in ids.indices) sb.append(", id[$i]=${ids[i]}, x[$i]=${getX(i)}, y[$i]=${getY(i)}")
        return sb.append(", eventTime=$eventTime, downTime=$downTimeValue }").toString()
    }

    companion object {
        const val ACTION_MASK = 0xff
        const val ACTION_DOWN = 0
        const val ACTION_UP = 1
        const val ACTION_MOVE = 2
        const val ACTION_CANCEL = 3
        const val ACTION_OUTSIDE = 4
        const val ACTION_POINTER_DOWN = 5
        const val ACTION_POINTER_UP = 6
        const val ACTION_HOVER_MOVE = 7
        const val ACTION_SCROLL = 8
        const val ACTION_HOVER_ENTER = 9
        const val ACTION_HOVER_EXIT = 10
        const val ACTION_BUTTON_PRESS = 11
        const val ACTION_BUTTON_RELEASE = 12
        const val ACTION_POINTER_INDEX_MASK = 0xff00
        const val ACTION_POINTER_INDEX_SHIFT = 8

        const val EDGE_TOP = 1
        const val EDGE_BOTTOM = 2
        const val EDGE_LEFT = 4
        const val EDGE_RIGHT = 8
        const val FLAG_WINDOW_IS_OBSCURED = 1

        const val BUTTON_PRIMARY = 1
        const val BUTTON_SECONDARY = 2
        const val BUTTON_TERTIARY = 4
        const val BUTTON_BACK = 8
        const val BUTTON_FORWARD = 16
        const val BUTTON_STYLUS_PRIMARY = 32
        const val BUTTON_STYLUS_SECONDARY = 64

        const val TOOL_TYPE_UNKNOWN = 0
        const val TOOL_TYPE_FINGER = 1
        const val TOOL_TYPE_STYLUS = 2
        const val TOOL_TYPE_MOUSE = 3
        const val TOOL_TYPE_ERASER = 4

        const val AXIS_X = 0
        const val AXIS_Y = 1
        const val AXIS_PRESSURE = 2
        const val AXIS_SIZE = 3
        const val AXIS_VSCROLL = 9
        const val AXIS_HSCROLL = 10

        const val INVALID_POINTER_ID = -1

        const val SOURCE_UNKNOWN = 0
        const val SOURCE_TOUCHSCREEN = 0x1002
        const val SOURCE_MOUSE = 0x2002
        const val SOURCE_STYLUS = 0x4002
        const val SOURCE_TRACKBALL = 0x10004
        const val SOURCE_TOUCHPAD = 0x100008

        fun actionToString(action: Int): String = when (action) {
            ACTION_DOWN -> "ACTION_DOWN"; ACTION_UP -> "ACTION_UP"; ACTION_CANCEL -> "ACTION_CANCEL"; ACTION_OUTSIDE -> "ACTION_OUTSIDE"
            ACTION_MOVE -> "ACTION_MOVE"; ACTION_HOVER_MOVE -> "ACTION_HOVER_MOVE"; ACTION_SCROLL -> "ACTION_SCROLL"
            ACTION_HOVER_ENTER -> "ACTION_HOVER_ENTER"; ACTION_HOVER_EXIT -> "ACTION_HOVER_EXIT"
            else -> when (action and ACTION_MASK) {
                ACTION_POINTER_DOWN -> "ACTION_POINTER_DOWN(${(action and ACTION_POINTER_INDEX_MASK) shr ACTION_POINTER_INDEX_SHIFT})"
                ACTION_POINTER_UP -> "ACTION_POINTER_UP(${(action and ACTION_POINTER_INDEX_MASK) shr ACTION_POINTER_INDEX_SHIFT})"
                else -> action.toString()
            }
        }

        fun obtain(downTime: Long, eventTime: Long, action: Int, x: Float, y: Float, metaState: Int): MotionEvent =
            obtain(downTime, eventTime, action, x, y, 1f, 1f, metaState, 1f, 1f, 0, 0)

        fun obtain(downTime: Long, eventTime: Long, action: Int, x: Float, y: Float, pressure: Float, size: Float, metaState: Int,
                   xPrecision: Float, yPrecision: Float, deviceId: Int, edgeFlags: Int): MotionEvent {
            val e = MotionEvent()
            e.downTimeValue = downTime; e.actionValue = action; e.metaStateValue = metaState; e.deviceIdValue = deviceId; e.edgeFlagsValue = edgeFlags
            e.ids = intArrayOf(0); e.tools = intArrayOf(TOOL_TYPE_FINGER)
            e.samples.add(Sample(eventTime, floatArrayOf(x), floatArrayOf(y), floatArrayOf(pressure), floatArrayOf(size)))
            return e
        }

        fun obtain(downTime: Long, eventTime: Long, action: Int, pointerCount: Int, pointerIds: IntArray, pointerCoords: Array<PointerCoords>,
                   metaState: Int, xPrecision: Float, yPrecision: Float, deviceId: Int, edgeFlags: Int, source: Int, flags: Int): MotionEvent {
            val props = Array(pointerCount) { PointerProperties().also { p -> p.id = pointerIds[it]; p.toolType = TOOL_TYPE_FINGER } }
            return obtain(downTime, eventTime, action, pointerCount, props, pointerCoords, metaState, 0, xPrecision, yPrecision, deviceId, edgeFlags, source, flags)
        }

        fun obtain(downTime: Long, eventTime: Long, action: Int, pointerCount: Int, pointerProperties: Array<PointerProperties>,
                   pointerCoords: Array<PointerCoords>, metaState: Int, buttonState: Int, xPrecision: Float, yPrecision: Float,
                   deviceId: Int, edgeFlags: Int, source: Int, flags: Int): MotionEvent {
            val e = MotionEvent()
            e.downTimeValue = downTime; e.actionValue = action; e.metaStateValue = metaState; e.buttonStateValue = buttonState
            e.deviceIdValue = deviceId; e.edgeFlagsValue = edgeFlags; e.sourceValue = source; e.flagsValue = flags
            e.ids = IntArray(pointerCount) { pointerProperties[it].id }
            e.tools = IntArray(pointerCount) { pointerProperties[it].toolType }
            e.samples.add(Sample(eventTime, FloatArray(pointerCount) { pointerCoords[it].x }, FloatArray(pointerCount) { pointerCoords[it].y },
                FloatArray(pointerCount) { pointerCoords[it].pressure }, FloatArray(pointerCount) { pointerCoords[it].size }))
            return e
        }

        fun obtain(other: MotionEvent): MotionEvent {
            val e = MotionEvent()
            e.actionValue = other.actionValue; e.downTimeValue = other.downTimeValue; e.metaStateValue = other.metaStateValue
            e.buttonStateValue = other.buttonStateValue; e.edgeFlagsValue = other.edgeFlagsValue; e.flagsValue = other.flagsValue
            e.sourceValue = other.sourceValue; e.deviceIdValue = other.deviceIdValue; e.actionButtonValue = other.actionButtonValue
            e.ids = other.ids.copyOf(); e.tools = other.tools.copyOf()
            e.samples = ArrayList(other.samples.map { it.copy() })
            e.offX = other.offX; e.offY = other.offY; e.vscroll = other.vscroll; e.hscroll = other.hscroll
            return e
        }

        fun obtainNoHistory(other: MotionEvent): MotionEvent {
            val e = obtain(other)
            val last = e.samples.last()
            e.samples = arrayListOf(last)
            return e
        }

        /** The host's own: an event with pointers, their tools and a source, the buttons and one history. */
        internal fun make(downTime: Long, action: Int, ids: IntArray, tools: IntArray, history: List<Sample>, source: Int, buttons: Int, hscroll: Float = 0f, vscroll: Float = 0f): MotionEvent {
            val e = MotionEvent()
            e.downTimeValue = downTime; e.actionValue = action; e.ids = ids; e.tools = tools; e.samples = ArrayList(history)
            e.sourceValue = source; e.buttonStateValue = buttons; e.hscroll = hscroll; e.vscroll = vscroll
            return e
        }

        internal fun sample(time: Long, x: FloatArray, y: FloatArray): Sample =
            Sample(time, x, y, FloatArray(x.size) { 1f }, FloatArray(x.size) { 1f })
    }
}
