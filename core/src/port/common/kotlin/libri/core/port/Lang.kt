// iOS port: the java.lang / java.util pieces :core calls, in common Kotlin. Imported with `libri.core.port.*` (and the
// engine's `libri.engine.port.*`). Where the engine's port already has an object of the Java name (System, Math,
// Integer, Base64, AtomicInteger), the members core needs are extension functions on it, so there is no second
// `System` for the two star imports to disagree about.
package libri.core.port

import libri.engine.port.AtomicInteger
import libri.engine.port.Base64
import libri.engine.port.Integer
import libri.engine.port.Math
import libri.engine.port.System
import kotlin.math.pow

// ---- System ----

internal expect fun currentEpochMillis(): Long
internal expect fun writeError(line: String)

fun System.currentTimeMillis(): Long = currentEpochMillis()

/** System.err, the one call core makes on it. */
object ErrorStream {
    fun println(message: Any?) = writeError(message.toString())
}

val System.err: ErrorStream get() = ErrorStream

// ---- Math ----

fun Math.floor(x: Double): Double = kotlin.math.floor(x)
fun Math.min(a: Int, b: Int): Int = if (a <= b) a else b
fun Math.min(a: Float, b: Float): Float = kotlin.math.min(a, b)
fun Math.sin(x: Double): Double = kotlin.math.sin(x)
fun Math.cos(x: Double): Double = kotlin.math.cos(x)
fun Math.exp(x: Double): Double = kotlin.math.exp(x)
fun Math.sqrt(x: Double): Double = kotlin.math.sqrt(x)
fun Math.pow(a: Double, b: Double): Double = a.pow(b)

/** Round half to even, as java.lang.Math.rint. */
fun Math.rint(x: Double): Double = kotlin.math.round(x)
fun Math.floorDiv(a: Long, b: Long): Long = a.floorDiv(b)
fun Math.floorDiv(a: Int, b: Int): Int = a.floorDiv(b)
fun Math.floorMod(a: Long, b: Long): Long = a.mod(b)
fun Math.floorMod(a: Int, b: Int): Int = a.mod(b)

/** The unbiased exponent of a double, as java.lang.Math.getExponent. */
fun Math.getExponent(d: Double): Int = ((d.toRawBits() ushr 52) and 0x7FF).toInt() - 1023

// ---- Integer ----

fun Integer.reverse(i: Int): Int {
    var v = i
    var r = 0
    repeat(32) { r = (r shl 1) or (v and 1); v = v ushr 1 }
    return r
}

// ---- AtomicInteger, Base64 ----

fun AtomicInteger.getAndIncrement(): Int = incrementAndGet() - 1

/** java.util.Base64's basic encoder and decoder (the engine's port has only the MIME decoder). */
object BasicBase64Encoder {
    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    fun encodeToString(bytes: ByteArray): String = kotlin.io.encoding.Base64.Default.encode(bytes)
}

object BasicBase64Decoder {
    /** Throws IllegalArgumentException on anything but the base64 alphabet, as the JVM's does. */
    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    fun decode(text: String): ByteArray {
        for (c in text) if (!(c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '+' || c == '/' || c == '=')) {
            throw IllegalArgumentException("Illegal base64 character ${c.code.toString(16)}")
        }
        return kotlin.io.encoding.Base64.Default.decode(text)
    }
}

fun Base64.getEncoder(): BasicBase64Encoder = BasicBase64Encoder
fun Base64.getDecoder(): BasicBase64Decoder = BasicBase64Decoder

// ---- Class names ----

/** javaClass.simpleName, as the crash notes use it. */
val Any.javaClass: kotlin.reflect.KClass<out Any> get() = this::class

// ---- BigInteger ----

/** A whole number from digits, compared by value: all core does with java.math.BigInteger is `==` on two digit runs. */
class BigInteger internal constructor(private val digits: String) {
    override fun equals(other: Any?): Boolean = other is BigInteger && other.digits == digits
    override fun hashCode(): Int = digits.hashCode()
    override fun toString(): String = digits
}

fun Int.toBigInteger(): BigInteger = BigInteger(toString())

/** A code point appended, as the JVM's StringBuilder member (the engine's port has a file-private one). */
fun StringBuilder.appendCodePoint(codePoint: Int): StringBuilder = append(libri.engine.port.Character.toChars(codePoint).concatToString())

fun String.toBigInteger(): BigInteger {
    if (isEmpty() || any { it !in '0'..'9' }) throw NumberFormatException("Not a digit run: $this")
    return BigInteger(trimStart('0').ifEmpty { "0" })
}

// ---- Locale-sensitive strings ----

expect class Locale {
    fun getDisplayLanguage(inLocale: Locale): String

    companion object {
        val ROOT: Locale
        val ENGLISH: Locale
        fun forLanguageTag(tag: String): Locale
        fun getDefault(): Locale
    }
}

internal expect fun upperCaseIn(s: String, locale: Locale): String
internal expect fun lowerCaseIn(s: String, locale: Locale): String

fun String.uppercase(locale: Locale): String = upperCaseIn(this, locale)
fun String.lowercase(locale: Locale): String = lowerCaseIn(this, locale)

/** String.format(locale, "%.1f", x), the only format core uses: `%.Nf` of one number. */
internal expect fun formatFixed(locale: Locale, format: String, value: Double): String

fun String.Companion.format(locale: Locale, format: String, value: Double): String = formatFixed(locale, format, value)

// ---- URLDecoder ----

expect object URLDecoder {
    /** Percent escapes and '+' undone; IllegalArgumentException on a bad escape, as java.net.URLDecoder. */
    fun decode(s: String, enc: String): String
}
