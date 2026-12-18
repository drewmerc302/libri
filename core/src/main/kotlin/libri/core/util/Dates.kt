package libri.core.util

import libri.core.port.*
import libri.engine.port.*

/** Short month names, the same on every phone ("Sep": some give "Sept" for en-GB). */
val MONTHS_SHORT: List<String> = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

/** "26 Nov", or with `withYear` "26 Nov 2026", on the day `at` falls on in `zone`. */
fun shortDate(at: Long, withYear: Boolean = false, zone: TimeZone = TimeZone.getDefault()): String {
    val d = Calendar.getInstance(zone).apply { timeInMillis = at }
    val year = if (withYear) " ${d.get(Calendar.YEAR)}" else ""
    return "${d.get(Calendar.DAY_OF_MONTH)} ${MONTHS_SHORT.getOrElse(d.get(Calendar.MONTH)) { "" }}$year"
}
