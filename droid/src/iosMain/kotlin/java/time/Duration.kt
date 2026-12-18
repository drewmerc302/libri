package java.time

/** A span of time as java.time.Duration, only as far as SyncFence.await names it. */
class Duration private constructor(private val nanos: Long) : Comparable<Duration> {
    fun toNanos(): Long = nanos
    fun toMillis(): Long = nanos / 1_000_000L
    fun getSeconds(): Long = nanos / 1_000_000_000L
    override fun compareTo(other: Duration): Int = nanos.compareTo(other.nanos)
    override fun equals(other: Any?): Boolean = other is Duration && other.nanos == nanos
    override fun hashCode(): Int = nanos.hashCode()
    override fun toString(): String = "PT${nanos / 1e9}S"

    companion object {
        val ZERO = Duration(0L)
        fun ofNanos(n: Long) = Duration(n)
        fun ofMillis(ms: Long) = Duration(ms * 1_000_000L)
        fun ofSeconds(s: Long) = Duration(s * 1_000_000_000L)
    }
}
