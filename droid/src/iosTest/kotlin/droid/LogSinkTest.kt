package droid

import android.util.Log
import kotlin.test.Test

class LogSinkTest {
    /** The default sink crashed the process (SIGSEGV inside NSLog) on the first line it wrote, as the demo's tap did. */
    @Test
    fun defaultLogSinkWritesALineWithoutCrashing() {
        Log.nslog(Log.INFO, "LibriDemo", "tap: box slides, 100% of %@ and %d")
    }
}
