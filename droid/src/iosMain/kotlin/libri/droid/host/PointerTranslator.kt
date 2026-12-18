package libri.droid.host

import android.app.Activity
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewRootImpl
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType

/**
 * Compose pointer events to Android MotionEvents: pointers get small sequential ids, the first down is ACTION_DOWN and
 * later ones ACTION_POINTER_DOWN (the same for up), moves carry the samples Compose batched as history; a mouse also
 * gives hover moves and a wheel gives ACTION_SCROLL.
 */
internal class PointerTranslator(private val root: ViewRootImpl, private val activity: Activity) {
    private class Active(val id: Int, var x: Float, var y: Float, val tool: Int)

    private val active = LinkedHashMap<Long, Active>()
    private var downTime = 0L
    private var hovering = false

    suspend fun collect(scope: PointerInputScope) {
        with(scope) {
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    handle(e)
                }
            }
        }
    }

    fun cancel() {
        if (active.isEmpty()) return
        dispatch(MotionEvent.ACTION_CANCEL, emptyList())
        active.clear()
    }

    private fun toolOf(t: PointerType) = when (t) {
        PointerType.Mouse -> MotionEvent.TOOL_TYPE_MOUSE
        PointerType.Stylus -> MotionEvent.TOOL_TYPE_STYLUS
        PointerType.Eraser -> MotionEvent.TOOL_TYPE_ERASER
        else -> MotionEvent.TOOL_TYPE_FINGER
    }

    private fun nextId(): Int { var i = 0; while (active.values.any { it.id == i }) i++; return i }

    private fun handle(e: PointerEvent) {
        val mouse = e.changes.firstOrNull()?.type == PointerType.Mouse
        when (e.type) {
            PointerEventType.Press -> for (c in e.changes) {
                if (!c.pressed || c.previousPressed) continue
                val first = active.isEmpty()
                if (first) downTime = SystemClock.uptimeMillis()
                val a = Active(nextId(), c.position.x, c.position.y, toolOf(c.type))
                active[c.id.value] = a
                dispatch(if (first) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_POINTER_DOWN or (indexOf(a) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), emptyList())
            }
            PointerEventType.Move -> {
                if (active.isEmpty()) { if (mouse) hover(e, MotionEvent.ACTION_HOVER_MOVE); return }
                var moved = false
                for (c in e.changes) {
                    val a = active[c.id.value] ?: continue
                    if (c.position.x != a.x || c.position.y != a.y) moved = true
                }
                if (!moved) return
                // Samples of the batch (oldest first), each as every pointer's position at that time.
                val now = SystemClock.uptimeMillis()
                val steps = e.changes.maxOf { it.historical.size }
                val samples = ArrayList<Sample>()
                for (s in 0 until steps) {
                    val xs = FloatArray(active.size); val ys = FloatArray(active.size)
                    var time = now
                    for ((i, entry) in active.entries.withIndex()) {
                        val c = e.changes.firstOrNull { it.id.value == entry.key }
                        val h = c?.historical?.getOrNull(s)
                        xs[i] = h?.position?.x ?: entry.value.x
                        ys[i] = h?.position?.y ?: entry.value.y
                        if (h != null && c != null) time = now - (c.uptimeMillis - h.uptimeMillis)
                    }
                    samples.add(Sample(time, xs, ys))
                }
                for (c in e.changes) active[c.id.value]?.let { it.x = c.position.x; it.y = c.position.y }
                val xs = FloatArray(active.size) { active.values.elementAt(it).x }
                val ys = FloatArray(active.size) { active.values.elementAt(it).y }
                samples.add(Sample(now, xs, ys))
                dispatch(MotionEvent.ACTION_MOVE, samples)
            }
            PointerEventType.Release -> for (c in e.changes) {
                val a = active[c.id.value] ?: continue
                a.x = c.position.x; a.y = c.position.y
                val action = if (active.size == 1) MotionEvent.ACTION_UP else MotionEvent.ACTION_POINTER_UP or (indexOf(a) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                dispatch(action, emptyList())
                active.remove(c.id.value)
            }
            PointerEventType.Enter -> if (mouse && active.isEmpty()) hover(e, MotionEvent.ACTION_HOVER_ENTER)
            PointerEventType.Exit -> if (mouse && active.isEmpty()) hover(e, MotionEvent.ACTION_HOVER_EXIT)
            PointerEventType.Scroll -> {
                val c = e.changes.firstOrNull() ?: return
                val d = c.scrollDelta
                val now = SystemClock.uptimeMillis()
                val ev = MotionEvent.make(now, MotionEvent.ACTION_SCROLL, intArrayOf(0), intArrayOf(MotionEvent.TOOL_TYPE_MOUSE),
                    listOf(MotionEvent.sample(now, floatArrayOf(c.position.x), floatArrayOf(c.position.y))), MotionEvent.SOURCE_MOUSE, 0)
                // Android's wheel: up is positive; Compose's delta is positive for content moving down.
                ev.setScroll(-d.x, -d.y)
                if (activity.window.decorView.dispatchGenericMotionEvent(ev)) c.consume()
                ev.recycle()
            }
        }
    }

    private class Sample(val time: Long, val x: FloatArray, val y: FloatArray)

    private fun indexOf(a: Active) = active.values.indexOf(a)

    private fun hover(e: PointerEvent, action: Int) {
        val c = e.changes.first()
        val now = SystemClock.uptimeMillis()
        val ev = MotionEvent.make(now, action, intArrayOf(0), intArrayOf(MotionEvent.TOOL_TYPE_MOUSE),
            listOf(MotionEvent.sample(now, floatArrayOf(c.position.x), floatArrayOf(c.position.y))), MotionEvent.SOURCE_MOUSE, 0)
        activity.window.decorView.dispatchGenericMotionEvent(ev)
        ev.recycle()
    }

    private fun dispatch(action: Int, samples: List<Sample>) {
        if (active.isEmpty() && action != MotionEvent.ACTION_CANCEL) return
        val ids = IntArray(active.size) { active.values.elementAt(it).id }
        val tools = IntArray(active.size) { active.values.elementAt(it).tool }
        val now = SystemClock.uptimeMillis()
        val history = if (samples.isEmpty()) {
            listOf(MotionEvent.sample(now, FloatArray(active.size) { active.values.elementAt(it).x }, FloatArray(active.size) { active.values.elementAt(it).y }))
        } else samples.map { MotionEvent.sample(it.time, it.x, it.y) }
        val mouse = tools.firstOrNull() == MotionEvent.TOOL_TYPE_MOUSE
        val ev = MotionEvent.make(downTime, action, ids, tools, history, if (mouse) MotionEvent.SOURCE_MOUSE else MotionEvent.SOURCE_TOUCHSCREEN, if (mouse) MotionEvent.BUTTON_PRIMARY else 0)
        activity.window.decorView.dispatchTouchEvent(ev)
        ev.recycle()
    }
}
