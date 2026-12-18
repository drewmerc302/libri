package droid

import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import platform.Foundation.NSThread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class JvmConcurrencyTest {
    @Test fun executorRunsOffMainAndFutureReturns() {
        val pool = Executors.newFixedThreadPool(2)
        try {
            val f = pool.submit<Boolean> { !NSThread.isMainThread }
            assertTrue(f.get())
            val ran = AtomicInteger()
            val latch = CountDownLatch(5)
            repeat(5) { pool.execute { ran.incrementAndGet(); latch.countDown() } }
            assertTrue(latch.await(5, TimeUnit.SECONDS))
            assertEquals(5, ran.get())
        } finally { pool.shutdown() }
    }

    @Test fun futureGetRethrowsAsExecutionException() {
        val pool = Executors.newSingleThreadExecutor()
        try {
            val f = pool.submit<Int> { throw IllegalStateException("boom") }
            val e = assertFailsWith<ExecutionException> { f.get() }
            assertTrue(e.cause is IllegalStateException)
        } finally { pool.shutdown() }
    }

    @Test fun threadPoolExecutorWithSynchronousQueueRunsTasks() {
        val pool = ThreadPoolExecutor(0, 4, 1, TimeUnit.SECONDS, SynchronousQueue())
        try {
            val latch = CountDownLatch(3)
            val off = AtomicInteger()
            repeat(3) { pool.execute { if (!NSThread.isMainThread) off.incrementAndGet(); latch.countDown() } }
            assertTrue(latch.await(5, TimeUnit.SECONDS))
            assertEquals(3, off.get())
        } finally { pool.shutdown() }
    }

    @Test fun latchTimedAwaitTimesOut() {
        val latch = CountDownLatch(1)
        assertFalse(latch.await(50, TimeUnit.MILLISECONDS))
        latch.countDown()
        assertTrue(latch.await(50, TimeUnit.MILLISECONDS))
    }

    @Test fun synchronizedExcludesAcrossThreadsOnTheSameObject() {
        val lock = Any()
        var counter = 0
        val pool = Executors.newFixedThreadPool(4)
        try {
            val latch = CountDownLatch(4)
            repeat(4) {
                pool.execute {
                    repeat(2000) { synchronized(lock) { val v = counter; counter = v + 1 } }
                    latch.countDown()
                }
            }
            assertTrue(latch.await(20, TimeUnit.SECONDS))
            assertEquals(8000, counter)
        } finally { pool.shutdown() }
    }

    @Test fun synchronizedOnDifferentObjectsDoesNotExclude() {
        val a = Any()
        val b = Any()
        val inside = CountDownLatch(1)
        val release = CountDownLatch(1)
        val t = Thread { synchronized(a) { inside.countDown(); release.await(5, TimeUnit.SECONDS) } }
        t.start()
        assertTrue(inside.await(5, TimeUnit.SECONDS))
        var entered = false
        synchronized(b) { entered = true }
        assertTrue(entered)
        release.countDown()
        t.join()
    }

    @Test fun waitNotifyHandsOver() {
        val lock = Object()
        var ready = false
        val t = Thread { Thread.sleep(50); synchronized(lock) { ready = true; lock.notifyAll() } }
        t.start()
        synchronized(lock) { while (!ready) lock.wait(2000) }
        assertTrue(ready)
        t.join()
    }

    @Test fun threadNamePriorityAndUncaughtHandler() {
        val seen = AtomicInteger()
        val t = Thread({ throw RuntimeException("x") }, "named-thread")
        assertEquals("named-thread", t.name)
        t.priority = Thread.MIN_PRIORITY
        assertEquals(Thread.MIN_PRIORITY, t.priority)
        t.uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { _, _ -> seen.incrementAndGet() }
        t.start()
        t.join()
        assertEquals(1, seen.get())
        assertNotNull(Thread.currentThread())
    }

    @Test fun atomics() {
        val i = AtomicInteger(5)
        assertEquals(6, i.incrementAndGet())
        assertEquals(6, i.getAndAdd(4))
        assertTrue(i.compareAndSet(10, 11))
        assertEquals(11, i.get())
    }
}
