// iOS port: threads, locks and conditions on pthread mutexes and conditions and NSThread.
@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class, ExperimentalNativeApi::class)

package libri.core.port

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.free
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import libri.engine.port.Runnable
import platform.Foundation.NSThread
import platform.posix.pthread_cond_broadcast
import platform.posix.pthread_cond_destroy
import platform.posix.pthread_cond_init
import platform.posix.pthread_cond_t
import platform.posix.pthread_cond_timedwait_relative_np
import platform.posix.pthread_cond_wait
import platform.posix.pthread_mach_thread_np
import platform.posix.pthread_mutex_destroy
import platform.posix.pthread_mutex_init
import platform.posix.pthread_mutex_lock
import platform.posix.pthread_mutex_t
import platform.posix.pthread_mutex_unlock
import platform.posix.pthread_self
import platform.posix.timespec
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.createCleaner

/** A pthread mutex that is let go of when the object is. */
private class Mutex {
    val ptr: CPointer<pthread_mutex_t> = nativeHeap.alloc<pthread_mutex_t>().also { pthread_mutex_init(it.ptr, null) }.ptr
    private val cleaner = createCleaner(ptr) { pthread_mutex_destroy(it); nativeHeap.free(it) }
    fun lock() { pthread_mutex_lock(ptr) }
    fun unlock() { pthread_mutex_unlock(ptr) }
}

/** A pthread condition over a [Mutex]; every call is made with that mutex held. */
private class Cond(private val mutex: Mutex) {
    private val ptr: CPointer<pthread_cond_t> = nativeHeap.alloc<pthread_cond_t>().also { pthread_cond_init(it.ptr, null) }.ptr
    private val cleaner = createCleaner(ptr) { pthread_cond_destroy(it); nativeHeap.free(it) }
    fun await() { pthread_cond_wait(ptr, mutex.ptr) }

    /** True when it ran out of time. */
    fun awaitMillis(millis: Long): Boolean = kotlinx.cinterop.memScoped {
        // Relative (Darwin): callers measure what is left on a monotonic clock, so no wall-clock deadline is built.
        val left = alloc<timespec>()
        val ms = maxOf(0L, millis)
        left.tv_sec = (ms / 1000).convert()
        left.tv_nsec = ((ms % 1000) * 1_000_000).convert()
        pthread_cond_timedwait_relative_np(ptr, mutex.ptr, left.ptr) != 0
    }

    fun broadcast() { pthread_cond_broadcast(ptr) }
}

private fun threadId(): Long = pthread_mach_thread_np(pthread_self()).toLong()

actual open class ReentrantLock actual constructor(private val fair: Boolean) {
    actual constructor() : this(false)

    private val mutex = Mutex()
    private val released = Cond(mutex)
    private var owner = 0L
    private var holds = 0
    private var nextTicket = 0L
    private var serving = 0L

    /** The mutex held: waits until this thread may own the lock, then owns it with `count` holds. */
    internal fun take(me: Long, count: Int) {
        if (fair) {
            val ticket = nextTicket++
            while (owner != 0L || ticket != serving) released.await()
            serving++
        } else {
            while (owner != 0L) released.await()
        }
        owner = me
        holds = count
    }

    actual fun lock() {
        val me = threadId()
        mutex.lock()
        try {
            if (owner == me) holds++ else take(me, 1)
        } finally {
            mutex.unlock()
        }
    }

    actual fun unlock() {
        mutex.lock()
        try {
            if (owner != threadId()) throw IllegalStateException("The lock is not held by this thread")
            if (--holds == 0) {
                owner = 0
                released.broadcast()
            }
        } finally {
            mutex.unlock()
        }
    }

    actual fun newCondition(): Condition = LockCondition()

    internal inner class LockCondition : Condition {
        private val signal = Cond(mutex)

        override fun await() { awaitFor(-1) }

        /** True when the time ran out. */
        fun awaitFor(millis: Long): Boolean {
            val me = threadId()
            mutex.lock()
            try {
                if (owner != me) throw IllegalStateException("The lock is not held by this thread")
                val saved = holds
                holds = 0
                owner = 0
                released.broadcast()
                val late = if (millis < 0) { signal.await(); false } else signal.awaitMillis(millis)
                take(me, saved)
                return late
            } finally {
                mutex.unlock()
            }
        }

        override fun signalAll() {
            mutex.lock()
            try {
                if (owner != threadId()) throw IllegalStateException("The lock is not held by this thread")
                signal.broadcast()
            } finally {
                mutex.unlock()
            }
        }
    }
}

actual interface Condition {
    actual fun await()
    actual fun signalAll()
}

actual class CountDownLatch actual constructor(count: Int) {
    private val lock = ReentrantLock()
    private val zero = lock.newCondition()
    private var count = count

    actual fun countDown() = lock.withLock {
        if (count > 0 && --count == 0) zero.signalAll()
    }

    actual fun await() = lock.withLock {
        while (count > 0) zero.await()
    }

    /** True when the count reached zero, false when `millis` ran out first. */
    internal fun awaitMillis(millis: Long): Boolean = lock.withLock {
        val end = currentEpochMillis() + millis
        while (count > 0) {
            val left = end - currentEpochMillis()
            if (left <= 0) return@withLock false
            (zero as ReentrantLock.LockCondition).awaitFor(left)
        }
        true
    }
}

actual class Thread actual constructor(task: Runnable, private val name: String) {
    actual var isDaemon: Boolean = false
    private val ended = CountDownLatch(1)

    private val thread = NSThread {
        try {
            task.run()
        } catch (e: Throwable) {
            writeError("Exception in thread \"$name\": $e")
        } finally {
            ended.countDown()
        }
    }.also {
        it.name = name
        // The engine's readers recurse deeply; a secondary thread's default stack is small.
        it.stackSize = (8 shl 20).toULong()
    }

    actual fun start() = thread.start()

    actual fun join(millis: Long) {
        if (millis <= 0) ended.await() else ended.awaitMillis(millis)
    }
}

private class SingleThreadExecutor(private val factory: ThreadFactory) : ExecutorService {
    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private val queue = ArrayDeque<Runnable>()
    private var thread: Thread? = null
    private var stopped = false
    private val finished = CountDownLatch(1)

    override fun execute(task: Runnable) {
        lock.withLock {
            if (stopped) throw IllegalStateException("The executor was shut down")
            queue.addLast(task)
            if (thread == null) thread = factory.newThread(Runnable { work() }).also { it.start() }
            changed.signalAll()
        }
    }

    private fun work() {
        try {
            while (true) {
                val next = lock.withLock {
                    while (queue.isEmpty() && !stopped) changed.await()
                    if (stopped) return
                    queue.removeFirst()
                }
                try { next.run() } catch (_: Throwable) {}
            }
        } finally {
            finished.countDown()
        }
    }

    override fun shutdownNow() {
        lock.withLock {
            stopped = true
            queue.clear()
            changed.signalAll()
            if (thread == null) finished.countDown()
        }
    }

    override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = finished.awaitMillis(timeout * unit.millis)
}

internal actual fun singleThreadExecutor(factory: ThreadFactory): ExecutorService = SingleThreadExecutor(factory)
