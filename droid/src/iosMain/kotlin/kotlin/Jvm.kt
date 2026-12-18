// The names the app's Kotlin files use with no import, which on the JVM come from java.lang.* and kotlin.jvm.* (both
// default imports there). Kotlin/Native default-imports `kotlin.*`, so they are declared in this package
// (-Xallow-kotlin-package), each a thin delegate to the engine's or core's port or to Foundation. See docs/ios/droid-jvm.md.
@file:OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class, ExperimentalContracts::class)

package kotlin

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.convert
import libri.engine.port.monitorNotifyAll
import libri.engine.port.monitorWait
import platform.Foundation.NSProcessInfo
import platform.Foundation.timeIntervalSince1970
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_after
import platform.darwin.dispatch_get_global_queue
import platform.darwin.dispatch_time
import platform.posix.QOS_CLASS_DEFAULT
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.InvocationKind
import kotlin.contracts.contract
import kotlin.experimental.ExperimentalNativeApi
import kotlin.math.pow
import kotlin.native.identityHashCode

// ---- annotations (kotlin.jvm.*, kotlin.concurrent) ----

typealias Volatile = kotlin.concurrent.Volatile

// kotlin.jvm's own are optional expectations, which cannot be aliased; on Native they change nothing, so these do not either.
annotation class JvmField
annotation class JvmStatic
annotation class JvmOverloads
annotation class JvmName(val name: String)
annotation class Synchronized

// ---- java.lang types the engine's and core's ports already stand in for: the same types ----

/** The engine's Runnable (engine.book.Work takes it): the app's `override fun reading(task: Runnable)` overrides that. */
typealias Runnable = libri.engine.port.Runnable
typealias Math = libri.engine.port.Math
typealias System = libri.engine.port.System
typealias Integer = libri.engine.port.Integer
/** core's Object: `synchronized(o)`, `o.wait()` and `o.notifyAll()` on it use the engine's per-object monitor. */
typealias Object = libri.core.port.Object

// ---- synchronized, wait, notify ----

/** The object's own monitor (the engine's per-object monitors on Apple), never a global lock. Reentrant, as Java's. */
inline fun <R> synchronized(lock: Any, block: () -> R): R {
    contract { callsInPlace(block, InvocationKind.EXACTLY_ONCE) }
    return libri.engine.port.synchronized(lock, block)
}

fun Object.wait() = monitorWait(this)

/**
 * Waits for a notify, or for `timeoutMs` (0: as long as it takes). The engine's monitors cannot time a wait out, so a
 * timer takes the monitor after the time and wakes the waiters; it can wake others early too, which Java allows (callers
 * loop on their own condition).
 */
fun Object.wait(timeoutMs: Long) {
    if (timeoutMs <= 0L) { monitorWait(this); return }
    val lock: Any = this
    dispatch_after(
        dispatch_time(DISPATCH_TIME_NOW, timeoutMs * 1_000_000L),
        dispatch_get_global_queue(QOS_CLASS_DEFAULT.convert(), 0u),
    ) { libri.engine.port.withLock(lock) { monitorNotifyAll(lock) } }
    monitorWait(this)
}

fun Object.notifyAll() = monitorNotifyAll(this)

/** Java's notify wakes one waiter; waking all is allowed (waiters loop), and the engine's monitors have no single wake. */
fun Object.notify() = monitorNotifyAll(this)

// ---- Math ----

fun Math.floor(x: Double): Double = kotlin.math.floor(x)
fun Math.sin(x: Double): Double = kotlin.math.sin(x)
fun Math.cos(x: Double): Double = kotlin.math.cos(x)
fun Math.tan(x: Double): Double = kotlin.math.tan(x)
fun Math.atan(x: Double): Double = kotlin.math.atan(x)
fun Math.atan2(y: Double, x: Double): Double = kotlin.math.atan2(y, x)
fun Math.exp(x: Double): Double = kotlin.math.exp(x)
fun Math.log(x: Double): Double = kotlin.math.ln(x)
fun Math.sqrt(x: Double): Double = kotlin.math.sqrt(x)
fun Math.pow(a: Double, b: Double): Double = a.pow(b)
fun Math.hypot(x: Double, y: Double): Double = kotlin.math.hypot(x, y)
fun Math.toRadians(deg: Double): Double = deg / 180.0 * kotlin.math.PI
fun Math.toDegrees(rad: Double): Double = rad * 180.0 / kotlin.math.PI
fun Math.signum(x: Double): Double = if (x.isNaN() || x == 0.0) x else if (x > 0) 1.0 else -1.0
fun Math.signum(x: Float): Float = if (x.isNaN() || x == 0f) x else if (x > 0) 1f else -1f
fun Math.max(a: Int, b: Int): Int = if (a >= b) a else b
fun Math.max(a: Long, b: Long): Long = if (a >= b) a else b
fun Math.max(a: Float, b: Float): Float = kotlin.math.max(a, b)
fun Math.max(a: Double, b: Double): Double = kotlin.math.max(a, b)
fun Math.min(a: Int, b: Int): Int = if (a <= b) a else b
fun Math.min(a: Long, b: Long): Long = if (a <= b) a else b
fun Math.min(a: Float, b: Float): Float = kotlin.math.min(a, b)
fun Math.min(a: Double, b: Double): Double = kotlin.math.min(a, b)
fun Math.floorDiv(a: Int, b: Int): Int = a.floorDiv(b)
fun Math.floorDiv(a: Long, b: Long): Long = a.floorDiv(b)
fun Math.floorMod(a: Int, b: Int): Int = a.mod(b)
fun Math.floorMod(a: Long, b: Long): Long = a.mod(b)
/** Round half to even, as java.lang.Math.rint. */
fun Math.rint(x: Double): Double = kotlin.math.round(x)

// ---- System ----

fun System.currentTimeMillis(): Long = (platform.Foundation.NSDate().timeIntervalSince1970 * 1000.0).toLong()
fun System.identityHashCode(o: Any?): Int = o?.identityHashCode() ?: 0
fun System.lineSeparator(): String = "\n"
fun System.getProperty(key: String): String? = when (key) {
    "line.separator" -> "\n"
    "file.separator" -> "/"
    "os.name" -> "iOS"
    "java.vm.name" -> "Kotlin/Native"
    else -> null
}
fun System.getenv(name: String): String? = NSProcessInfo.processInfo.environment[name] as? String
fun System.exit(status: Int): Nothing { platform.posix.exit(status); throw IllegalStateException() }

// ---- Integer ----

val Integer.MAX_VALUE: Int get() = Int.MAX_VALUE
val Integer.MIN_VALUE: Int get() = Int.MIN_VALUE
/** The unsigned hex digits of the 32 bits, no leading zeros. */
fun Integer.toHexString(i: Int): String = i.toUInt().toString(16)
fun Integer.toBinaryString(i: Int): String = i.toUInt().toString(2)
fun Integer.toString(i: Int): String = i.toString()
fun Integer.valueOf(i: Int): Int = i
fun Integer.parseInt(s: String): Int = s.toInt()
fun Integer.parseInt(s: String, radix: Int): Int = s.toInt(radix)
fun Integer.bitCount(i: Int): Int = i.countOneBits()
fun Integer.compare(a: Int, b: Int): Int = a.compareTo(b)
fun Integer.numberOfLeadingZeros(i: Int): Int = i.countLeadingZeroBits()
fun Integer.highestOneBit(i: Int): Int = i.takeHighestOneBit()

// ---- Runtime ----

/** java.lang.Runtime: processors from NSProcessInfo; the memory figures are the device's, since Native has no heap limit. */
object Runtime {
    fun getRuntime(): Runtime = this
    fun availableProcessors(): Int = NSProcessInfo.processInfo.activeProcessorCount.toInt()
    /** What the app may use: half the device's memory, the nearest to a JVM heap limit. */
    fun maxMemory(): Long = (NSProcessInfo.processInfo.physicalMemory / 2uL).toLong()
    fun totalMemory(): Long = maxMemory()
    fun freeMemory(): Long = maxMemory()
    @OptIn(kotlin.native.runtime.NativeRuntimeApi::class)
    fun gc() { kotlin.native.runtime.GC.collect() }
    fun exit(status: Int): Nothing { platform.posix.exit(status); throw IllegalStateException() }
}

// ---- Class and javaClass ----

/** `x.javaClass`: the class of the object, carrying name and simpleName as the app reads them. */
@Suppress("UNCHECKED_CAST")
val <T : Any> T.javaClass: Class<T> get() = Class(this::class as kotlin.reflect.KClass<T>)

// ---- stack traces ----

/** java.lang.StackTraceElement. Parsed from Kotlin/Native's own symbol text, so it carries what that shows (see docs/ios/droid-jvm.md). */
class StackTraceElement(val className: String, val methodName: String, val fileName: String?, val lineNumber: Int) {
    override fun toString(): String = "$className.$methodName(" + (fileName?.let { if (lineNumber >= 0) "$it:$lineNumber" else it } ?: "Unknown Source") + ")"
    override fun equals(other: Any?): Boolean = other is StackTraceElement && other.toString() == toString()
    override fun hashCode(): Int = toString().hashCode()
}

private val frame = Regex("kfun:([^#\\s]+)#([^(\\s]+)")
private val place = Regex("\\(([^():\\s]+\\.kt):(\\d+)")

/** The frames of the stack, innermost first, as Java's. */
val Throwable.stackTrace: Array<StackTraceElement>
    get() = stackTraceToString().lineSequence().mapNotNull { line ->
        val m = frame.find(line) ?: return@mapNotNull null
        val at = place.find(line, m.range.last)
        StackTraceElement(m.groupValues[1], m.groupValues[2], at?.groupValues?.get(1), at?.groupValues?.get(2)?.toIntOrNull() ?: -1)
    }.toList().toTypedArray()

/** `error.printStackTrace(PrintWriter(w))`: the trace written to the writer. */
fun Throwable.printStackTrace(out: java.io.PrintWriter) {
    out.println(stackTraceToString().trimEnd())
    out.flush()
}

// ---- java.lang.Character ----

/**
 * java.lang.Character: the engine's port (same answers on every platform) plus what the app adds: isLetter and the scripts.
 * Declared whole here because `Character.UnicodeScript` is a nested type, which an extension cannot add to the engine's.
 */
object Character {
    const val NON_SPACING_MARK: Byte = libri.engine.port.Character.NON_SPACING_MARK
    const val ENCLOSING_MARK: Byte = libri.engine.port.Character.ENCLOSING_MARK
    const val COMBINING_SPACING_MARK: Byte = libri.engine.port.Character.COMBINING_SPACING_MARK
    const val FORMAT: Byte = libri.engine.port.Character.FORMAT

    fun getType(c: Char): Int = libri.engine.port.Character.getType(c)
    fun getType(cp: Int): Int = libri.engine.port.Character.getType(cp)
    fun isLetter(c: Char): Boolean = isLetter(c.code)
    fun isLetter(cp: Int): Boolean = libri.engine.port.Character.getType(cp) in 1..5
    fun isDigit(c: Char): Boolean = libri.engine.port.Character.getType(c.code) == 9
    fun isLetterOrDigit(c: Char): Boolean = libri.engine.port.Character.isLetterOrDigit(c)
    fun isLetterOrDigit(cp: Int): Boolean = libri.engine.port.Character.isLetterOrDigit(cp)
    fun isLowerCase(c: Char): Boolean = libri.engine.port.Character.isLowerCase(c)
    fun isLowerCase(cp: Int): Boolean = libri.engine.port.Character.isLowerCase(cp)
    fun isUpperCase(c: Char): Boolean = libri.engine.port.Character.getType(c.code) == 1
    fun toLowerCase(c: Char): Char = libri.engine.port.Character.toLowerCase(c)
    fun isWhitespace(c: Char): Boolean = libri.engine.port.Character.isWhitespace(c)
    fun digit(c: Char, radix: Int): Int = libri.engine.port.Character.digit(c, radix)
    fun isHighSurrogate(c: Char): Boolean = c.isHighSurrogate()
    fun isLowSurrogate(c: Char): Boolean = c.isLowSurrogate()
    fun isSurrogate(c: Char): Boolean = c.isSurrogate()
    fun isValidCodePoint(cp: Int): Boolean = libri.engine.port.Character.isValidCodePoint(cp)
    fun charCount(cp: Int): Int = libri.engine.port.Character.charCount(cp)
    fun toCodePoint(high: Char, low: Char): Int = libri.engine.port.Character.toCodePoint(high, low)
    fun toChars(cp: Int): CharArray = libri.engine.port.Character.toChars(cp)
    fun codePointAt(a: CharArray, index: Int): Int = libri.engine.port.Character.codePointAt(a, index)
    fun codePointAt(s: CharSequence, index: Int): Int = libri.engine.port.Character.codePointAt(s, index)

    /** java.lang.Character.UnicodeScript for the scripts a right-to-left check and a font fallback tell apart; by Unicode block, everything else COMMON or UNKNOWN. */
    enum class UnicodeScript {
        COMMON, LATIN, GREEK, CYRILLIC, ARMENIAN, HEBREW, ARABIC, SYRIAC, THAANA, NKO, DEVANAGARI, BENGALI, TAMIL, THAI, HANGUL, HIRAGANA, KATAKANA, HAN, UNKNOWN;

        companion object {
            fun of(codePoint: Int): UnicodeScript {
                val c = codePoint
                return when {
                    c < 0 || c > 0x10FFFF -> throw IllegalArgumentException("Invalid code point $c")
                    c in 0x0041..0x005A || c in 0x0061..0x007A || c == 0x00AA || c == 0x00BA || c in 0x00C0..0x024F && c != 0x00D7 && c != 0x00F7 || c in 0x1E00..0x1EFF -> LATIN
                    c in 0x0370..0x03FF || c in 0x1F00..0x1FFF -> GREEK
                    c in 0x0400..0x052F || c in 0x1C80..0x1C8F || c in 0x2DE0..0x2DFF || c in 0xA640..0xA69F -> CYRILLIC
                    c in 0x0530..0x058F && c != 0x058A -> ARMENIAN
                    c in 0x0590..0x05FF || c in 0xFB1D..0xFB4F -> HEBREW
                    c in 0x0600..0x06FF && c != 0x060C && c != 0x061B && c != 0x061F && c != 0x0640 || c in 0x0750..0x077F || c in 0x08A0..0x08FF || c in 0xFB50..0xFDFF || c in 0xFE70..0xFEFF -> ARABIC
                    c in 0x0700..0x074F || c in 0x0860..0x086F -> SYRIAC
                    c in 0x0780..0x07BF -> THAANA
                    c in 0x07C0..0x07FF -> NKO
                    c in 0x0900..0x097F -> DEVANAGARI
                    c in 0x0980..0x09FF -> BENGALI
                    c in 0x0B80..0x0BFF -> TAMIL
                    c in 0x0E00..0x0E7F -> THAI
                    c in 0x1100..0x11FF || c in 0x3130..0x318F || c in 0xAC00..0xD7AF -> HANGUL
                    c in 0x3040..0x309F -> HIRAGANA
                    c in 0x30A0..0x30FF -> KATAKANA
                    c in 0x4E00..0x9FFF || c in 0x3400..0x4DBF || c in 0x20000..0x2A6DF || c in 0xF900..0xFAFF -> HAN
                    libri.engine.port.Character.getType(c) == 0 -> UNKNOWN
                    else -> COMMON
                }
            }
        }
    }
}
