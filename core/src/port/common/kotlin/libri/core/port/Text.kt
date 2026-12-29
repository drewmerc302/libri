// iOS port: java.text, java.nio and java.io pieces :core calls, same names as the Java ones. Collation and BigDecimal
// delegate to the JVM's classes there and to Foundation / plain digit arithmetic on Apple.
package libri.core.port

import libri.engine.port.ByteArrayOutputStream as EngineByteArrayOutputStream
import libri.engine.port.Charset
import libri.engine.port.Charsets
import libri.engine.port.Closeable
import libri.engine.port.IOException
import libri.engine.port.encodeString

// ---- java.text.Collator ----

/** What a platform collator does; [Collator] is the Java-shaped face of it. */
internal interface CollatorCore {
    fun compare(a: String, b: String, strength: Int, decomposition: Int): Int
    /** A key that orders as `compare` does at this strength and decomposition. */
    fun key(s: String, strength: Int, decomposition: Int): Any
    fun compareKeys(a: Any, b: Any): Int
}

internal expect fun newCollatorCore(locale: Locale): CollatorCore

/** java.text.Collator: a locale's order of strings; at PRIMARY strength case and marks do not count. Not for sharing between threads. */
class Collator private constructor(private val core: CollatorCore) {
    var strength: Int = TERTIARY
    var decomposition: Int = NO_DECOMPOSITION

    fun compare(a: String, b: String): Int = core.compare(a, b, strength, decomposition)

    fun getCollationKey(s: String): CollationKey = CollationKey(core, core.key(s, strength, decomposition))

    companion object {
        const val PRIMARY = 0
        const val SECONDARY = 1
        const val TERTIARY = 2
        const val IDENTICAL = 3
        const val NO_DECOMPOSITION = 0
        const val CANONICAL_DECOMPOSITION = 1
        const val FULL_DECOMPOSITION = 2

        fun getInstance(): Collator = Collator(newCollatorCore(Locale.getDefault()))
        fun getInstance(locale: Locale): Collator = Collator(newCollatorCore(locale))
    }
}

/** java.text.CollationKey: strings made comparable by the collator that made the keys. */
class CollationKey internal constructor(private val core: CollatorCore, private val key: Any) : Comparable<CollationKey> {
    override fun compareTo(other: CollationKey): Int = core.compareKeys(key, other.key)
}

// ---- java.nio ----
// On the JVM these are the JDK's own classes (see port/jvm), so the Android app hands core its channels, buffers and
// streams as they are. Java makes buffers and names the byte orders with statics, which a class shared with Apple
// cannot declare: core reaches them through [ByteBuffers] and [ByteOrders] instead.

/**
 * BreakIterator.getWordInstance's segments of `text`, in order: each `start until end`, words and what lies between them
 * on the JVM, the words alone on Apple (where each segment's first char decides, as it does for a caller, the same
 * words are found).
 */
expect fun wordSegments(text: String, each: (start: Int, end: Int) -> Unit)

/** java.nio.ByteOrder. */
expect class ByteOrder

/** ByteOrder.BIG_ENDIAN and LITTLE_ENDIAN. */
expect object ByteOrders {
    val BIG_ENDIAN: ByteOrder
    val LITTLE_ENDIAN: ByteOrder
}

/** java.nio.ByteBuffer, the calls core makes: a read or write into it, and 16-bit samples through a view. */
expect abstract class ByteBuffer {
    fun hasRemaining(): Boolean
    fun remaining(): Int
    fun position(): Int
    open fun position(newPosition: Int): ByteBuffer
    /** The limit becomes the position, the position 0. */
    open fun flip(): ByteBuffer
    /** The whole backing array. */
    fun array(): ByteArray
    fun order(order: ByteOrder): ByteBuffer
    /** A view of the rest of the buffer as 16-bit samples, in the buffer's order; its position is its own. */
    abstract fun asShortBuffer(): ShortBuffer
    /** The next four bytes, in the buffer's order. */
    abstract fun getInt(): Int
    abstract fun getFloat(): Float
}

/** ByteBuffer.allocate and ByteBuffer.wrap. */
expect object ByteBuffers {
    fun allocate(capacity: Int): ByteBuffer
    /** The bytes from `offset` for `length`: position `offset`, limit `offset + length`. */
    fun wrap(bytes: ByteArray, offset: Int, length: Int): ByteBuffer
    fun wrap(bytes: ByteArray): ByteBuffer
}

/** java.nio.ShortBuffer, as a view of a [ByteBuffer]. */
expect abstract class ShortBuffer {
    fun put(x: ShortArray): ShortBuffer
    open fun get(into: ShortArray): ShortBuffer
}

/** java.nio.channels.FileChannel, the calls core makes. A book's file reached by a position in it, never moved by a read. */
expect abstract class FileChannel : Closeable {
    /** Bytes read into the buffer from the channel's own position, which moves on; -1 at the end. */
    abstract fun read(dst: ByteBuffer): Int
    /** Bytes read into the buffer from `position`; -1 at the end. */
    abstract fun read(dst: ByteBuffer, position: Long): Int
    /** Bytes of the buffer written at `position`. */
    abstract fun write(src: ByteBuffer, position: Long): Int
    abstract fun size(): Long
    /** Closes the channel once: [implCloseChannel] on the first call, nothing after. */
    final override fun close()
    protected abstract fun implCloseChannel()
}

/** Strict decoding: malformed input throws kotlin.text.CharacterCodingException, as java.nio.charset's REPORT does. */
class CharsetDecoder internal constructor(private val charset: Charset) {
    /** The buffer's unread bytes as text; its position moves to the limit. */
    fun decode(buffer: ByteBuffer): CharSequence {
        val from = buffer.position()
        val bytes = buffer.array().copyOfRange(from, from + buffer.remaining())
        buffer.position(from + bytes.size)
        return if (charset == Charsets.UTF_8) bytes.decodeToString(throwOnInvalidSequence = true) else libri.engine.port.String(bytes, charset)
    }
}

fun Charset.newDecoder(): CharsetDecoder = CharsetDecoder(this)

// ---- java.io ----

/** java.io.OutputStream; the JDK's own on the JVM. */
expect abstract class OutputStream() : Closeable {
    abstract fun write(b: Int)
    open fun write(bytes: ByteArray)
    open fun write(bytes: ByteArray, offset: Int, length: Int)
    open fun flush()
    override fun close()
}

/** An engine ByteArrayOutputStream as the sink of an export. */
fun EngineByteArrayOutputStream.asOutputStream(): OutputStream = object : OutputStream() {
    override fun write(b: Int) = this@asOutputStream.write(byteArrayOf(b.toByte()), 0, 1)
    override fun write(bytes: ByteArray, offset: Int, length: Int) = this@asOutputStream.write(bytes, offset, length)
}

/** Text written to a stream in a charset; whole characters at a time, so a pair of surrogates is never cut. */
class BufferedWriter internal constructor(private val out: OutputStream, private val charset: Charset) {
    private val pending = StringBuilder()

    fun write(text: String) {
        pending.append(text)
        if (pending.length >= 8192) drain(false)
    }

    fun flush() {
        drain(true)
        out.flush()
    }

    private fun drain(all: Boolean) {
        var n = pending.length
        if (!all && n > 0 && pending[n - 1].isHighSurrogate()) n--
        if (n == 0) return
        val bytes = encodeString(pending.substring(0, n), charset)
        out.write(bytes, 0, bytes.size)
        pending.deleteRange(0, n)
    }
}

fun OutputStream.bufferedWriter(charset: Charset): BufferedWriter = BufferedWriter(this, charset)

class InterruptedIOException(message: String? = null) : IOException(message)

// ---- java.math ----

enum class RoundingMode { HALF_UP }

/**
 * java.math.BigDecimal, what the number formatting uses: an exact decimal of a double or a decimal text, rounded half
 * up to a number of places and printed in plain digits.
 */
expect class BigDecimal {
    constructor(value: Double)
    constructor(value: String)
    fun setScale(digits: Int, mode: RoundingMode): BigDecimal
    fun movePointLeft(n: Int): BigDecimal
    fun stripTrailingZeros(): BigDecimal
    fun toPlainString(): String

    companion object {
        fun valueOf(value: Long): BigDecimal
    }
}

// ---- java.util.TreeMap ----

/** A map in the keys' natural order; the calls core makes on it come from MutableMap. */
expect class TreeMap<K, V>() : MutableMap<K, V>

// ---- java.util.concurrent.ConcurrentHashMap.newKeySet ----

/** A set any thread may add to and ask. */
class ConcurrentSet<E> : AbstractMutableSet<E>() {
    private val map = libri.engine.port.ConcurrentHashMap<E, Boolean>()
    override val size: Int get() = map.size
    override fun contains(element: E): Boolean = map.containsKey(element)
    override fun add(element: E): Boolean = map.putIfAbsent(element, true) == null
    override fun remove(element: E): Boolean = map.remove(element) != null
    override fun iterator(): MutableIterator<E> = map.keys.iterator()
}
