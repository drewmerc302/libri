package libri.core.sync

import libri.core.port.*
import libri.engine.port.*
import kotlin.concurrent.Volatile

/**
 * A pairing's time limit (its "minute", [SYNC_PAIRING_S] long), counted by its card's ticks from `startMs`: each tick
 * adds the time since the one before, two ticks' worth at most, so a stretch the app was frozen counts as next to
 * nothing. Once [seconds] reach the limit, [over] is set and stays set: the one flag the search, the sound and the
 * decoder read. Ticks come on one thread.
 */
class PairingMinute(private val tickMs: Long, startMs: Long) {
    private var last = startMs

    @Volatile var seconds = 0.0
        private set

    @Volatile var over = false
        private set

    /** True on the one tick at which the minute comes. */
    fun tick(nowMs: Long): Boolean {
        seconds += minOf(maxOf(0L, nowMs - last), 2 * tickMs) / 1000.0
        last = nowMs
        if (over || seconds < SYNC_PAIRING_S) return false
        over = true
        return true
    }
}
