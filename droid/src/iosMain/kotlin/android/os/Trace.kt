package android.os

/**
 * Sections for Android's system trace (Perfetto, systrace). iOS has no such trace for them to go to, so they mark
 * nothing; the app's timings (Timings) keep their own clock and are not affected.
 */
object Trace {
    fun isEnabled(): Boolean = false
    fun beginSection(sectionName: String) {}
    fun endSection() {}
    fun beginAsyncSection(methodName: String, cookie: Int) {}
    fun endAsyncSection(methodName: String, cookie: Int) {}
    fun setCounter(counterName: String, counterValue: Long) {}
}
