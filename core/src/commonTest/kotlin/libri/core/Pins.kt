package libri.core

import libri.core.port.TimeZone
import kotlin.test.fail

/** The zones and instants the date tests pin: every test names its zone, so the machine's own never decides. */
val UTC: TimeZone = TimeZone.getTimeZone("UTC")
val NEW_YORK: TimeZone = TimeZone.getTimeZone("America/New_York")

/** An instant in UTC, from its civil date (days from civil, so no calendar under test makes its own inputs). */
fun utc(year: Int, month: Int, day: Int, hour: Int = 0, minute: Int = 0, second: Int = 0, ms: Int = 0): Long {
    val y = if (month <= 2) year - 1 else year
    val era = y.floorDiv(400)
    val yoe = y - era * 400
    val doy = (153 * (if (month > 2) month - 3 else month + 9) + 2) / 5 + day - 1
    val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
    val days = era.toLong() * 146097 + doe - 719468
    return days * 86_400_000L + hour * 3_600_000L + minute * 60_000L + second * 1000L + ms
}

/**
 * Compares what the code gives with what the JVM gave (the expected texts, by name), and says every difference at once.
 * A name with no expected text is a difference too.
 */
class Pins(private val expected: Map<String, String>) {
    private val wrong = ArrayList<String>()

    fun eq(name: String, actual: Any?) {
        val text = actual.toString()
        val want = expected[name]
        if (want != text) wrong += "$name: expected <$want> but was <$text>"
    }

    fun done() {
        if (wrong.isNotEmpty()) fail(wrong.joinToString("\n", prefix = "\n"))
    }
}
