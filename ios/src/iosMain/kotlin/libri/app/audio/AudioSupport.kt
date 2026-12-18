@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package libri.app.audio

import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarIdentifierGregorian
import platform.Foundation.NSCalendarUnitDay
import platform.Foundation.NSCalendarUnitHour
import platform.Foundation.NSCalendarUnitMonth
import platform.Foundation.NSCalendarUnitYear
import platform.Foundation.NSDate
import platform.Foundation.NSUserDefaults
import platform.Foundation.timeIntervalSince1970
import platform.posix.CLOCK_MONOTONIC_RAW
import platform.posix.clock_gettime_nsec_np

/** Android's SharedPreferences "booksmith_audio" as an NSUserDefaults suite of the same name. */
internal class UserDefaultsStore(suite: String = "booksmith_audio") : Store {
    private val defaults = NSUserDefaults(suiteName = suite)

    override fun getString(key: String): String? = defaults.stringForKey(key)
    override fun putString(key: String, value: String) = defaults.setObject(value, forKey = key)
    override fun getLong(key: String): Long = defaults.objectForKey(key)?.let { defaults.integerForKey(key) } ?: 0L
    override fun putLong(key: String, value: Long) = defaults.setInteger(value, forKey = key)
    override fun remove(key: String) = defaults.removeObjectForKey(key)
}

internal object DeviceClock : Clock {
    override fun elapsedMs(): Long = (clock_gettime_nsec_np(CLOCK_MONOTONIC_RAW.toUInt()) / 1_000_000UL).toLong()
    override fun wallMs(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()

    private fun parts(): Pair<String, Int> {
        // Gregorian whatever the phone's calendar is, as the day keys of the history are.
        val calendar = NSCalendar(calendarIdentifier = NSCalendarIdentifierGregorian)
        val c = calendar.components(NSCalendarUnitYear or NSCalendarUnitMonth or NSCalendarUnitDay or NSCalendarUnitHour, fromDate = NSDate())
        val day = "${c.year.toString().padStart(4, '0')}-${c.month.toString().padStart(2, '0')}-${c.day.toString().padStart(2, '0')}"
        return day to c.hour.toInt()
    }

    override fun day(): String = parts().first
    override fun hour(): Int = parts().second
}
