// Per-object monitors on Apple (Monitors.kt): they are what the JVM's are, and unlike the global lock they replaced they do
// not let one thread's blocking inside synchronized(a) stop another thread from entering synchronized(b).
@file:OptIn(ExperimentalNativeApi::class, NativeRuntimeApi::class)

package libri.engine.port

import platform.Foundation.NSRecursiveLock
import platform.Foundation.NSThread
import kotlin.concurrent.AtomicInt
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.TimeSource

private fun pause(ms: Int) = NSThread.sleepForTimeInterval(ms / 1000.0)

/** True when `flag` became non-zero within the time (a hung test would otherwise hold the whole run). */
private fun awaitFlag(flag: AtomicInt, seconds: Int = 20): Boolean {
    repeat(seconds * 1000) {
        if (flag.value != 0) return true
        pause(1)
    }
    return false
}

private class Spawned(body: () -> Unit) {
    private val done = AtomicInt(0)
    var failure: Throwable? = null

    init {
        NSThread { try { body() } catch (e: Throwable) { failure = e } finally { done.value = 1 } }.also { it.stackSize = (1 shl 20).toULong() }.start()
    }

    fun join() {
        assertTrue(awaitFlag(done), "thread did not end")
        assertNull(failure, "thread failed: $failure")
    }
}

private class Counter { var n = 0 }

class MonitorTest {
    @Test
    fun differentObjectsRunConcurrently() {
        // Thread A holds a and waits for something B produces inside b. Under one global lock B never gets in.
        val a = Any()
        val b = Any()
        val inA = AtomicInt(0)
        val produced = AtomicInt(0)
        val sawIt = AtomicInt(0)
        val ta = Spawned { synchronized(a) { inA.value = 1; if (awaitFlag(produced, 10)) sawIt.value = 1 } }
        assertTrue(awaitFlag(inA))
        synchronized(b) { produced.value = 1 }
        ta.join()
        assertEquals(1, sawIt.value, "B could not enter synchronized(b) while A held synchronized(a)")
    }

    @Test
    fun sameObjectExcludes() {
        val o = Any()
        val c = Counter()
        val inside = AtomicInt(0)
        val overlaps = AtomicInt(0)
        val threads = List(4) {
            Spawned {
                repeat(20_000) {
                    synchronized(o) {
                        if (inside.addAndGet(1) != 1) overlaps.addAndGet(1)
                        c.n++
                        inside.addAndGet(-1)
                    }
                }
            }
        }
        threads.forEach { it.join() }
        assertEquals(0, overlaps.value)
        assertEquals(80_000, c.n)
    }

    @Test
    fun sameObjectBlocksUntilReleased() {
        val o = Any()
        val held = AtomicInt(0)
        val release = AtomicInt(0)
        val entered = AtomicInt(0)
        val holder = Spawned { synchronized(o) { held.value = 1; awaitFlag(release) } }
        assertTrue(awaitFlag(held))
        val other = Spawned { synchronized(o) { entered.value = 1 } }
        pause(200)
        assertEquals(0, entered.value, "entered a monitor another thread holds")
        release.value = 1
        holder.join()
        other.join()
        assertEquals(1, entered.value)
    }

    @Test
    fun reentrant() {
        val o = Any()
        var depth = 0
        synchronized(o) { synchronized(o) { synchronized(o) { depth = 3 } } }
        assertEquals(3, depth)
        // Fully released afterwards: another thread can take it.
        val took = AtomicInt(0)
        Spawned { synchronized(o) { took.value = 1 } }.join()
        assertEquals(1, took.value)
    }

    @Test
    fun exceptionReleasesTheMonitor() {
        val o = Any()
        try { synchronized(o) { synchronized(o) { throw IllegalStateException("x") } } } catch (_: IllegalStateException) {}
        val took = AtomicInt(0)
        Spawned { synchronized(o) { took.value = 1 } }.join()
        assertEquals(1, took.value)
    }

    @Test
    fun waitAndNotifyNeedTheMonitor() {
        val o = Any()
        try { monitorNotifyAll(o); throw AssertionError("no exception") } catch (_: IllegalStateException) {}
        try { monitorWait(o); throw AssertionError("no exception") } catch (_: IllegalStateException) {}
    }

    private fun churn(n: Int, sizes: IntArray) {
        var step = 0
        repeat(n) { i ->
            val o = Any()
            synchronized(o) { }
            if (i % 1000 == 999) {
                GC.collect()
                sizes[step++] = monitorTableSize()
            }
        }
    }

    @Test
    fun monitorsOfCollectedObjectsArePurged() {
        GC.collect()
        sweepMonitors()
        val base = monitorTableSize()
        val keep = List(10) { Any() }
        keep.forEach { synchronized(it) { } }
        val sizes = IntArray(20)
        churn(20_000, sizes)
        val peak = sizes.max()
        assertTrue(peak <= base + 10 + 6000, "table grew with temporary objects: peak $peak (base $base)")
        GC.collect()
        sweepMonitors()
        val end = monitorTableSize()
        assertTrue(end <= base + 10, "dead monitors remain: $end (base $base)")
        // The monitors of the objects still referenced are still there and work.
        keep.forEach { synchronized(it) { } }
        assertEquals(10, keep.size)
    }

    @Test
    fun uncontendedCost() {
        val o = Any()
        val c = Counter()
        val n = 5_000_000
        val ns = HashMap<String, Double>()
        val nsl = NSRecursiveLock()
        fun time(name: String, body: () -> Unit) {
            body()  // warm
            val t = TimeSource.Monotonic.markNow()
            body()
            ns[name] = t.elapsedNow().inWholeNanoseconds.toDouble() / n
        }
        repeat(2) {
            time("synchronized(o) lock+unlock") { repeat(n) { synchronized(o) { c.n++ } } }
            time("NSRecursiveLock lock+unlock") { repeat(n) { nsl.lock(); c.n++; nsl.unlock() } }
            time("synchronized nested x2 (inner only extra)") { repeat(n) { synchronized(o) { synchronized(o) { c.n++ } } } }
        }
        for ((k, v) in ns) println("COST ns/op  $k: ${(v * 100).toLong() / 100.0}")
    }
}
