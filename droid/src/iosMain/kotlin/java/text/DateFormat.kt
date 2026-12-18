package java.text

import java.util.Date
import java.util.Locale
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarIdentifierGregorian
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.NSTimeZone
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.localTimeZone

/** Core's Collator (ICU on the JVM, Foundation's compare here) and its keys. */
typealias Collator = libri.core.port.Collator
typealias CollationKey = libri.core.port.CollationKey

/** java.text.DateFormat: a date shown by style, or by the pattern a [SimpleDateFormat] was given. Not for sharing between threads. */
abstract class DateFormat internal constructor(private val make: () -> NSDateFormatter) {
    private val formatter: NSDateFormatter by lazy(LazyThreadSafetyMode.NONE) { make() }

    fun format(date: Date): String = formatter.stringFromDate(NSDate.dateWithTimeIntervalSince1970(date.time / 1000.0))
    fun format(millis: Long): String = format(Date(millis))

    companion object {
        const val FULL = 0
        const val LONG = 1
        const val MEDIUM = 2
        const val SHORT = 3

        fun getDateInstance(style: Int = MEDIUM, locale: Locale = Locale.getDefault()): DateFormat = Styled(style, -1, locale)
        fun getTimeInstance(style: Int = MEDIUM, locale: Locale = Locale.getDefault()): DateFormat = Styled(-1, style, locale)
        fun getDateTimeInstance(dateStyle: Int, timeStyle: Int, locale: Locale): DateFormat = Styled(dateStyle, timeStyle, locale)
        fun getDateTimeInstance(): DateFormat = Styled(MEDIUM, MEDIUM, Locale.getDefault())
    }

    private class Styled(dateStyle: Int, timeStyle: Int, locale: Locale) : DateFormat({
        configured(locale).also {
            // Java's FULL, LONG, MEDIUM, SHORT are 0..3; NSDateFormatter's none, short, medium, long, full are 0..4.
            it.dateStyle = if (dateStyle < 0) 0UL else (4 - dateStyle).toULong()
            it.timeStyle = if (timeStyle < 0) 0UL else (4 - timeStyle).toULong()
        }
    })
}

/**
 * java.text.SimpleDateFormat on NSDateFormatter: the pattern letters the app uses (y M d H m s S, MMM and MMMM names) are the
 * same in Unicode's pattern language, and the names come from the locale (the same CLDR data Java 9+ uses, as of the OS's
 * version). A root locale formats as en_US_POSIX does: plain ASCII digits and English names.
 */
class SimpleDateFormat(pattern: String, locale: Locale = Locale.getDefault()) : DateFormat({
    configured(locale).also { it.dateFormat = pattern }
})

/** The formatter every format starts from: Gregorian calendar, the device's zone (as Java's default), the locale's names. */
private fun configured(locale: Locale): NSDateFormatter = NSDateFormatter().also {
    val id = locale.toString()
    it.locale = NSLocale(if (id.isEmpty()) "en_US_POSIX" else id)
    it.calendar = NSCalendar(NSCalendarIdentifierGregorian)
    it.timeZone = NSTimeZone.localTimeZone
}
