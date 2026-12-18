// iOS port: java.util.TimeZone and java.util.Calendar, the members core uses. Same names and field numbers as Java's;
// on the JVM they delegate to the real classes, on Apple (Time.kt in the apple source set) they run on NSTimeZone with
// Gregorian arithmetic that follows java.util.GregorianCalendar's lenient rules.
package libri.core.port

expect class TimeZone {
    companion object {
        fun getDefault(): TimeZone
        /** An unknown id gives GMT, as Java's. */
        fun getTimeZone(id: String): TimeZone
    }
}

/** What a platform calendar does; [Calendar] is the Java-shaped face of it. */
internal interface CalendarCore {
    var timeInMillis: Long
    fun get(field: Int): Int
    fun set(field: Int, value: Int)
    fun set(year: Int, month: Int, day: Int)
    fun clear()
}

internal expect fun newCalendarCore(zone: TimeZone): CalendarCore

class Calendar private constructor(private val core: CalendarCore) {
    var timeInMillis: Long
        get() = core.timeInMillis
        set(value) { core.timeInMillis = value }

    /** Fields as Java numbers them: MONTH from 0, DAY_OF_WEEK 1 for Sunday. */
    fun get(field: Int): Int = core.get(field)

    /** HOUR_OF_DAY, MINUTE, SECOND, MILLISECOND (and the date fields) take any value; the rest carries over, as Java's lenient calendar. */
    fun set(field: Int, value: Int) = core.set(field, value)

    /** The date, the time of day left as it is. */
    fun set(year: Int, month: Int, day: Int) = core.set(year, month, day)

    /** The date and the hour and minute (not the seconds), as Calendar.set(year, month, date, hourOfDay, minute). */
    fun set(year: Int, month: Int, day: Int, hour: Int, minute: Int) {
        core.set(year, month, day)
        core.set(HOUR_OF_DAY, hour)
        core.set(MINUTE, minute)
    }

    /** The date and the time, down to the second. */
    fun set(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int) {
        set(year, month, day, hour, minute)
        core.set(SECOND, second)
    }

    /** Every field to its start: 1970-01-01 00:00:00.000 in the zone. */
    fun clear() = core.clear()

    companion object {
        const val YEAR = 1
        const val MONTH = 2
        const val DAY_OF_MONTH = 5
        const val DAY_OF_YEAR = 6
        const val DAY_OF_WEEK = 7
        const val HOUR_OF_DAY = 11
        const val MINUTE = 12
        const val SECOND = 13
        const val MILLISECOND = 14

        fun getInstance(zone: TimeZone = TimeZone.getDefault()): Calendar = Calendar(newCalendarCore(zone))
    }
}
