@file:OptIn(ExperimentalAtomicApi::class)

package kotlin

import java.util.concurrent.Gate
import platform.Foundation.NSThread
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.setUnhandledExceptionHook

/** java.lang.InterruptedException: thrown by [Thread.sleep] and [Thread.join] when the thread was interrupted. */
class InterruptedException(message: String? = null) : Exception(message)

private val nextThreadNumber = AtomicInt(0)
private val nextThreadId = AtomicInt(1)

@kotlin.native.concurrent.ThreadLocal
private object CurrentThread {
    var current: Thread? = null
}

/**
 * java.lang.Thread on an NSThread with a large stack (the engine's readers recurse deeply, and a secondary thread's default
 * stack is 512 KB). Names, priorities (mapped onto NSThread's 0..1), daemon flag, uncaught-exception handlers, join,
 * sleep and the interrupt flag are Java's. `interrupt()` only sets the flag, which [sleep] and [join] look at between
 * short slices; it does not wake a thread blocked in a lock or a wait.
 */
@OptIn(ExperimentalNativeApi::class, ExperimentalAtomicApi::class)
open class Thread(private val task: Runnable?, name: String?) : Runnable {
    constructor() : this(null, null)
    constructor(task: Runnable) : this(task, null)
    constructor(name: String) : this(null, name)

    val id: Long = nextThreadId.fetchAndAdd(1).toLong()
    var name: String = name ?: "Thread-${nextThreadNumber.fetchAndAdd(1)}"
    var isDaemon: Boolean = false
    var uncaughtExceptionHandler: UncaughtExceptionHandler? = null

    var priority: Int = NORM_PRIORITY
        set(value) {
            require(value in MIN_PRIORITY..MAX_PRIORITY) { "priority $value" }
            field = value
            ns?.threadPriority = nsPriority(value)
        }

    private var ns: NSThread? = null
    private val done = Gate()
    private var started = false
    private var finished = false
    private var interruptedFlag = false

    val isAlive: Boolean get() = started && !finished
    val isInterrupted: Boolean get() = interruptedFlag

    override fun run() { task?.run() }

    fun start() {
        done.locked {
            if (started) throw IllegalStateException("Thread already started")
            started = true
        }
        val t = NSThread { body() }
        t.name = name
        t.stackSize = STACK_BYTES.toULong()
        t.threadPriority = nsPriority(priority)
        ns = t
        t.start()
    }

    private fun body() {
        CurrentThread.current = this
        try {
            run()
        } catch (e: Throwable) {
            uncaught(e)
        } finally {
            done.locked { finished = true; done.signalAll() }
        }
    }

    private fun uncaught(e: Throwable) {
        val handler = uncaughtExceptionHandler ?: defaultHandler
        if (handler != null) {
            try { handler.uncaughtException(this, e) } catch (_: Throwable) {}
        } else {
            platform.posix.fputs("Exception in thread \"$name\" ${e.stackTraceToString()}\n", platform.posix.stderr)
        }
    }

    fun interrupt() { interruptedFlag = true }

    /** Waits for the thread to end. */
    fun join() = join(0L)

    /** Waits up to `millis` (0: as long as it takes) for the thread to end. */
    fun join(millis: Long) {
        val end = if (millis > 0) nowMs() + millis else Long.MAX_VALUE
        done.locked {
            while (started && !finished) {
                if (CurrentThread.current?.interruptedFlag == true) {
                    CurrentThread.current!!.interruptedFlag = false
                    throw InterruptedException()
                }
                val left = end - nowMs()
                if (left <= 0) return
                done.awaitNanos(minOf(left, 50L) * 1_000_000L)
            }
        }
    }

    override fun toString(): String = "Thread[$name,$priority]"

    fun interface UncaughtExceptionHandler {
        fun uncaughtException(t: Thread, e: Throwable)
    }

    companion object {
        const val MIN_PRIORITY = 1
        const val NORM_PRIORITY = 5
        const val MAX_PRIORITY = 10
        private const val STACK_BYTES = 8 shl 20

        private var defaultHandler: UncaughtExceptionHandler? = null
        private var main: Thread? = null

        private fun nsPriority(p: Int): Double = (0.5 + (p - NORM_PRIORITY) * 0.1).coerceIn(0.0, 1.0)

        internal fun nowMs(): Long = libri.engine.port.System.nanoTime() / 1_000_000L

        /** The running thread; a thread this class did not start (the main thread, a dispatch queue's) gets a Thread of its own, kept for the rest of its life. */
        fun currentThread(): Thread {
            CurrentThread.current?.let { return it }
            val t = Thread(null, if (NSThread.isMainThread) "main" else null)
            t.started = true
            CurrentThread.current = t
            if (NSThread.isMainThread) main = t
            return t
        }

        fun sleep(millis: Long) {
            val end = nowMs() + millis
            while (true) {
                val me = currentThread()
                if (me.interruptedFlag) { me.interruptedFlag = false; throw InterruptedException("sleep interrupted") }
                val left = end - nowMs()
                if (left <= 0) return
                NSThread.sleepForTimeInterval(minOf(left, 20L) / 1000.0)
            }
        }

        /** Tests and clears the running thread's interrupt flag. */
        fun interrupted(): Boolean {
            val me = currentThread()
            val was = me.interruptedFlag
            me.interruptedFlag = false
            return was
        }

        fun getDefaultUncaughtExceptionHandler(): UncaughtExceptionHandler? = defaultHandler

        /** Also catches what a thread this class did not start throws (the main thread's), as the JVM's does. */
        fun setDefaultUncaughtExceptionHandler(handler: UncaughtExceptionHandler?) {
            defaultHandler = handler
            if (handler != null) setUnhandledExceptionHook { e -> try { handler.uncaughtException(currentThread(), e) } catch (_: Throwable) {} }
        }
    }
}
