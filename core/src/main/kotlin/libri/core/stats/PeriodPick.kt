package libri.core.stats

import libri.core.util.MONTHS_SHORT
import libri.core.port.*
import libri.engine.port.*

/*
 * The period picker's grid of months, years or weeks. Periods are counted as in Finished.kt and StatsSpan.kt: weeks from
 * Monday, each period by its offset from the one now (0 now, -1 the one before). A kind is a FinishedPeriod.
 */

data class PickCell(
    val kind: String,
    val offset: Int,
    val label: String,
    /** Nothing in it (it can still be picked). */
    val empty: Boolean,
    /** It starts after today: faint, and it cannot be picked. */
    val future: Boolean,
)

/** Whether the days from `start` to `end` (local midnights, end excluded) hold anything. */
typealias Holds = (start: Long, end: Long) -> Boolean

data class PickRange(val start: Long, val end: Long)

/** Month 0 to 11. */
data class PickPage(val year: Int, val month: Int)

private const val DAY_MS = 86_400_000L

private fun calendarOf(at: Long, zone: TimeZone): Calendar = Calendar.getInstance(zone).apply { timeInMillis = at }

/** Local midnight of the day `days` after `d`'s. */
private fun addDays(d: Long, days: Int, zone: TimeZone): Long {
    val c = calendarOf(d, zone)
    return localDate(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH) + days, zone)
}

private fun mondayOf(d: Long, zone: TimeZone): Long = addDays(d, -((jsWeekday(calendarOf(d, zone)) + 6) % 7), zone)

/** As periodRange has it (all time: from 0 to the end of this year). */
fun rangeOf(kind: String, offset: Int, now: Long, zone: TimeZone = TimeZone.getDefault()): PickRange {
    val c = calendarOf(now, zone)
    val y = c.get(Calendar.YEAR)
    val m = c.get(Calendar.MONTH)
    if (kind == FinishedPeriod.ALL) return PickRange(0, localDate(y + 1, 0, 1, zone))
    if (kind == FinishedPeriod.YEAR) return PickRange(localDate(y + offset, 0, 1, zone), localDate(y + offset + 1, 0, 1, zone))
    if (kind == FinishedPeriod.MONTH) return PickRange(localDate(y, m + offset, 1, zone), localDate(y, m + offset + 1, 1, zone))
    val monday = mondayOf(now, zone)
    return PickRange(addDays(monday, offset * 7, zone), addDays(monday, offset * 7 + 7, zone))
}

private fun isFuture(start: Long, now: Long, zone: TimeZone) = start > addDays(now, 0, zone)

fun monthsOf(year: Int, now: Long, holds: Holds, zone: TimeZone = TimeZone.getDefault()): List<PickCell> {
    val c = calendarOf(now, zone)
    return List(12) { m ->
        val start = localDate(year, m, 1, zone)
        val end = localDate(year, m + 1, 1, zone)
        PickCell(FinishedPeriod.MONTH, (year - c.get(Calendar.YEAR)) * 12 + (m - c.get(Calendar.MONTH)), MONTHS_SHORT[m], !holds(start, end), isFuture(start, now, zone))
    }
}

/** The years from the first that holds anything (or this one, if later) to this one. */
fun yearsFrom(firstYear: Int?, now: Long, holds: Holds, zone: TimeZone = TimeZone.getDefault()): List<PickCell> {
    val last = calendarOf(now, zone).get(Calendar.YEAR)
    val first = minOf(firstYear ?: last, last)
    return (first..last).map { y ->
        PickCell(FinishedPeriod.YEAR, y - last, y.toString(), !holds(localDate(y, 0, 1, zone), localDate(y + 1, 0, 1, zone)), false)
    }
}

private fun dayMonth(d: Long, zone: TimeZone): String {
    val c = calendarOf(d, zone)
    return "${c.get(Calendar.DAY_OF_MONTH)} ${MONTHS_SHORT[c.get(Calendar.MONTH)]}"
}

/** A week by its Monday's midnight: "16 – 22 Nov", or "26 Oct – 1 Nov" across two months. */
fun weekLabel(start: Long, zone: TimeZone = TimeZone.getDefault()): String {
    val first = calendarOf(start, zone)
    val lastAt = addDays(start, 6, zone)
    val last = calendarOf(lastAt, zone)
    val from = if (first.get(Calendar.MONTH) == last.get(Calendar.MONTH)) first.get(Calendar.DAY_OF_MONTH).toString() else dayMonth(start, zone)
    return "$from – ${dayMonth(lastAt, zone)}"
}

/** The weeks (Monday to Sunday) that touch month `month` (0 to 11) of `year`. */
fun weeksOf(year: Int, month: Int, now: Long, holds: Holds, zone: TimeZone = TimeZone.getDefault()): List<PickCell> {
    val thisMonday = mondayOf(now, zone)
    val lastDay = localDate(year, month + 1, 0, zone)
    val cells = ArrayList<PickCell>()
    var monday = mondayOf(localDate(year, month, 1, zone), zone)
    while (monday <= lastDay) {
        val end = addDays(monday, 7, zone)
        val offset = Math.round((monday - thisMonday).toDouble() / (7 * DAY_MS)).toInt()
        cells += PickCell(FinishedPeriod.WEEK, offset, weekLabel(monday, zone), !holds(monday, end), isFuture(monday, now, zone))
        monday = end
    }
    return cells
}

/**
 * The offset of the period of kind `to` that holds `from`'s last day, or today if that comes first: a past year's
 * months open on its December, this year's on this month.
 */
fun offsetFor(to: String, from: PickRange, now: Long, zone: TimeZone = TimeZone.getDefault()): Int {
    if (to == FinishedPeriod.ALL) return 0
    // Noon: half a day clear of both midnights, whatever the clocks did.
    val day = minOf(from.end - DAY_MS / 2, addDays(now, 0, zone) + DAY_MS / 2)
    val d = calendarOf(day, zone)
    val n = calendarOf(now, zone)
    if (to == FinishedPeriod.YEAR) return d.get(Calendar.YEAR) - n.get(Calendar.YEAR)
    if (to == FinishedPeriod.MONTH) return (d.get(Calendar.YEAR) - n.get(Calendar.YEAR)) * 12 + (d.get(Calendar.MONTH) - n.get(Calendar.MONTH))
    return Math.round((mondayOf(day, zone) - mondayOf(now, zone)).toDouble() / (7 * DAY_MS)).toInt()
}

/** The picker's page for a period: the year it lies in, or its month. */
fun pageOf(kind: String, offset: Int, now: Long, zone: TimeZone = TimeZone.getDefault()): PickPage {
    val start = if (kind == FinishedPeriod.ALL) rangeOf(FinishedPeriod.MONTH, 0, now, zone).start else rangeOf(kind, offset, now, zone).start
    // A week belongs to its Thursday's month, where most of its days are.
    val day = calendarOf(if (kind == FinishedPeriod.WEEK) start + 3 * DAY_MS else start, zone)
    return PickPage(day.get(Calendar.YEAR), day.get(Calendar.MONTH))
}
