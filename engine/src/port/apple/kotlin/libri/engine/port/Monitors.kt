// Real per-object monitors for Apple: what `synchronized(o)`, `o.wait()` and `o.notifyAll()` are on the JVM.
//
// A Kotlin/Native object has no monitor, so one is found by identity in a striped weak table and cached for as long as the
// object lives. A monitor is a pthread mutex held for the whole critical section plus a pthread condition. Reentrancy is
// counted by hand (owner + holds) rather than with a recursive mutex, because wait() must let go of the monitor at any
// depth and take it back at the same depth, which a recursive pthread mutex cannot do (cond_wait drops one level only).
//
// Why pthread and not NSRecursiveLock/NSCondition: the Foundation classes are Objective-C objects (message send, autorelease
// bookkeeping on every call), NSRecursiveLock has no condition of its own, and NSCondition is not recursive. The pthread
// calls are the primitives those wrap, and the hand-counted reentrancy costs one field compare on the nested path.
@file:OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)

package libri.engine.port

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.free
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toLong
import platform.posix.pthread_cond_broadcast
import platform.posix.pthread_cond_destroy
import platform.posix.pthread_cond_init
import platform.posix.pthread_cond_t
import platform.posix.pthread_cond_wait
import platform.posix.pthread_mutex_destroy
import platform.posix.pthread_mutex_init
import platform.posix.pthread_mutex_lock
import platform.posix.pthread_mutex_t
import platform.posix.pthread_mutex_unlock
import platform.posix.pthread_self
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.identityHashCode
import kotlin.native.ref.WeakReference
import kotlin.native.ref.createCleaner

private class RawSync(val mutex: CPointer<pthread_mutex_t>, val cond: CPointer<pthread_cond_t>)

private fun newMutex(): CPointer<pthread_mutex_t> = nativeHeap.alloc<pthread_mutex_t>().also { pthread_mutex_init(it.ptr, null) }.ptr

/** One object's monitor. */
@PublishedApi
internal class Monitor {
    private val mutex: CPointer<pthread_mutex_t> = newMutex()
    private val cond: CPointer<pthread_cond_t> = nativeHeap.alloc<pthread_cond_t>().also { pthread_cond_init(it.ptr, null) }.ptr
    private val cleaner = createCleaner(RawSync(mutex, cond)) {
        pthread_cond_destroy(it.cond); nativeHeap.free(it.cond)
        pthread_mutex_destroy(it.mutex); nativeHeap.free(it.mutex)
    }

    /** The thread inside (0: none) and how many times it entered. Only the owner writes them, after taking / before dropping the mutex. */
    private var owner = 0L
    private var holds = 0

    @PublishedApi internal fun enter() {
        val me = pthread_self().toLong()
        if (owner == me) { holds++; return }  // only this thread ever stores `me` here, so a stale read cannot match falsely
        pthread_mutex_lock(mutex)
        owner = me
        holds = 1
    }

    @PublishedApi internal fun exit() {
        if (--holds == 0) {
            owner = 0
            pthread_mutex_unlock(mutex)
        }
    }

    /** Object.wait(): lets go of the monitor whole, sleeps until notified (or spuriously), takes it back to the same depth. */
    fun await() {
        val me = pthread_self().toLong()
        if (owner != me) throw IllegalStateException("The monitor is not held by this thread")
        val saved = holds
        holds = 0
        owner = 0
        pthread_cond_wait(cond, mutex)  // drops the mutex (held once) and takes it again
        owner = me
        holds = saved
    }

    fun notifyAll() {
        if (owner != pthread_self().toLong()) throw IllegalStateException("The monitor is not held by this thread")
        pthread_cond_broadcast(cond)
    }
}

private class Entry(val ref: WeakReference<Any>, val monitor: Monitor, var next: Entry?)

/** A hash set of monitors by object identity, behind its own short guard; entries whose object was collected are swept as inserts come. */
private class Stripe {
    val guard = newMutex()
    var buckets = arrayOfNulls<Entry>(16)
    var count = 0
    private var sinceSweep = 0
    private var sweepAfter = 16  // inserts to allow before the next sweep: what survived the last one, plus a little, so a sweep is paid for by the inserts before it

    fun find(obj: Any, hash: Int): Monitor {
        pthread_mutex_lock(guard)
        try {
            var e = buckets[hash and (buckets.size - 1)]
            while (e != null) {
                if (e.ref.get() === obj) return e.monitor
                e = e.next
            }
            if (++sinceSweep > sweepAfter) { sweep(); sinceSweep = 0; sweepAfter = count + 16 }
            if (count >= buckets.size * 2) grow()
            val m = Monitor()
            val i = hash and (buckets.size - 1)
            buckets[i] = Entry(WeakReference(obj), m, buckets[i])
            count++
            return m
        } finally {
            pthread_mutex_unlock(guard)
        }
    }

    /** Called with the guard held. Drops entries of collected objects. */
    fun sweep() {
        for (i in buckets.indices) {
            var head: Entry? = null
            var e = buckets[i]
            while (e != null) {
                val next = e.next
                if (e.ref.get() != null) { e.next = head; head = e } else count--
                e = next
            }
            buckets[i] = head
        }
    }

    private fun grow() {
        val old = buckets
        val bigger = arrayOfNulls<Entry>(old.size * 2)
        for (head in old) {
            var e = head
            while (e != null) {
                val next = e.next
                val o = e.ref.get()
                if (o == null) count-- else {
                    val i = (o.identityHashCode().mixed() ushr 6) and (bigger.size - 1)
                    e.next = bigger[i]
                    bigger[i] = e
                }
                e = next
            }
        }
        buckets = bigger
    }
}

private const val STRIPES = 64
private val stripes = Array(STRIPES) { Stripe() }

private fun Int.mixed(): Int = this * -1640531535  // Fibonacci hash: the stripe takes the top 6 bits, the buckets bits 6 and up

/** The monitor of `obj`, made on first use. The table's guard is held for the lookup only, never while a monitor is waited on. */
@PublishedApi
internal fun monitorOf(obj: Any): Monitor {
    val h = obj.identityHashCode().mixed()
    return stripes[h ushr 26].find(obj, h ushr 6)
}

actual fun monitorWait(lock: Any) = monitorOf(lock).await()
actual fun monitorNotifyAll(lock: Any) = monitorOf(lock).notifyAll()

/** Monitors in the table, dead ones included until swept (a test hook). */
internal fun monitorTableSize(): Int = stripes.sumOf { s ->
    pthread_mutex_lock(s.guard)
    try { s.count } finally { pthread_mutex_unlock(s.guard) }
}

/** Sweeps every stripe now (a test hook; inserts sweep their own stripe as they come). */
internal fun sweepMonitors() {
    for (s in stripes) {
        pthread_mutex_lock(s.guard)
        try { s.sweep() } finally { pthread_mutex_unlock(s.guard) }
    }
}
