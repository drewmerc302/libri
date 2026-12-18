package libri.core

import libri.core.port.CountDownLatch
import libri.core.port.Object
import libri.core.port.Thread
import libri.core.port.currentEpochMillis
import libri.core.port.notifyAll
import libri.core.port.synchronized
import libri.core.port.wait
import libri.engine.port.Runnable
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Object monitors with Java's semantics, on the JVM's own monitors and on Apple's per-object ones (the same tests on both). */
class MonitorsTest {
    private class Spawned(name: String, body: () -> Unit) {
        private val ended = CountDownLatch(1)
        var failure: Throwable? = null
        private val thread = Thread(Runnable { try { body() } catch (e: Throwable) { failure = e } finally { ended.countDown() } }, name)

        init { thread.start() }

        fun join() {
            thread.join(20_000)
            assertNull(failure, "thread failed: $failure")
        }
    }

    private fun spin(ms: Long) {
        val end = currentEpochMillis() + ms
        while (currentEpochMillis() < end) { /* a short pause the tests need to see "nothing happened" */ }
    }

    @Test
    fun threadsOnDifferentObjectsDoNotWaitForEachOther() {
        // A holds a and waits (on a latch) for what B produces inside b: a global lock would deadlock this.
        val a = Object()
        val b = Object()
        val inA = CountDownLatch(1)
        val produced = CountDownLatch(1)
        var result = 0
        val ta = Spawned("a") { synchronized(a) { inA.countDown(); produced.await(); result = 1 } }
        inA.await()
        synchronized(b) { produced.countDown() }
        ta.join()
        assertEquals(1, result)
    }

    @Test
    fun threadsOnDifferentObjectsThatWaitDoNotBlockEachOther() {
        // The same through wait: A waits on a; B enters b, then a, to wake it.
        val a = Object()
        val b = Object()
        val inA = CountDownLatch(1)
        var go = false
        var out = 0
        val ta = Spawned("a") { synchronized(a) { inA.countDown(); while (!go) a.wait(); out = 1 } }
        inA.await()
        synchronized(b) { synchronized(a) { go = true; a.notifyAll() } }
        ta.join()
        assertEquals(1, out)
    }

    @Test
    fun sameObjectExcludesAndCountsRight() {
        val o = Object()
        var n = 0
        var inside = 0
        var overlaps = 0
        val threads = List(4) {
            Spawned("count$it") {
                repeat(10_000) {
                    synchronized(o) { if (++inside != 1) overlaps++; n++; inside-- }
                }
            }
        }
        threads.forEach { it.join() }
        assertEquals(0, overlaps)
        assertEquals(40_000, n)
    }

    @Test
    fun reentrantAndExceptionSafe() {
        val o = Object()
        var depth = 0
        synchronized(o) { synchronized(o) { synchronized(o) { depth = 3 } } }
        assertEquals(3, depth)
        try { synchronized(o) { synchronized(o) { throw IllegalStateException("x") } } } catch (_: IllegalStateException) {}
        val took = CountDownLatch(1)
        Spawned("after") { synchronized(o) { took.countDown() } }.join()
        took.await()
    }

    @Test
    fun engineStyleSynchronizedTakesTheSameMonitorAsCoreObject() {
        // libri.engine.port.synchronized(Any) on a core Object excludes core's synchronized(Object) on it.
        val o = Object()
        val held = CountDownLatch(1)
        val release = CountDownLatch(1)
        var entered = false
        val holder = Spawned("holder") { libri.engine.port.synchronized(o as Any) { held.countDown(); release.await() } }
        held.await()
        val other = Spawned("other") { synchronized(o) { entered = true } }
        spin(200)
        assertTrue(!entered, "core's synchronized(Object) entered a monitor the engine-style block holds")
        release.countDown()
        holder.join()
        other.join()
        assertTrue(entered)
    }

    @Test
    fun producerConsumerOnWaitAndNotifyAll() {
        val o = Object()
        val queue = ArrayDeque<Int>()
        var closed = false
        val got = ArrayList<Int>()
        val consumer = Spawned("consumer") {
            while (true) {
                val next = synchronized(o) {
                    while (queue.isEmpty() && !closed) o.wait()
                    if (queue.isEmpty()) return@synchronized null
                    queue.removeFirst()
                } ?: break
                got.add(next)
            }
        }
        repeat(500) { i -> synchronized(o) { queue.addLast(i); o.notifyAll() } }
        synchronized(o) { closed = true; o.notifyAll() }
        consumer.join()
        assertEquals((0 until 500).toList(), got)
    }

    @Test
    fun waitReleasesAReenteredMonitorWholeAndTakesItBackToTheSameDepth() {
        val o = Object()
        val waiting = CountDownLatch(1)
        var go = false
        var woke = false
        val awake = CountDownLatch(1)
        var marker = 0  // set by the waiter while it holds the monitor again
        val waiter = Spawned("waiter") {
            synchronized(o) {
                synchronized(o) {
                    synchronized(o) {
                        waiting.countDown()
                        while (!go) o.wait()
                        woke = true
                        marker = 1
                        awake.countDown()
                        spin(100)  // still inside three levels: nobody else may be in
                        marker = 2
                    }
                    spin(50)
                    marker = 3  // still inside two
                }
                marker = 4  // one level left
            }
        }
        waiting.await()
        // Getting in at all means wait gave up all three levels.
        var seenAtEntry = -1
        synchronized(o) { go = true; o.notifyAll() }
        awake.await()  // the waiter is back inside, at depth 3
        synchronized(o) { seenAtEntry = marker }
        waiter.join()
        assertTrue(woke)
        // The monitor was taken back at depth 3 and let go only when the outermost block ended: the second entry saw the finished waiter (4) and never a midway state.
        assertEquals(4, seenAtEntry)
    }

    @Test
    fun notifyAllWakesOnlyThatObjectsWaiters() {
        val o1 = Object()
        val o2 = Object()
        val in1 = CountDownLatch(1)
        val in2 = CountDownLatch(1)
        var go1 = false
        var go2 = false
        var wakes2 = 0
        val w1 = Spawned("w1") { synchronized(o1) { in1.countDown(); while (!go1) o1.wait() } }
        val w2 = Spawned("w2") { synchronized(o2) { in2.countDown(); while (!go2) { o2.wait(); wakes2++ } } }
        in1.await(); in2.await()
        synchronized(o1) { }  // entering means w1 is waiting
        synchronized(o2) { }
        synchronized(o1) { go1 = true; o1.notifyAll() }
        w1.join()
        spin(100)
        synchronized(o2) { assertEquals(0, wakes2, "o2's waiter woke for o1's notifyAll") }
        synchronized(o2) { go2 = true; o2.notifyAll() }
        w2.join()
    }
}
