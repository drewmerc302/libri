package java.util.concurrent

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.free
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import platform.posix.pthread_cond_broadcast
import platform.posix.pthread_cond_destroy
import platform.posix.pthread_cond_init
import platform.posix.pthread_cond_t
import platform.posix.pthread_cond_timedwait_relative_np
import platform.posix.pthread_cond_wait
import platform.posix.pthread_mutex_destroy
import platform.posix.pthread_mutex_init
import platform.posix.pthread_mutex_lock
import platform.posix.pthread_mutex_t
import platform.posix.pthread_mutex_unlock
import platform.posix.timespec
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.createCleaner

private class GateRaw(val mutex: CPointer<pthread_mutex_t>, val cond: CPointer<pthread_cond_t>)

/**
 * A plain (not reentrant) mutex with one condition: what the latch, the pool and the futures wait on. The engine's
 * monitors cannot time a wait out, and the pool and latch need timeouts. [locked] holds the mutex; [await] and
 * [awaitNanos] are called inside it.
 */
@OptIn(ExperimentalNativeApi::class)
internal class Gate {
    private val mutex: CPointer<pthread_mutex_t> = nativeHeap.alloc<pthread_mutex_t>().also { pthread_mutex_init(it.ptr, null) }.ptr
    private val cond: CPointer<pthread_cond_t> = nativeHeap.alloc<pthread_cond_t>().also { pthread_cond_init(it.ptr, null) }.ptr
    private val cleaner = createCleaner(GateRaw(mutex, cond)) {
        pthread_cond_destroy(it.cond); nativeHeap.free(it.cond)
        pthread_mutex_destroy(it.mutex); nativeHeap.free(it.mutex)
    }

    inline fun <R> locked(block: () -> R): R {
        lock()
        try { return block() } finally { unlock() }
    }

    fun lock() { pthread_mutex_lock(mutex) }
    fun unlock() { pthread_mutex_unlock(mutex) }

    /** Sleeps until [signalAll] (or for nothing); the caller loops on its own condition. */
    fun await() { pthread_cond_wait(cond, mutex) }

    /** As [await], for at most `nanos`; true when the time ran out. */
    fun awaitNanos(nanos: Long): Boolean = memScoped {
        // Relative (Darwin): callers measure what is left on the monotonic clock, so no wall-clock deadline is built.
        val left = alloc<timespec>()
        val n = maxOf(0L, nanos)
        left.tv_sec = (n / 1_000_000_000L).convert()
        left.tv_nsec = (n % 1_000_000_000L).convert()
        pthread_cond_timedwait_relative_np(cond, mutex, left.ptr) != 0
    }

    fun signalAll() { pthread_cond_broadcast(cond) }
}

internal fun nowNanos(): Long = libri.engine.port.System.nanoTime()
