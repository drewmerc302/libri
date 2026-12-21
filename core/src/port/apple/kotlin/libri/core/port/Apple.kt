// iOS port: the Apple side (iOS and macOS) of :core's java.* stand-ins, on Foundation and POSIX.
@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package libri.core.port

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSComparisonResult
import platform.Foundation.NSDate
import platform.Foundation.NSLocale
import platform.Foundation.NSMakeRange
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSString
import platform.Foundation.NSTimeZone
import platform.Foundation.NSStringCompareOptions
import platform.Foundation.NSCaseInsensitiveSearch
import platform.Foundation.NSDiacriticInsensitiveSearch
import platform.Foundation.compare
import platform.Foundation.currentLocale
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.isEqualToTimeZone
import platform.Foundation.languageCode
import platform.Foundation.localizedStringForLanguageCode
import platform.Foundation.localTimeZone
import platform.Foundation.localeIdentifier
import platform.Foundation.lowercaseStringWithLocale
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.timeZoneForSecondsFromGMT
import platform.Foundation.timeZoneWithName
import platform.Foundation.uppercaseStringWithLocale
import platform.Foundation.NSStringEnumerationByWords
import platform.Foundation.enumerateSubstringsInRange
import kotlinx.cinterop.convert
import kotlinx.cinterop.useContents
import platform.posix.fputs
import platform.posix.stderr

// ---- System ----

internal actual fun currentEpochMillis(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()
internal actual fun writeError(line: String) { fputs(line + "\n", stderr) }

// ---- Locale ----

/** A language tag as the locale's id, "" for ROOT (no language: the plain Unicode rules). */
actual class Locale internal constructor(internal val id: String) {
    internal val ns: NSLocale? get() = if (id.isEmpty()) null else NSLocale(localeIdentifier = id)

    actual fun getDisplayLanguage(inLocale: Locale): String {
        val code = ns?.languageCode ?: return ""
        val shown = (inLocale.ns ?: NSLocale(localeIdentifier = "en")).localizedStringForLanguageCode(code)
        return shown ?: code
    }

    override fun equals(other: Any?): Boolean = other is Locale && other.id == id
    override fun hashCode(): Int = id.hashCode()
    override fun toString(): String = id

    actual companion object {
        actual val ROOT: Locale = Locale("")
        actual val ENGLISH: Locale = Locale("en")
        actual fun forLanguageTag(tag: String): Locale = Locale(tag.replace('-', '_'))
        actual fun getDefault(): Locale = Locale(NSLocale.currentLocale.localeIdentifier)
    }
}

@Suppress("CAST_NEVER_SUCCEEDS")
internal actual fun upperCaseIn(s: String, locale: Locale): String = (s as NSString).uppercaseStringWithLocale(locale.ns)

@Suppress("CAST_NEVER_SUCCEEDS")
internal actual fun lowerCaseIn(s: String, locale: Locale): String = (s as NSString).lowercaseStringWithLocale(locale.ns)

/** `%.Nf`: Java rounds the shortest decimal text of the double half up, and so does this. */
internal actual fun formatFixed(locale: Locale, format: String, value: Double): String {
    val places = Regex("%\\.(\\d+)f").matchEntire(format)?.groupValues?.get(1)?.toInt()
        ?: throw IllegalArgumentException("Only %.Nf is supported: $format")
    if (value.isNaN()) return "NaN"
    if (value.isInfinite()) return if (value > 0) "Infinity" else "-Infinity"
    return BigDecimal(value.toString()).setScale(places, RoundingMode.HALF_UP).toPlainString()
}

actual object URLDecoder {
    actual fun decode(s: String, enc: String): String {
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when (c) {
                '+' -> { out.append(' '); i++ }
                '%' -> {
                    val bytes = ArrayList<Byte>()
                    while (i < s.length && s[i] == '%') {
                        if (i + 2 >= s.length) throw IllegalArgumentException("URLDecoder: Incomplete trailing escape (%) pattern")
                        val hi = s[i + 1].digitToIntOrNull(16)
                        val lo = s[i + 2].digitToIntOrNull(16)
                        if (hi == null || lo == null) throw IllegalArgumentException("URLDecoder: Illegal hex characters in escape (%) pattern")
                        bytes.add(((hi shl 4) or lo).toByte())
                        i += 3
                    }
                    out.append(bytes.toByteArray().decodeToString())
                }
                else -> { out.append(c); i++ }
            }
        }
        return out.toString()
    }
}

// ---- Time ----

actual class TimeZone internal constructor(internal val ns: NSTimeZone) {
    override fun equals(other: Any?): Boolean = other is TimeZone && other.ns.isEqualToTimeZone(ns)
    override fun hashCode(): Int = ns.name.hashCode()
    override fun toString(): String = ns.name

    actual companion object {
        actual fun getDefault(): TimeZone = TimeZone(NSTimeZone.localTimeZone)

        actual fun getTimeZone(id: String): TimeZone {
            NSTimeZone.timeZoneWithName(id)?.let { return TimeZone(it) }
            Regex("GMT([+-])(\\d{1,2})(?::?(\\d{2}))?").matchEntire(id)?.let { m ->
                val seconds = m.groupValues[2].toInt() * 3600 + (m.groupValues[3].toIntOrNull() ?: 0) * 60
                return TimeZone(NSTimeZone.timeZoneForSecondsFromGMT(if (m.groupValues[1] == "-") -seconds.toLong() else seconds.toLong()))
            }
            return TimeZone(NSTimeZone.timeZoneForSecondsFromGMT(0))
        }
    }
}

private const val DAY_MS = 86_400_000L

/** 1582-10-15, the day java.util.GregorianCalendar switches from the Julian calendar, as days since 1970-01-01. */
private const val CUTOVER_DAY = -141_427L

/** Days since 1970-01-01 of year-month-day in the proleptic Gregorian calendar; `day` may run past the month. Month 1..12. */
private fun gregorianDay(year: Long, month: Int, day: Int): Long {
    val y = if (month <= 2) year - 1 else year
    val era = y.floorDiv(400L)
    val yoe = y - era * 400
    val doy = (153 * (if (month > 2) month - 3 else month + 9) + 2) / 5 + day - 1
    val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
    return era * 146097 + doe - 719468
}

/** The same in the Julian calendar. */
private fun julianDay(year: Long, month: Int, day: Int): Long {
    val a = (14 - month) / 12
    val y = year + 4800 - a
    val m = month + 12 * a - 3
    val jdn = day + (153 * m + 2) / 5 + 365 * y + y.floorDiv(4L) - 32083
    return jdn - 2_440_588L
}

/** Day number of the first of a month; year may be 0 or less (1 BC is 0), month any number, as Java's lenient fields. */
private fun firstOfMonth(year: Long, month0: Long): Long {
    val y = year + month0.floorDiv(12L)
    val m = month0.mod(12L).toInt() + 1
    val g = gregorianDay(y, m, 1)
    return if (g < CUTOVER_DAY) julianDay(y, m, 1) else g
}

private class Civil(val year: Long, val month0: Int, val day: Int)

private fun civilOf(epochDay: Long): Civil {
    if (epochDay >= CUTOVER_DAY) {
        val z = epochDay + 719468
        val era = z.floorDiv(146097L)
        val doe = z - era * 146097
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = (doy - (153 * mp + 2) / 5 + 1).toInt()
        val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
        return Civil(yoe + era * 400 + (if (m <= 2) 1 else 0), m - 1, d)
    }
    val c = epochDay + 2_440_588L + 32082
    val d = (4 * c + 3).floorDiv(1461L)
    val e = c - (1461 * d).floorDiv(4L)
    val m = (5 * e + 2) / 153
    return Civil(d - 4800 + m / 10, (m + 3 - 12 * (m / 10)).toInt() - 1, (e - (153 * m + 2) / 5 + 1).toInt())
}

private fun TimeZone.offsetAt(ms: Long): Long = ns.secondsFromGMTForDate(NSDate.dateWithTimeIntervalSince1970(ms / 1000.0)) * 1000L

/**
 * The instant of a wall-clock reading `wall` (local time as if it were UTC), as Java reads it: in the gap of a spring-forward
 * the offset from before the change, in the repeated hour of a fall-back the offset from after it.
 */
private fun TimeZone.wallToInstant(wall: Long): Long {
    val before = offsetAt(wall - 36 * 3_600_000L)
    val after = offsetAt(wall + 36 * 3_600_000L)
    if (before == after) return wall - before
    // The change is somewhere in between: the first whole second at which the offset is no longer `before`.
    var lo = (wall - 36 * 3_600_000L).floorDiv(1000L)
    var hi = (wall + 36 * 3_600_000L).floorDiv(1000L)
    while (hi - lo > 1) {
        val mid = lo + (hi - lo) / 2
        if (offsetAt(mid * 1000L) == before) lo = mid else hi = mid
    }
    val change = hi * 1000L
    val now = offsetAt(change)
    return wall - if (wall >= change + now) now else before
}

private class AppleCalendar(private val zone: TimeZone) : CalendarCore {
    private var millis = currentEpochMillis()
    private var timeValid = true
    private var fieldsValid = false
    private var year = 1970L
    private var month = 0
    private var day = 1
    private var hour = 0
    private var minute = 0
    private var second = 0
    private var ms = 0
    private var localDay = 0L

    override var timeInMillis: Long
        get() { resolve(); return millis }
        set(value) { millis = value; timeValid = true; fieldsValid = false }

    private fun resolve() {
        if (timeValid) return
        val first = firstOfMonth(year, month.toLong())
        val wall = (first + day - 1) * DAY_MS + hour * 3_600_000L + minute * 60_000L + second * 1000L + ms
        millis = zone.wallToInstant(wall)
        timeValid = true
        fieldsValid = false
    }

    private fun fields() {
        resolve()
        if (fieldsValid) return
        val local = millis + zone.offsetAt(millis)
        localDay = local.floorDiv(DAY_MS)
        val tod = local.mod(DAY_MS)
        val c = civilOf(localDay)
        year = c.year; month = c.month0; day = c.day
        hour = (tod / 3_600_000L).toInt(); minute = (tod / 60_000L % 60).toInt(); second = (tod / 1000L % 60).toInt(); ms = (tod % 1000L).toInt()
        fieldsValid = true
    }

    /** The fields to edit: the pending ones, or those of the time. */
    private fun editable() { if (timeValid) fields() }

    override fun get(field: Int): Int {
        fields()
        return when (field) {
            Calendar.YEAR -> if (year <= 0) (1 - year).toInt() else year.toInt()
            Calendar.MONTH -> month
            Calendar.DAY_OF_MONTH -> day
            Calendar.DAY_OF_YEAR -> (localDay - firstOfMonth(year, 0) + 1).toInt()
            Calendar.DAY_OF_WEEK -> (localDay + 4).mod(7L).toInt() + 1
            Calendar.HOUR_OF_DAY -> hour
            Calendar.MINUTE -> minute
            Calendar.SECOND -> second
            Calendar.MILLISECOND -> ms
            else -> throw IllegalArgumentException("Calendar field $field is not supported")
        }
    }

    override fun set(field: Int, value: Int) {
        editable()
        when (field) {
            Calendar.YEAR -> year = value.toLong()
            Calendar.MONTH -> month = value
            Calendar.DAY_OF_MONTH -> day = value
            Calendar.HOUR_OF_DAY -> hour = value
            Calendar.MINUTE -> minute = value
            Calendar.SECOND -> second = value
            Calendar.MILLISECOND -> ms = value
            else -> throw IllegalArgumentException("Calendar field $field cannot be set")
        }
        timeValid = false
    }

    override fun set(year: Int, month: Int, day: Int) {
        editable()
        this.year = year.toLong(); this.month = month; this.day = day
        timeValid = false
    }

    override fun clear() {
        year = 1970; month = 0; day = 1; hour = 0; minute = 0; second = 0; ms = 0
        timeValid = false
    }
}

internal actual fun newCalendarCore(zone: TimeZone): CalendarCore = AppleCalendar(zone)

// ---- Collation ----

private class AppleKey(val text: String, val strength: Int)

/** Characters Java's collator skips whatever the strength (control characters). */
private fun skippedAlways(c: Char): Boolean = c.code in 1..8 || c.code in 0x0e..0x1f || c.code in 0x7f..0x9f

/**
 * Characters Java's collator skips at PRIMARY and then counts as a minor difference (a string holding one is greater than
 * the same without): white space, the hyphen, the no-break space and the soft hyphen. NSString counts them as letters
 * that sort first, which would put "de la Cruz" apart from "Delacroix".
 */
private fun skippedAtPrimary(c: Char): Boolean = c.code in 0x09..0x0d || c == ' ' || c == '-' || c == '\u00a0' || c == '\u00ad'

private class AppleCollator(private val locale: NSLocale) : CollatorCore {
    @Suppress("CAST_NEVER_SUCCEEDS")
    private fun order(a: String, b: String, options: NSStringCompareOptions): Int {
        val na = a as NSString
        val r: NSComparisonResult = na.compare(b, options, NSMakeRange(0u, na.length), locale)
        return if (r < 0) -1 else if (r > 0) 1 else 0
    }

    /** Java's PRIMARY ignores case and marks, SECONDARY ignores case; canonical equivalents are equal here whatever the decomposition. */
    private fun options(strength: Int): NSStringCompareOptions = when (strength) {
        Collator.PRIMARY -> NSCaseInsensitiveSearch or NSDiacriticInsensitiveSearch
        Collator.SECONDARY -> NSCaseInsensitiveSearch
        else -> 0u
    }

    private fun letters(s: String): String =
        if (s.none { skippedAlways(it) || skippedAtPrimary(it) }) s else s.filterNot { skippedAlways(it) || skippedAtPrimary(it) }

    /** What was skipped at PRIMARY, with where: the tie-break for the other strengths. */
    private fun skipped(s: String): String {
        val out = StringBuilder()
        var at = 0
        for (c in s) {
            if (skippedAlways(c)) continue
            if (skippedAtPrimary(c)) out.append(at).append(':').append(c).append(';') else at++
        }
        return out.toString()
    }

    private fun skippedOrder(a: String, b: String): Int {
        val x = skipped(a)
        val y = skipped(b)
        if (x == y) return 0
        if (x.isEmpty()) return -1
        if (y.isEmpty()) return 1
        return if (x < y) -1 else 1
    }

    private fun full(a: String, b: String, strength: Int): Int {
        val r = order(letters(a), letters(b), options(strength))
        if (r != 0 || strength == Collator.PRIMARY) return r
        return skippedOrder(a, b)
    }

    override fun compare(a: String, b: String, strength: Int, decomposition: Int): Int = full(a, b, strength)
    override fun key(s: String, strength: Int, decomposition: Int): Any = AppleKey(s, strength)
    override fun compareKeys(a: Any, b: Any): Int = full((a as AppleKey).text, (b as AppleKey).text, a.strength)
}

internal actual fun newCollatorCore(locale: Locale): CollatorCore =
    AppleCollator(locale.ns ?: NSLocale(localeIdentifier = "en_US_POSIX"))

// ---- BigDecimal ----

/** value = (-1 if negative) digits x 10^-scale; digits has no leading zeros ("0" for zero). */
actual class BigDecimal private constructor(private val negative: Boolean, private val digits: String, private val scale: Int) {
    actual constructor(value: Double) : this(exact(value))
    actual constructor(value: String) : this(parse(value))
    private constructor(other: BigDecimal) : this(other.negative, other.digits, other.scale)

    actual fun setScale(digits: Int, mode: RoundingMode): BigDecimal {
        if (digits >= scale) return of(negative, this.digits + "0".repeat(digits - scale), digits)
        val keep = this.digits.length - (scale - digits)
        if (keep < 0) return of(negative, "0", digits)
        val kept = this.digits.substring(0, keep)
        val up = this.digits.length > keep && this.digits[keep] >= '5'
        return of(negative, if (up) increment(kept.ifEmpty { "0" }) else kept.ifEmpty { "0" }, digits)
    }

    actual fun movePointLeft(n: Int): BigDecimal {
        val s = scale + n
        return if (s >= 0) of(negative, digits, s) else of(negative, digits + "0".repeat(-s), 0)
    }

    actual fun stripTrailingZeros(): BigDecimal {
        if (digits == "0") return of(false, "0", 0)
        val t = digits.trimEnd('0')
        return of(negative, t, scale - (digits.length - t.length))
    }

    actual fun toPlainString(): String {
        val sign = if (negative && digits != "0") "-" else ""
        if (scale <= 0) return sign + digits + "0".repeat(-scale).let { if (digits == "0") "" else it }
        if (digits.length <= scale) return sign + "0." + "0".repeat(scale - digits.length) + digits
        return sign + digits.substring(0, digits.length - scale) + "." + digits.substring(digits.length - scale)
    }

    actual companion object {
        actual fun valueOf(value: Long): BigDecimal =
            of(value < 0, if (value == Long.MIN_VALUE) "9223372036854775808" else kotlin.math.abs(value).toString(), 0)

        private fun of(negative: Boolean, digits: String, scale: Int): BigDecimal {
            val d = digits.trimStart('0').ifEmpty { "0" }
            return BigDecimal(negative && d != "0", d, scale)
        }

        private fun increment(d: String): String {
            val a = d.toCharArray()
            var i = a.size - 1
            while (i >= 0) {
                if (a[i] == '9') { a[i] = '0'; i-- } else { a[i] = a[i] + 1; return a.concatToString() }
            }
            return "1" + a.concatToString()
        }

        private fun multiply(digits: IntArray, size: Int, by: Int): Int {
            var carry = 0
            for (i in 0 until size) {
                val v = digits[i] * by + carry
                digits[i] = v % 10
                carry = v / 10
            }
            var n = size
            while (carry > 0) { digits[n++] = carry % 10; carry /= 10 }
            return n
        }

        /** The double's exact value, as java.math.BigDecimal(double): the mantissa made odd, then its powers of 2 or 5. */
        private fun exact(value: Double): BigDecimal {
            if (value.isNaN() || value.isInfinite()) throw NumberFormatException("Infinite or NaN")
            val bits = value.toRawBits()
            val negative = bits < 0
            val e = ((bits ushr 52) and 0x7FF).toInt()
            var m = if (e == 0) (bits and 0xFFFFFFFFFFFFFL) shl 1 else (bits and 0xFFFFFFFFFFFFFL) or (1L shl 52)
            var exp = e - 1075
            if (m == 0L) return of(false, "0", 0)
            while (m and 1L == 0L) { m = m shr 1; exp++ }
            val digits = IntArray(1100)
            var size = 0
            var rest = m
            while (rest > 0) { digits[size++] = (rest % 10).toInt(); rest /= 10 }
            val factor = if (exp >= 0) 2 else 5
            repeat(kotlin.math.abs(exp)) { size = multiply(digits, size, factor) }
            val text = StringBuilder(size)
            for (i in size - 1 downTo 0) text.append(('0' + digits[i]))
            return of(negative, text.toString(), if (exp >= 0) 0 else -exp)
        }

        private fun parse(text: String): BigDecimal {
            val m = Regex("([+-]?)(\\d*)(?:\\.(\\d*))?(?:[eE]([+-]?\\d+))?").matchEntire(text)
                ?: throw NumberFormatException("Character array is missing \"exponent\" mark 'e' or 'E'.")
            val whole = m.groupValues[2]
            val fraction = m.groupValues[3]
            if (whole.isEmpty() && fraction.isEmpty()) throw NumberFormatException("No digits found.")
            val exponent = m.groupValues[4].ifEmpty { "0" }.toInt()
            val s = fraction.length - exponent
            val d = whole + fraction
            return if (s >= 0) of(m.groupValues[1] == "-", d, s) else of(m.groupValues[1] == "-", d + "0".repeat(-s), 0)
        }
    }
}

// ---- TreeMap ----

/** Keys in their natural order, in a sorted list (a binary search for each lookup): core keeps only small maps in it. */
actual class TreeMap<K, V> actual constructor() : AbstractMutableMap<K, V>() {
    private val ks = ArrayList<K>()
    private val vs = ArrayList<V>()

    @Suppress("UNCHECKED_CAST")
    private fun find(key: K): Int {
        var lo = 0
        var hi = ks.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val c = (ks[mid] as Comparable<Any?>).compareTo(key)
            if (c < 0) lo = mid + 1 else if (c > 0) hi = mid - 1 else return mid
        }
        return -(lo + 1)
    }

    override val size: Int get() = ks.size
    override fun containsKey(key: K): Boolean = find(key) >= 0
    override fun get(key: K): V? = find(key).let { if (it >= 0) vs[it] else null }

    override fun put(key: K, value: V): V? {
        val at = find(key)
        if (at >= 0) return vs.set(at, value)
        ks.add(-(at + 1), key)
        vs.add(-(at + 1), value)
        return null
    }

    override fun remove(key: K): V? {
        val at = find(key)
        if (at < 0) return null
        ks.removeAt(at)
        return vs.removeAt(at)
    }

    override fun clear() { ks.clear(); vs.clear() }

    private inner class Entry(var index: Int) : MutableMap.MutableEntry<K, V> {
        override val key: K get() = ks[index]
        override val value: V get() = vs[index]
        override fun setValue(newValue: V): V = vs.set(index, newValue)
    }

    override val entries: MutableSet<MutableMap.MutableEntry<K, V>>
        get() = object : AbstractMutableSet<MutableMap.MutableEntry<K, V>>() {
            override val size: Int get() = ks.size
            override fun add(element: MutableMap.MutableEntry<K, V>): Boolean = throw UnsupportedOperationException()
            override fun iterator(): MutableIterator<MutableMap.MutableEntry<K, V>> = object : MutableIterator<MutableMap.MutableEntry<K, V>> {
                private var next = 0
                override fun hasNext(): Boolean = next < ks.size
                override fun next(): MutableMap.MutableEntry<K, V> = Entry(next++)
                override fun remove() { next--; ks.removeAt(next); vs.removeAt(next) }
            }
        }
}

actual fun wordSegments(text: String, each: (start: Int, end: Int) -> Unit) {
    if (text.isEmpty()) return
    (text as NSString).enumerateSubstringsInRange(NSMakeRange(0u, text.length.convert()), NSStringEnumerationByWords) { _, range, _, _ ->
        range.useContents { each(location.toInt(), (location + length).toInt()) }
    }
}
