// The members the app calls on core's Calendar and Locale (java.util.Calendar and Locale are typealiases of them) that core's
// lack, declared where the app sees them without an import. See docs/ios/droid-jvm.md.
package kotlin

import libri.core.port.Calendar
import libri.core.port.Locale

// ---- Locale ----

private fun locale(tag: String): Locale = Locale.forLanguageTag(tag)

val Locale.Companion.US: Locale get() = locale("en-US")
val Locale.Companion.UK: Locale get() = locale("en-GB")
val Locale.Companion.CANADA: Locale get() = locale("en-CA")
val Locale.Companion.FRANCE: Locale get() = locale("fr-FR")
val Locale.Companion.GERMANY: Locale get() = locale("de-DE")

/** java.util.Locale(language) and Locale(language, country). */
fun Locale(language: String, country: String = ""): Locale = locale(if (country.isEmpty()) language else "$language-$country")

val Locale.language: String get() = toString().substringBefore('_')
val Locale.country: String get() = toString().substringAfter('_', "").substringBefore('_')
fun Locale.getLanguage(): String = language
fun Locale.getCountry(): String = country

/** BCP 47 tag, "und" for the root locale, as Java's. */
fun Locale.toLanguageTag(): String = toString().ifEmpty { "und" }.replace('_', '-')

// ---- Calendar ----

private fun Calendar.daysInMonth(year: Int, month: Int): Int = when (month) {
    1 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
    3, 5, 8, 10 -> 30
    else -> 31
}

/** Calendar.add: DAY_OF_MONTH and the finer fields roll over into the larger ones; MONTH and YEAR keep the day of the month unless it is past the new month's end, when it is the month's last. */
fun Calendar.add(field: Int, amount: Int) {
    when (field) {
        Calendar.MONTH, Calendar.YEAR -> {
            val day = get(Calendar.DAY_OF_MONTH)
            val months = get(Calendar.YEAR) * 12 + get(Calendar.MONTH) + if (field == Calendar.MONTH) amount else amount * 12
            val year = months.floorDiv(12)
            val month = months.mod(12)
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month)
            set(Calendar.DAY_OF_MONTH, minOf(day, daysInMonth(year, month)))
        }
        // dates are whole local days: the day count moves, the wall-clock time stays, across a daylight-saving change too
        Calendar.DAY_OF_MONTH, Calendar.DAY_OF_YEAR, Calendar.DAY_OF_WEEK -> set(Calendar.DAY_OF_MONTH, get(Calendar.DAY_OF_MONTH) + amount)
        Calendar.HOUR_OF_DAY, Calendar.MINUTE, Calendar.SECOND, Calendar.MILLISECOND -> timeInMillis += amount * when (field) {
            Calendar.HOUR_OF_DAY -> 3_600_000L
            Calendar.MINUTE -> 60_000L
            Calendar.SECOND -> 1_000L
            else -> 1L
        }
        else -> throw IllegalArgumentException("Calendar field $field")
    }
}

/** The largest value the field can have at the calendar's current date (DAY_OF_MONTH, MONTH, DAY_OF_YEAR, HOUR_OF_DAY, MINUTE, SECOND, MILLISECOND). */
fun Calendar.getActualMaximum(field: Int): Int = when (field) {
    Calendar.DAY_OF_MONTH -> daysInMonth(get(Calendar.YEAR), get(Calendar.MONTH))
    Calendar.DAY_OF_YEAR -> if (daysInMonth(get(Calendar.YEAR), 1) == 29) 366 else 365
    Calendar.MONTH -> 11
    Calendar.DAY_OF_WEEK -> 7
    Calendar.HOUR_OF_DAY -> 23
    Calendar.MINUTE, Calendar.SECOND -> 59
    Calendar.MILLISECOND -> 999
    else -> throw IllegalArgumentException("Calendar field $field")
}

/** Calendar.getTime()/setTime(Date): the instant as a java.util.Date. */
var Calendar.time: java.util.Date
    get() = java.util.Date(timeInMillis)
    set(value) { timeInMillis = value.time }

val Calendar.Companion.JANUARY: Int get() = 0
val Calendar.Companion.FEBRUARY: Int get() = 1
val Calendar.Companion.MARCH: Int get() = 2
val Calendar.Companion.APRIL: Int get() = 3
val Calendar.Companion.MAY: Int get() = 4
val Calendar.Companion.JUNE: Int get() = 5
val Calendar.Companion.JULY: Int get() = 6
val Calendar.Companion.AUGUST: Int get() = 7
val Calendar.Companion.SEPTEMBER: Int get() = 8
val Calendar.Companion.OCTOBER: Int get() = 9
val Calendar.Companion.NOVEMBER: Int get() = 10
val Calendar.Companion.DECEMBER: Int get() = 11
