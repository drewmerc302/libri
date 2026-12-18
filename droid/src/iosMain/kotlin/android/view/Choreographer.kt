package android.view

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * The frame clock. Callbacks wait here until a frame runs; the host (or a test) calls [doFrame] with a frame time in
 * nanoseconds, as the Compose frame clock gives it. Posting wakes the host through [onFrameRequested], so the host only
 * spends frames while something is waiting. Order inside a frame is Android's: input, animation (including frame
 * callbacks), insets animation, traversal (layout and redraw of the roots), commit.
 */
class Choreographer private constructor() {
    fun interface FrameCallback {
        fun doFrame(frameTimeNanos: Long)
    }

    private class Entry(val frame: FrameCallback?, val action: Runnable?, val token: Any?, val dueMillis: Long)

    private val queues = Array(5) { ArrayList<Entry>() }
    private val main = Handler(Looper.getMainLooper())
    private var frameTime = 0L

    /** Set by the host: something is waiting, a frame is wanted. */
    var onFrameRequested: (() -> Unit)? = null

    /** True when a callback is waiting that is due now (or a delayed one is, once its time comes). */
    fun hasCallbacks(): Boolean {
        val now = SystemClock.uptimeMillis()
        return queues.any { q -> q.any { it.dueMillis <= now } }
    }

    fun getFrameTimeNanos(): Long = frameTime
    fun getFrameTime(): Long = frameTime / 1_000_000L
    val frameTimeNanos: Long get() = frameTime

    fun postCallback(callbackType: Int, action: Runnable, token: Any?) = postCallbackDelayed(callbackType, action, token, 0L)

    fun postCallbackDelayed(callbackType: Int, action: Runnable, token: Any?, delayMillis: Long) {
        add(Entry(null, action, token, if (delayMillis > 0) SystemClock.uptimeMillis() + delayMillis else 0L), callbackType, delayMillis)
    }

    fun removeCallbacks(callbackType: Int, action: Runnable?, token: Any?) {
        queues[callbackType].removeAll { (action == null || it.action === action) && (token == null || it.token === token) }
    }

    fun postFrameCallback(callback: FrameCallback) = postFrameCallbackDelayed(callback, 0L)

    fun postFrameCallbackDelayed(callback: FrameCallback, delayMillis: Long) {
        add(Entry(callback, null, null, if (delayMillis > 0) SystemClock.uptimeMillis() + delayMillis else 0L), CALLBACK_ANIMATION, delayMillis)
    }

    fun removeFrameCallback(callback: FrameCallback) {
        queues[CALLBACK_ANIMATION].removeAll { it.frame === callback }
    }

    private fun add(entry: Entry, type: Int, delayMillis: Long) {
        queues[type].add(entry)
        if (delayMillis > 0) {
            // A delayed entry wakes the host when it comes due.
            main.postDelayed({ onFrameRequested?.invoke() }, delayMillis)
        } else {
            onFrameRequested?.invoke()
        }
    }

    /** Runs one frame at `frameTimeNanos`: what was posted before this call, in Android's order. */
    fun doFrame(frameTimeNanos: Long) {
        frameTime = frameTimeNanos
        val now = SystemClock.uptimeMillis()
        for (type in 0 until 5) {
            val q = queues[type]
            if (q.isEmpty()) continue
            val due = ArrayList<Entry>()
            val it = q.iterator()
            while (it.hasNext()) {
                val e = it.next()
                if (e.dueMillis <= now) { due.add(e); it.remove() }
            }
            for (e in due) {
                if (e.frame != null) e.frame.doFrame(frameTimeNanos) else e.action?.run()
            }
        }
    }

    companion object {
        const val CALLBACK_INPUT = 0
        const val CALLBACK_ANIMATION = 1
        const val CALLBACK_INSETS_ANIMATION = 2
        const val CALLBACK_TRAVERSAL = 3
        const val CALLBACK_COMMIT = 4

        private val instance = Choreographer()
        fun getInstance(): Choreographer = instance
        fun getSfInstance(): Choreographer = instance
    }
}
