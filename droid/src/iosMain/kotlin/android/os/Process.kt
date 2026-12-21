@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package android.os

import kotlinx.cinterop.IntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.set
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.value
import platform.darwin.CTL_KERN
import platform.darwin.KERN_PROC
import platform.darwin.KERN_PROC_PID
import platform.darwin.kinfo_proc
import platform.darwin.sysctl
import platform.posix.getpid
import platform.posix.gettimeofday
import platform.posix.size_tVar
import platform.posix.timeval

/** The process: its id, and when it started on the uptime clock (SystemClock.uptimeMillis). */
object Process {
    fun myPid(): Int = getpid()

    /**
     * When the process was started, from the kernel's record of it, on the uptime clock. iOS starts the process when the
     * app is asked for, so the request and the start are one time here; the first time the app's own code runs if the
     * kernel does not answer.
     */
    fun getStartUptimeMillis(): Long = startUptime
    fun getStartRequestedUptimeMillis(): Long = startUptime

    private val startUptime: Long by lazy { kernelStartUptime() ?: SystemClock.uptimeMillis() }

    private fun kernelStartUptime(): Long? = memScoped {
        val mib = allocArray<IntVar>(4)
        mib[0] = CTL_KERN
        mib[1] = KERN_PROC
        mib[2] = KERN_PROC_PID
        mib[3] = getpid()
        val info = alloc<kinfo_proc>()
        val size = alloc<size_tVar>()
        size.value = sizeOf<kinfo_proc>().convert()
        if (sysctl(mib, 4u, info.ptr, size.ptr, null, 0u) != 0) return@memScoped null
        val started = info.kp_proc.p_un.__p_starttime
        val startedMs = started.tv_sec * 1000L + started.tv_usec / 1000L
        if (startedMs <= 0L) return@memScoped null
        val now = alloc<timeval>()
        if (gettimeofday(now.ptr, null) != 0) return@memScoped null
        val nowMs = now.tv_sec * 1000L + now.tv_usec / 1000L
        val uptime = SystemClock.uptimeMillis()
        // The wall clock's age of the process, taken back from the uptime clock now; never ahead of now.
        (uptime - (nowMs - startedMs)).coerceAtMost(uptime)
    }
}
