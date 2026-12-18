package libri.core

import libri.core.stats.FinishedPeriod
import libri.core.stats.PickPage
import libri.core.stats.monthsOf
import libri.core.stats.offsetFor
import libri.core.stats.pageOf
import libri.core.stats.periodRange
import libri.core.stats.rangeOf
import libri.core.stats.weekLabel
import libri.core.stats.weeksOf
import libri.core.stats.yearsFrom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import libri.core.port.Calendar
import libri.core.port.TimeZone

private val ZONE: TimeZone = TimeZone.getTimeZone("Europe/Bucharest")

private fun at(y: Int, m: Int, d: Int, h: Int = 0): Long = Calendar.getInstance(ZONE).run {
    clear()
    set(y, m, d, h, 0, 0)
    timeInMillis
}

/** test/period-pick.test.ts. */
class PeriodPickTest {
    // Sunday 22 November 2026.
    private val now = at(2026, 10, 22, 15)
    private val all = { _: Long, _: Long -> true }

    @Test fun theTwelveMonthsOfAYearWhichHoldNothingStillPickableAndWhichLieAfterTodayNot() {
        val months = monthsOf(2026, now, { from, _ -> Calendar.getInstance(ZONE).apply { timeInMillis = from }.get(Calendar.MONTH) != 1 }, ZONE)
        assertEquals(listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"), months.map { it.label })
        assertEquals(listOf("Feb"), months.filter { it.empty }.map { it.label })
        assertEquals(listOf("Dec"), months.filter { it.future }.map { it.label })
        assertEquals(0, months[10].offset)
        assertEquals(-10, months[0].offset)
        // Last year's: none in the future, offsets counting back from this month.
        val last = monthsOf(2025, now, all, ZONE)
        assertFalse(last.any { it.future })
        assertEquals(-11, last[11].offset)
    }

    @Test fun theWeeksOfAMonthMondayToSundayEachTouchingItTheOneAfterTodayFaint() {
        val weeks = weeksOf(2026, 10, now, all, ZONE)
        assertEquals(listOf("26 Oct – 1 Nov", "2 – 8 Nov", "9 – 15 Nov", "16 – 22 Nov", "23 – 29 Nov", "30 Nov – 6 Dec"), weeks.map { it.label })
        assertEquals(listOf(-3, -2, -1, 0, 1, 2), weeks.map { it.offset })
        assertEquals(listOf("23 – 29 Nov", "30 Nov – 6 Dec"), weeks.filter { it.future }.map { it.label })
        assertEquals("29 Dec – 4 Jan", weekLabel(at(2025, 11, 29), ZONE))
    }

    @Test fun theYearsFromTheFirstThatHoldsAnythingToThisOne() {
        assertEquals(listOf("2024" to -2, "2025" to -1, "2026" to 0), yearsFrom(2024, now, all, ZONE).map { it.label to it.offset })
        assertEquals(listOf("2026"), yearsFrom(null, now, all, ZONE).map { it.label })
        // A first year after this one (a clock gone wrong): this year alone.
        assertEquals(listOf("2026"), yearsFrom(2030, now, all, ZONE).map { it.label })
    }

    @Test fun aChangeOfKindPicksThePeriodOfThatKindHoldingTheOneChosen() {
        fun month(o: Int) = rangeOf(FinishedPeriod.MONTH, o, now, ZONE)
        // November 2026 → the year 2026; a week → the week holding its last day not after today (this week).
        assertEquals(0, offsetFor(FinishedPeriod.YEAR, month(0), now, ZONE))
        assertEquals(0, offsetFor(FinishedPeriod.WEEK, month(0), now, ZONE))
        // October 2026 → the week holding 31 Oct (from 26 Oct): three weeks back.
        assertEquals(-3, offsetFor(FinishedPeriod.WEEK, month(-1), now, ZONE))
        // 2025 → its December; this year → this month; All time → this month.
        assertEquals(-11, offsetFor(FinishedPeriod.MONTH, rangeOf(FinishedPeriod.YEAR, -1, now, ZONE), now, ZONE))
        assertEquals(0, offsetFor(FinishedPeriod.MONTH, rangeOf(FinishedPeriod.YEAR, 0, now, ZONE), now, ZONE))
        assertEquals(0, offsetFor(FinishedPeriod.MONTH, rangeOf(FinishedPeriod.ALL, 0, now, ZONE), now, ZONE))
        // The week of 9 Nov → November; anything → All time is 0.
        assertEquals(0, offsetFor(FinishedPeriod.MONTH, rangeOf(FinishedPeriod.WEEK, -1, now, ZONE), now, ZONE))
        assertEquals(0, offsetFor(FinishedPeriod.ALL, month(-5), now, ZONE))
    }

    @Test fun countsPeriodsAsReviewsAndInsightsDoAndOpensOnThePageOfTheOneChosen() {
        for (kind in listOf(FinishedPeriod.WEEK, FinishedPeriod.MONTH, FinishedPeriod.YEAR)) {
            for (o in listOf(0, -1, -7)) {
                val a = rangeOf(kind, o, now, ZONE)
                val b = periodRange(kind, o, now, ZONE)
                assertEquals(listOf(b.start, b.end), listOf(a.start, a.end))
            }
        }
        assertEquals(PickPage(2025, 11), pageOf(FinishedPeriod.MONTH, -11, now, ZONE))
        // The week of 26 Oct shows on October's page (most of its days are October's).
        assertEquals(PickPage(2026, 9), pageOf(FinishedPeriod.WEEK, -3, now, ZONE))
        assertEquals(PickPage(2026, 10), pageOf(FinishedPeriod.ALL, 0, now, ZONE))
    }
}
