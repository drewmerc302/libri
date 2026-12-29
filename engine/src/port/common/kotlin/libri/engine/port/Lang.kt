// iOS port: the java.lang pieces the engine calls, in common Kotlin. Imported with `libri.engine.port.*`, which takes
// precedence over java.lang's default imports, so on the JVM these run too; each keeps the JVM's behavior.
package libri.engine.port

import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.InvocationKind
import kotlin.contracts.contract
import kotlin.math.floor
import kotlin.math.sign
import kotlin.time.TimeSource

private val origin = TimeSource.Monotonic.markNow()

object System {
    fun arraycopy(src: ByteArray, srcPos: Int, dest: ByteArray, destPos: Int, length: Int) { src.copyInto(dest, destPos, srcPos, srcPos + length) }
    fun arraycopy(src: CharArray, srcPos: Int, dest: CharArray, destPos: Int, length: Int) { src.copyInto(dest, destPos, srcPos, srcPos + length) }
    fun arraycopy(src: ShortArray, srcPos: Int, dest: ShortArray, destPos: Int, length: Int) { src.copyInto(dest, destPos, srcPos, srcPos + length) }
    fun arraycopy(src: IntArray, srcPos: Int, dest: IntArray, destPos: Int, length: Int) { src.copyInto(dest, destPos, srcPos, srcPos + length) }
    fun arraycopy(src: LongArray, srcPos: Int, dest: LongArray, destPos: Int, length: Int) { src.copyInto(dest, destPos, srcPos, srcPos + length) }
    fun arraycopy(src: FloatArray, srcPos: Int, dest: FloatArray, destPos: Int, length: Int) { src.copyInto(dest, destPos, srcPos, srcPos + length) }
    fun arraycopy(src: DoubleArray, srcPos: Int, dest: DoubleArray, destPos: Int, length: Int) { src.copyInto(dest, destPos, srcPos, srcPos + length) }
    fun arraycopy(src: BooleanArray, srcPos: Int, dest: BooleanArray, destPos: Int, length: Int) { src.copyInto(dest, destPos, srcPos, srcPos + length) }
    fun <T> arraycopy(src: Array<out T>, srcPos: Int, dest: Array<T>, destPos: Int, length: Int) { src.copyInto(dest, destPos, srcPos, srcPos + length) }
    fun nanoTime(): Long = origin.elapsedNow().inWholeNanoseconds
}

object Math {
    const val PI: Double = kotlin.math.PI
    fun abs(x: Int): Int = kotlin.math.abs(x)
    fun abs(x: Long): Long = kotlin.math.abs(x)
    fun abs(x: Float): Float = kotlin.math.abs(x)
    fun abs(x: Double): Double = kotlin.math.abs(x)
    /** java.lang.Math.round: floor(x + 0.5), NaN to 0, saturating. */
    fun round(x: Float): Int = floor(x + 0.5f).toInt()
    fun round(x: Double): Long = floor(x + 0.5).toLong()
    fun ceil(x: Double): Double = kotlin.math.ceil(x)
}

object Integer {
    fun numberOfTrailingZeros(i: Int): Int = i.countTrailingZeroBits()
    fun signum(i: Int): Int = i.sign
}

/** java.lang.Character, the members the engine uses. Categories match Java's numbers (CharCategory.value is Java's). */
object Character {
    const val NON_SPACING_MARK: Byte = 6
    const val ENCLOSING_MARK: Byte = 7
    const val COMBINING_SPACING_MARK: Byte = 8
    const val FORMAT: Byte = 16
    private const val SPACE_SEPARATOR = 12
    private const val LINE_SEPARATOR = 13
    private const val PARAGRAPH_SEPARATOR = 14

    // Java's own answers, not Kotlin's Char functions (which differ in Unicode version and in corners): the JVM asks
    // java.lang.Character, every other platform the generated tables (libri.engine.port.unicode), so both agree everywhere.
    fun getType(c: Char): Int = codePointType(c.code)
    fun getType(cp: Int): Int = codePointType(cp)
    fun isLetterOrDigit(c: Char): Boolean = codePointIsLetterOrDigit(c.code)
    fun isLetterOrDigit(cp: Int): Boolean = codePointIsLetterOrDigit(cp)
    fun isLowerCase(c: Char): Boolean = codePointIsLowerCase(c.code)
    fun isLowerCase(cp: Int): Boolean = codePointIsLowerCase(cp)
    fun toLowerCase(c: Char): Char = codePointToLowerCase(c.code).toChar()

    /** Java's isWhitespace, which is not Kotlin's: no-break spaces are not white space; the four separators U+001C..1F are. */
    fun isWhitespace(c: Char): Boolean = when (c) {
        '\t', '\n', '\u000B', '\u000C', '\r', '\u001C', '\u001D', '\u001E', '\u001F' -> true
        '\u00A0', '\u2007', '\u202F' -> false
        else -> codePointType(c.code).let { it == SPACE_SEPARATOR || it == LINE_SEPARATOR || it == PARAGRAPH_SEPARATOR }
    }

    fun digit(c: Char, radix: Int): Int = codePointDigit(c.code, radix)
    fun isHighSurrogate(c: Char): Boolean = c.isHighSurrogate()
    fun isLowSurrogate(c: Char): Boolean = c.isLowSurrogate()
    fun isSurrogate(c: Char): Boolean = c.isSurrogate()
    fun isValidCodePoint(cp: Int): Boolean = cp in 0..0x10FFFF
    fun charCount(cp: Int): Int = if (cp >= 0x10000) 2 else 1
    fun toCodePoint(high: Char, low: Char): Int = ((high.code - 0xD800) shl 10) + (low.code - 0xDC00) + 0x10000
    fun highSurrogate(cp: Int): Char = ((cp ushr 10) + (0xD800 - (0x10000 ushr 10))).toChar()
    fun lowSurrogate(cp: Int): Char = ((cp and 0x3FF) + 0xDC00).toChar()
    fun toChars(cp: Int): CharArray = if (cp < 0x10000) charArrayOf(cp.toChar()) else charArrayOf(highSurrogate(cp), lowSurrogate(cp))

    fun codePointAt(a: CharArray, index: Int): Int {
        val c = a[index]
        if (c.isHighSurrogate() && index + 1 < a.size && a[index + 1].isLowSurrogate()) return toCodePoint(c, a[index + 1])
        return c.code
    }

    fun codePointAt(s: CharSequence, index: Int): Int {
        val c = s[index]
        if (c.isHighSurrogate() && index + 1 < s.length && s[index + 1].isLowSurrogate()) return toCodePoint(c, s[index + 1])
        return c.code
    }
}

/** java.lang.Character's classification of a code point: the JVM's own, the generated tables elsewhere. */
expect fun codePointType(cp: Int): Int
expect fun codePointIsLetterOrDigit(cp: Int): Boolean
expect fun codePointIsLowerCase(cp: Int): Boolean
expect fun codePointDigit(cp: Int, radix: Int): Int
expect fun codePointToLowerCase(cp: Int): Int

/** JVM members the engine calls on Kotlin types: on the JVM the member wins over these extensions. */
fun StringBuilder.append(str: CharArray, offset: Int, len: Int): StringBuilder = appendRange(str, offset, offset + len)
fun String.codePointAt(index: Int): Int = Character.codePointAt(this, index)
fun <K, V> MutableMap<K, V>.putIfAbsent(key: K, value: V): V? = get(key) ?: run { put(key, value); null }

/** An exception made with no stack trace, for control flow (the JVM's 4-argument constructor). Off the JVM it has one. */
expect open class QuietRuntimeException(message: String?) : RuntimeException
expect open class QuietException(message: String?) : Exception

/** LinkedHashMap(capacity, 0.75f, accessOrder = true): a get moves an entry last, so keys.first() is the least recent. */
expect fun <K, V> lruMap(capacity: Int): MutableMap<K, V>

/** An access-ordered map from an insertion-ordered one: a get or put moves the entry to the end. */
class AccessOrderMap<K, V> : AbstractMutableMap<K, V>() {
    private val m = LinkedHashMap<K, V>()
    override val entries: MutableSet<MutableMap.MutableEntry<K, V>> get() = m.entries
    override val size: Int get() = m.size
    override fun containsKey(key: K): Boolean = m.containsKey(key)
    @Suppress("UNCHECKED_CAST")
    override fun get(key: K): V? {
        if (!m.containsKey(key)) return null
        val v = m.remove(key) as V
        m[key] = v
        return v
    }
    override fun put(key: K, value: V): V? { val old = m.remove(key); m[key] = value; return old }
    override fun remove(key: K): V? = m.remove(key)
    override fun clear() = m.clear()
}

/** java.util.Arrays.binarySearch on a sorted IntArray: the key's index, else -(where it would go) - 1. */
fun IntArray.binarySearch(key: Int): Int {
    var lo = 0
    var hi = size - 1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        val v = this[mid]
        when {
            v < key -> lo = mid + 1
            v > key -> hi = mid - 1
            else -> return mid
        }
    }
    return -(lo + 1)
}

fun String(chars: CharArray): String = chars.concatToString()
fun String(chars: CharArray, offset: Int, length: Int): String = chars.concatToString(offset, offset + length)

/** Throwable.initCause: a member on the JVM (which wins over this); on other platforms the cause is dropped. */
fun Throwable.initCause(cause: Throwable?): Throwable = this

expect open class IOException : Exception {
    constructor()
    constructor(message: String?)
    constructor(message: String?, cause: Throwable?)
}

expect interface Closeable : AutoCloseable {
    override fun close()
}

expect fun interface Runnable {
    fun run()
}

/** Never thrown off the JVM: Kotlin/Native cannot catch a stack overflow, it ends the process. */
expect open class StackOverflowError : Error

expect fun availableProcessors(): Int

/**
 * synchronized(lock) { }: the object's monitor on the JVM, a per-object reentrant monitor of its own on Apple (Monitors.kt).
 * Common, for the contract: the engine assigns vals inside these blocks, which needs "called exactly once".
 */
@OptIn(ExperimentalContracts::class)
inline fun <R> synchronized(lock: Any, block: () -> R): R {
    contract { callsInPlace(block, InvocationKind.EXACTLY_ONCE) }
    return withLock(lock, block)
}

expect inline fun <R> withLock(lock: Any, block: () -> R): R

/** Object.wait(): the caller is inside synchronized(lock); lets go of that monitor whole, sleeps until a notify, takes it back to the same depth. May return for nothing, so callers loop. */
expect fun monitorWait(lock: Any)

/** Object.notifyAll(): wakes the threads waiting on `lock`'s monitor, and no others; the caller is inside synchronized(lock). */
expect fun monitorNotifyAll(lock: Any)

/** java.lang.ThreadLocal.withInitial. */
interface PerThread<T> {
    fun get(): T
    fun set(value: T)
}

expect fun <T> perThread(initial: () -> T): PerThread<T>
