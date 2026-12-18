// iOS port: the threads, locks and monitors core uses, same names as java.lang / java.util.concurrent. The JVM's are
// the real classes; Apple's are on pthread mutexes and conditions and NSThread (Concurrency.kt in the apple source set).
package libri.core.port

import libri.engine.port.PerThread
import libri.engine.port.Runnable
import libri.engine.port.monitorNotifyAll
import libri.engine.port.monitorWait
import libri.engine.port.perThread
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.InvocationKind
import kotlin.contracts.contract

// ---- Locks ----

expect interface Condition {
    fun await()
    fun signalAll()
}

/** A lock one thread holds, over and over; `fair` serves waiters in the order they came. */
expect open class ReentrantLock {
    constructor()
    constructor(fair: Boolean)

    fun lock()
    fun unlock()
    fun newCondition(): Condition
}

@OptIn(ExperimentalContracts::class)
inline fun <T> ReentrantLock.withLock(action: () -> T): T {
    contract { callsInPlace(action, InvocationKind.EXACTLY_ONCE) }
    lock()
    try {
        return action()
    } finally {
        unlock()
    }
}

expect class CountDownLatch(count: Int) {
    fun countDown()
    fun await()
}

// ---- Object monitors ----

/**
 * java.lang.Object as the thing to wait on: `synchronized(o) { while (...) o.wait(); ... o.notifyAll() }`. It has no state
 * of its own: its monitor is the engine's (the real one on the JVM, Monitors.kt on Apple), the same one a plain
 * `synchronized(o)` from engine-style code takes. wait lets go of the monitor whole, whatever the depth, as Java's does.
 */
class Object

/** Waits for a notify; the caller holds the monitor, and may be woken for nothing, so it loops. (Extensions: a member would clash with the JVM's own wait.) */
fun Object.wait() = monitorWait(this)
fun Object.notifyAll() = monitorNotifyAll(this)

/** The engine's `synchronized(Any)` under the name core's code already uses for an [Object]: the same monitor. */
@OptIn(ExperimentalContracts::class)
inline fun <R> synchronized(lock: Object, block: () -> R): R {
    contract { callsInPlace(block, InvocationKind.EXACTLY_ONCE) }
    return libri.engine.port.synchronized(lock, block)
}

// ---- Threads ----

expect class Thread(task: Runnable, name: String) {
    var isDaemon: Boolean
    fun start()
    /** Waits for the thread to end, up to `millis` (0: as long as it takes). */
    fun join(millis: Long)
}

enum class TimeUnit(internal val millis: Long) { MILLISECONDS(1), SECONDS(1000) }

fun interface ThreadFactory {
    fun newThread(task: Runnable): Thread
}

interface ExecutorService {
    fun execute(task: Runnable)
    /** Drops the tasks waiting and asks the one running to end. */
    fun shutdownNow()
    /** True when the last task has ended, false when `timeout` ran out first. */
    fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean
}

internal expect fun singleThreadExecutor(factory: ThreadFactory): ExecutorService

object Executors {
    fun newSingleThreadExecutor(factory: ThreadFactory): ExecutorService = singleThreadExecutor(factory)
}

/** java.lang.ThreadLocal: a value of its own for each thread, null until one sets it. */
class ThreadLocal<T> {
    private val slot: PerThread<Any?> = perThread { null }

    @Suppress("UNCHECKED_CAST")
    fun get(): T? = slot.get() as T?
    fun set(value: T?) = slot.set(value)
}
