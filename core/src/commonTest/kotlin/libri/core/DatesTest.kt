package libri.core

import libri.core.port.Calendar
import libri.core.port.TimeZone
import libri.core.stats.DayStats
import libri.core.stats.FinishedItem
import libri.core.stats.FinishedKind
import libri.core.stats.FinishedPeriod
import libri.core.stats.Span
import libri.core.stats.StatsRange
import libri.core.stats.StatsData
import libri.core.stats.byMonth
import libri.core.stats.dayKey
import libri.core.stats.dayOf
import libri.core.stats.monthsOf
import libri.core.stats.offsetFor
import libri.core.stats.pageOf
import libri.core.stats.periodPhrase
import libri.core.stats.periodRange
import libri.core.stats.periodShort
import libri.core.stats.periodTitle
import libri.core.stats.previousName
import libri.core.stats.rangeOf
import libri.core.stats.rangeStats
import libri.core.stats.spanBars
import libri.core.stats.spanKeys
import libri.core.stats.spanRange
import libri.core.stats.spanTitle
import libri.core.stats.spanTotals
import libri.core.stats.streaks
import libri.core.stats.weekLabel
import libri.core.stats.weeksOf
import libri.core.stats.yearsFrom
import libri.core.util.shortDate
import kotlin.test.Test

/**
 * The date and period logic on a pinned zone: the same expectations run on the JVM, in the macOS test and in the iOS
 * simulator's, and were first established on the JVM. Zones are UTC and America/New_York (UTC-5 until 2026-03-08 07:00Z,
 * UTC-4 until 2026-11-01 06:00Z, UTC-5 after), so the weeks and months that hold a clock change are in it.
 */
class DatesTest {
    /** An instant as UTC text, "2026-03-08T07:00:00.000Z". */
    private fun iso(ms: Long): String {
        val days = ms.floorDiv(86_400_000L)
        val rest = ms - days * 86_400_000L
        val z = days + 719468
        val era = z.floorDiv(146097L)
        val doe = z - era * 146097
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = if (mp < 10) mp + 3 else mp - 9
        val y = yoe + era * 400 + (if (m <= 2) 1 else 0)
        fun two(n: Long) = n.toString().padStart(2, '0')
        return "$y-${two(m)}-${two(d)}T${two(rest / 3_600_000)}:${two(rest / 60_000 % 60)}:${two(rest / 1000 % 60)}.${(rest % 1000).toString().padStart(3, '0')}Z"
    }

    private fun fields(zone: TimeZone, at: Long): String = Calendar.getInstance(zone).apply { timeInMillis = at }.let { c ->
        listOf(Calendar.YEAR, Calendar.MONTH, Calendar.DAY_OF_MONTH, Calendar.DAY_OF_YEAR, Calendar.DAY_OF_WEEK, Calendar.HOUR_OF_DAY, Calendar.MINUTE, Calendar.SECOND, Calendar.MILLISECOND)
            .joinToString(" ") { c.get(it).toString() }
    }

    private val springForward = utc(2026, 3, 8, 7)
    private val fallBack = utc(2026, 11, 1, 6)

    @Test fun calendarFieldsFollowTheZoneAcrossAClockChange() {
        val p = Pins(DATES_EXPECTED)
        val instants = listOf(
            "before spring forward" to springForward - 1,
            "at spring forward" to springForward,
            "before fall back" to fallBack - 1,
            "at fall back" to fallBack,
            "new year's last moment" to utc(2026, 12, 31, 23, 59, 59, 999),
            "a leap day" to utc(2024, 2, 29, 12),
            "a Thursday" to utc(2026, 1, 1),
            "the epoch" to 0L,
        )
        for ((name, at) in instants) {
            p.eq("UTC $name", fields(UTC, at))
            p.eq("NY $name", fields(NEW_YORK, at))
        }
        p.done()
    }

    @Test fun calendarSetsAreLenientAndClearGoesToTheEpoch() {
        val p = Pins(DATES_EXPECTED)
        fun at(zone: TimeZone, y: Int, m: Int, d: Int) = iso(Calendar.getInstance(zone).apply { clear(); set(y, m, d) }.timeInMillis)
        p.eq("clear", iso(Calendar.getInstance(NEW_YORK).apply { clear() }.timeInMillis))
        p.eq("month 12 day 0", at(NEW_YORK, 2026, 12, 0))
        p.eq("month -1 day 0", at(NEW_YORK, 2026, -1, 0))
        p.eq("feb 30", at(UTC, 2026, 1, 30))
        p.eq("leap day", at(UTC, 2024, 1, 29))
        p.eq("not a leap day", at(UTC, 2026, 1, 29))
        p.eq("day 400", at(UTC, 2026, 0, 400))
        p.eq("hour 25", iso(Calendar.getInstance(UTC).apply { clear(); set(2026, 0, 1); set(Calendar.HOUR_OF_DAY, 25); set(Calendar.MINUTE, 61) }.timeInMillis))
        p.eq("fields read after set", Calendar.getInstance(UTC).apply { clear(); set(2026, 0, 31 + 5) }.let { fields(UTC, it.timeInMillis) })
        p.done()
    }

    @Test fun aWallClockInAClockChangeIsReadAsJavaReadsIt() {
        val p = Pins(DATES_EXPECTED)
        fun wall(y: Int, m: Int, d: Int, h: Int, min: Int) = iso(Calendar.getInstance(NEW_YORK).apply { clear(); set(y, m, d, h, min) }.timeInMillis)
        // The hour that does not exist, and the one that happens twice.
        p.eq("2:30 on spring forward day", wall(2026, 2, 8, 2, 30))
        p.eq("2:00 on spring forward day", wall(2026, 2, 8, 2, 0))
        p.eq("3:00 on spring forward day", wall(2026, 2, 8, 3, 0))
        p.eq("1:30 on fall back day", wall(2026, 10, 1, 1, 30))
        p.eq("1:00 on fall back day", wall(2026, 10, 1, 1, 0))
        p.eq("0:30 on fall back day", wall(2026, 10, 1, 0, 30))
        p.eq("2:00 on fall back day", wall(2026, 10, 1, 2, 0))
        // Setting the hour on a day that already has an instant.
        val c = Calendar.getInstance(NEW_YORK).apply { timeInMillis = utc(2026, 3, 8, 12) }
        c.set(Calendar.HOUR_OF_DAY, 2); c.set(Calendar.MINUTE, 30); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        p.eq("set 2:30 on the day of an instant", iso(c.timeInMillis))
        p.done()
    }

    @Test fun dayKeysDaysAndShortDates() {
        val p = Pins(DATES_EXPECTED)
        val at = utc(2026, 3, 8, 4, 59, 59, 999)
        p.eq("dayKey UTC", dayKey(at, UTC))
        p.eq("dayKey NY", dayKey(at, NEW_YORK))
        p.eq("dayKey NY next day", dayKey(at + 1, NEW_YORK))
        p.eq("dayOf NY", iso(dayOf(utc(2026, 3, 8, 20), NEW_YORK)))
        p.eq("dayOf NY after the change", iso(dayOf(utc(2026, 3, 9, 20), NEW_YORK)))
        p.eq("dayOf NY fall back day", iso(dayOf(utc(2026, 11, 1, 20), NEW_YORK)))
        p.eq("dayOf UTC", iso(dayOf(utc(2026, 3, 8, 20), UTC)))
        p.eq("shortDate", shortDate(utc(2026, 11, 1, 3), zone = NEW_YORK))
        p.eq("shortDate with year", shortDate(utc(2026, 11, 1, 3), withYear = true, zone = NEW_YORK))
        p.eq("shortDate UTC", shortDate(utc(2026, 11, 1, 3), withYear = true, zone = UTC))
        p.done()
    }

    private fun cell(c: libri.core.stats.PickCell) = "${c.kind}/${c.offset}/${c.label}/${c.empty}/${c.future}"

    @Test fun periodPickRangesLabelsAndPages() {
        val p = Pins(DATES_EXPECTED)
        val now = utc(2026, 3, 10, 15)
        for (zone in listOf(UTC, NEW_YORK)) {
            val z = if (zone === UTC) "UTC" else "NY"
            for (kind in listOf(FinishedPeriod.WEEK, FinishedPeriod.MONTH, FinishedPeriod.YEAR, FinishedPeriod.ALL)) {
                for (offset in listOf(-1, 0, 1)) {
                    val r = rangeOf(kind, offset, now, zone)
                    p.eq("$z rangeOf $kind $offset", "${iso(r.start)} ${iso(r.end)}")
                }
            }
            p.eq("$z weekLabel", weekLabel(utc(2026, 3, 9, 5), zone))
            p.eq("$z weekLabel across months", weekLabel(utc(2026, 2, 23, 5), zone))
            p.eq("$z offsetFor week to month", offsetFor(FinishedPeriod.MONTH, rangeOf(FinishedPeriod.WEEK, -3, now, zone), now, zone))
            p.eq("$z offsetFor month to year", offsetFor(FinishedPeriod.YEAR, rangeOf(FinishedPeriod.MONTH, -14, now, zone), now, zone))
            p.eq("$z pageOf month -4", pageOf(FinishedPeriod.MONTH, -4, now, zone).toString())
            p.eq("$z pageOf week -12", pageOf(FinishedPeriod.WEEK, -12, now, zone).toString())
            p.eq("$z monthsOf", monthsOf(2026, now, { s, e -> s <= utc(2026, 3, 8) && utc(2026, 3, 8) < e }, zone).joinToString(" ") { cell(it) })
            p.eq("$z yearsFrom", yearsFrom(2023, now, { _, _ -> false }, zone).joinToString(" ") { cell(it) })
            p.eq("$z weeksOf", weeksOf(2026, 2, now, { _, _ -> true }, zone).joinToString(" ") { cell(it) })
        }
        p.done()
    }

    @Test fun finishedPeriodsTitlesAndMonthGroups() {
        val p = Pins(DATES_EXPECTED)
        val now = utc(2026, 3, 10, 15)
        for (zone in listOf(UTC, NEW_YORK)) {
            val z = if (zone === UTC) "UTC" else "NY"
            for (kind in listOf(FinishedPeriod.WEEK, FinishedPeriod.MONTH, FinishedPeriod.YEAR, FinishedPeriod.ALL)) {
                for (offset in listOf(-1, 0)) {
                    val r = periodRange(kind, offset, now, zone)
                    p.eq("$z periodRange $kind $offset", "${iso(r.start)} ${iso(r.end)}")
                    p.eq("$z title $kind $offset", periodTitle(r, zone))
                    p.eq("$z short $kind $offset", periodShort(r, zone))
                    p.eq("$z phrase $kind $offset", periodPhrase(r, now, zone))
                }
            }
            fun item(id: String, on: Long) = FinishedItem("book:$id", FinishedKind.BOOK, id, id, "", "", on, 0.0, "", false)
            val items = listOf(
                item("a", dayOf(utc(2026, 3, 9, 12), zone)),
                item("b", dayOf(utc(2026, 3, 8, 12), zone)),
                item("c", dayOf(utc(2026, 2, 28, 12), zone)),
                item("d", dayOf(utc(2025, 12, 31, 12), zone)),
            )
            p.eq("$z byMonth", byMonth(items, zone).joinToString(" | ") { g -> g.month + ":" + g.items.joinToString(",") { it.id } })
        }
        p.done()
    }

    private fun day(read: Long, listen: Long = 0, hours: List<Long>? = null) = DayStats(read = read, listen = listen, pages = (read / 60_000).toInt(), hours = hours)

    private val data = StatsData(
        mapOf(
            "2026-02-27" to day(40 * 60_000),
            "2026-03-02" to day(30 * 60_000, 20 * 60_000),
            "2026-03-03" to day(5 * 60_000),
            "2026-03-04" to day(0, 90 * 60_000),
            "2026-03-07" to day(50 * 60_000, 0, List(24) { if (it == 8) 50 * 60_000L else 0L }),
            "2026-03-08" to day(25 * 60_000),
            "2026-03-09" to day(15 * 60_000),
            "2026-03-10" to day(35 * 60_000),
        ),
    )

    @Test fun statsSpansKeysTitlesAndTotalsAcrossAClockChange() {
        val p = Pins(DATES_EXPECTED)
        val today = utc(2026, 3, 10, 15)
        for (zone in listOf(UTC, NEW_YORK)) {
            val z = if (zone === UTC) "UTC" else "NY"
            for (span in listOf(Span.WEEK, Span.MONTH, Span.YEAR, Span.ALL)) {
                for (offset in listOf(-1, 0)) {
                    val r = spanRange(span, offset, today, data, zone)
                    p.eq("$z spanRange $span $offset", "${iso(r.start)} ${iso(r.end)}")
                    p.eq("$z spanTitle $span $offset", spanTitle(r, zone))
                    p.eq("$z previousName $span $offset", previousName(r, zone))
                    p.eq("$z spanKeys $span $offset", spanKeys(r, today, zone).joinToString(" "))
                }
            }
            val week = spanRange(Span.WEEK, 0, today, data, zone)
            val t = spanTotals(data, week, today, null, zone)
            p.eq("$z week totals", "${t.ms} ${t.read} ${t.listen} ${t.pages} ${t.days} ${t.activeDays} ${t.bestRun} ${t.longest}")
            p.eq("$z week days by weekday", t.week.joinToString("|") { it.joinToString(",") })
            p.eq("$z week bars", spanBars(data, week, today, null, zone).joinToString(" ") { it.toString() })
            val all = spanRange(Span.ALL, 0, today, data, zone)
            p.eq("$z all-time keys", spanKeys(all, today, zone).size)
            p.eq("$z streaks", streaks(data, today, null, zone).toString())
            val month = spanRange(Span.MONTH, 0, today, data, zone)
            p.eq("$z month totals", spanTotals(data, month, today, null, zone).let { "${it.ms} ${it.days} ${it.activeDays} ${it.bestRun}" })
        }
        p.done()
    }

    @Test fun rangeStatsAndStatsDays() {
        val p = Pins(DATES_EXPECTED)
        val today = utc(2026, 3, 10, 15)
        for (zone in listOf(UTC, NEW_YORK)) {
            val z = if (zone === UTC) "UTC" else "NY"
            for (range in listOf(StatsRange.LAST_7, StatsRange.WEEK, StatsRange.MONTH, StatsRange.YEAR)) {
                p.eq("$z rangeStats $range", rangeStats(data, range, today, null, zone).let { r -> "${r.read} ${r.listen} ${r.pages} ${r.days} ${r.activeDays} ${r.average} ${r.previousAverage} ${r.pagesPerHour} ${r.points.joinToString(",") { "${iso(it.date)}:${it.read}:${it.current}:${it.future}" }}" })
            }
        }
        p.done()
    }
}
