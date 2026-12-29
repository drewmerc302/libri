package java.util.concurrent

/** java.util.concurrent.Semaphore, not fair. */
class Semaphore(private var permits: Int) {
    private val gate = Gate()

    fun release() = release(1)
    fun release(n: Int) { gate.locked { permits += n; gate.signalAll() } }
    fun availablePermits(): Int = gate.locked { permits }

    fun acquire() { gate.locked { while (permits < 1) gate.await(); permits-- } }
    fun tryAcquire(): Boolean = gate.locked { if (permits < 1) false else { permits--; true } }

    /** Waits up to `time` for one; false when none came. */
    fun tryAcquire(time: Long, unit: TimeUnit): Boolean {
        val end = nowNanos() + unit.toNanos(time)
        return gate.locked {
            while (permits < 1) {
                val left = end - nowNanos()
                if (left <= 0) return false
                gate.awaitNanos(left)
            }
            permits--
            true
        }
    }

    /** Takes all there are; answers how many. */
    fun drainPermits(): Int = gate.locked { permits.also { permits = 0 } }
}
