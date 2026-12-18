package java.util

import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970

/** java.util.Date: milliseconds since 1970-01-01 UTC. */
class Date(private var millis: Long) : Comparable<Date> {
    constructor() : this((NSDate().timeIntervalSince1970 * 1000.0).toLong())

    var time: Long
        get() = millis
        set(value) { millis = value }

    fun getTime(): Long = millis
    fun setTime(t: Long) { millis = t }
    fun before(other: Date): Boolean = millis < other.millis
    fun after(other: Date): Boolean = millis > other.millis
    override fun compareTo(other: Date): Int = millis.compareTo(other.millis)
    override fun equals(other: Any?): Boolean = other is Date && other.millis == millis
    override fun hashCode(): Int = (millis xor (millis ushr 32)).toInt()
    override fun toString(): String = "Date($millis)"
}
