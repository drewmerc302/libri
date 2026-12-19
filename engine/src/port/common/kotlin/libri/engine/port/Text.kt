// iOS port: text, bytes and concurrency pieces of java.* the engine calls, in common Kotlin or behind expect.
package libri.engine.port

import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.incrementAndFetch
import kotlin.io.encoding.ExperimentalEncodingApi

// ---- Charsets ----

expect abstract class Charset {
    fun name(): String
}

/** Charset.forName: throws IllegalArgumentException for a name the platform does not know. */
expect fun charsetForName(name: String): Charset

expect fun decodeBytes(bytes: ByteArray, offset: Int, length: Int, charset: Charset): String
expect fun encodeString(s: String, charset: Charset): ByteArray

object Charsets {
    val UTF_8: Charset = charsetForName("UTF-8")
    val ISO_8859_1: Charset = charsetForName("ISO-8859-1")
    val US_ASCII: Charset = charsetForName("US-ASCII")
    val UTF_16LE: Charset = charsetForName("UTF-16LE")
    val UTF_16BE: Charset = charsetForName("UTF-16BE")
}

fun String(bytes: ByteArray, charset: Charset): String = decodeBytes(bytes, 0, bytes.size, charset)
fun String(bytes: ByteArray, offset: Int, length: Int, charset: Charset): String = decodeBytes(bytes, offset, length, charset)
fun String.toByteArray(charset: Charset): ByteArray = encodeString(this, charset)
fun String.toByteArray(): ByteArray = encodeToByteArray()

// ---- Unicode the platform knows ----

object Normalizer {
    enum class Form { NFD, NFC, NFKD, NFKC }
    fun normalize(src: CharSequence, form: Form): String = normalizeText(src.toString(), form)
}

expect fun normalizeText(s: String, form: Normalizer.Form): String

/** The platform's line breaker (UAX #14): each index a line may start at, rising, after 0 and before `length`. */
expect class LineBreaker() {
    fun breaks(text: CharArray, length: Int, found: (Int) -> Unit)
}

/** The bidi level of each char of a paragraph (java.text.Bidi.getLevelAt). */
expect class BidiLevels(text: CharArray, length: Int, rtl: Boolean) {
    fun levelAt(i: Int): Int
}

// ---- Bytes ----

class CRC32 {
    private var crc = 0.inv()
    fun update(b: ByteArray) = update(b, 0, b.size)
    fun update(b: ByteArray, off: Int, len: Int) {
        var c = crc
        for (i in off until off + len) c = TABLE[(c xor b[i].toInt()) and 0xFF] xor (c ushr 8)
        crc = c
    }
    val value: Long get() = crc.inv().toLong() and 0xFFFFFFFFL

    private companion object {
        val TABLE = IntArray(256) { n ->
            var c = n
            repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor 0xEDB88320.toInt() else c ushr 1 }
            c
        }
    }
}

/** MessageDigest.getInstance("SHA-1"): the only digest the engine asks for. */
class MessageDigest private constructor() {
    fun digest(input: ByteArray): ByteArray = sha1(input)

    companion object {
        fun getInstance(name: String): MessageDigest {
            require(name.equals("SHA-1", ignoreCase = true) || name.equals("SHA1", ignoreCase = true)) { "$name MessageDigest not available" }
            return MessageDigest()
        }
    }
}

private fun sha1(msg: ByteArray): ByteArray {
    val ml = msg.size.toLong() * 8
    val padded = ByteArray(((msg.size + 9 + 63) / 64) * 64)
    msg.copyInto(padded)
    padded[msg.size] = 0x80.toByte()
    for (i in 0 until 8) padded[padded.size - 1 - i] = (ml ushr (8 * i)).toByte()
    var h0 = 0x67452301; var h1 = 0xEFCDAB89.toInt(); var h2 = 0x98BADCFE.toInt(); var h3 = 0x10325476; var h4 = 0xC3D2E1F0.toInt()
    val w = IntArray(80)
    for (chunk in padded.indices step 64) {
        for (i in 0 until 16) {
            val j = chunk + i * 4
            w[i] = (padded[j].toInt() and 0xFF shl 24) or (padded[j + 1].toInt() and 0xFF shl 16) or (padded[j + 2].toInt() and 0xFF shl 8) or (padded[j + 3].toInt() and 0xFF)
        }
        for (i in 16 until 80) w[i] = (w[i - 3] xor w[i - 8] xor w[i - 14] xor w[i - 16]).rotateLeft(1)
        var a = h0; var b = h1; var c = h2; var d = h3; var e = h4
        for (i in 0 until 80) {
            val (f, k) = when {
                i < 20 -> ((b and c) or (b.inv() and d)) to 0x5A827999
                i < 40 -> (b xor c xor d) to 0x6ED9EBA1
                i < 60 -> ((b and c) or (b and d) or (c and d)) to 0x8F1BBCDC.toInt()
                else -> (b xor c xor d) to 0xCA62C1D6.toInt()
            }
            val t = a.rotateLeft(5) + f + e + k + w[i]
            e = d; d = c; c = b.rotateLeft(30); b = a; a = t
        }
        h0 += a; h1 += b; h2 += c; h3 += d; h4 += e
    }
    val out = ByteArray(20)
    for ((n, h) in intArrayOf(h0, h1, h2, h3, h4).withIndex()) for (i in 0 until 4) out[n * 4 + i] = (h ushr (24 - 8 * i)).toByte()
    return out
}

/** java.util.Base64.getMimeDecoder(): skips what is not in the alphabet; padding optional. */
object Base64 {
    object MimeDecoder {
        @OptIn(ExperimentalEncodingApi::class)
        private val codec = kotlin.io.encoding.Base64.Mime.withPadding(kotlin.io.encoding.Base64.PaddingOption.PRESENT_OPTIONAL)
        @OptIn(ExperimentalEncodingApi::class)
        fun decode(src: ByteArray): ByteArray = codec.decode(src)
    }
    fun getMimeDecoder(): MimeDecoder = MimeDecoder
}

/** java.nio.ByteBuffer, big-endian, the calls the page index makes. */
class ByteBuffer private constructor(private val bytes: ByteArray, private var pos: Int, private val limit: Int) {
    fun putInt(v: Int): ByteBuffer {
        if (limit - pos < 4) throw IndexOutOfBoundsException("BufferOverflow")
        bytes[pos] = (v ushr 24).toByte(); bytes[pos + 1] = (v ushr 16).toByte(); bytes[pos + 2] = (v ushr 8).toByte(); bytes[pos + 3] = v.toByte()
        pos += 4
        return this
    }
    fun getInt(): Int {
        if (limit - pos < 4) throw IndexOutOfBoundsException("BufferUnderflow")
        val v = (bytes[pos].toInt() and 0xFF shl 24) or (bytes[pos + 1].toInt() and 0xFF shl 16) or (bytes[pos + 2].toInt() and 0xFF shl 8) or (bytes[pos + 3].toInt() and 0xFF)
        pos += 4
        return v
    }
    fun remaining(): Int = limit - pos
    fun array(): ByteArray = bytes

    companion object {
        fun allocate(size: Int): ByteBuffer = ByteBuffer(ByteArray(size), 0, size)
        fun wrap(b: ByteArray): ByteBuffer = ByteBuffer(b, 0, b.size)
    }
}

class ByteArrayOutputStream(size: Int = 32) {
    private var buf = ByteArray(maxOf(size, 1))
    private var count = 0
    private fun room(n: Int) { if (count + n > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, count + n)) }
    fun write(b: Int) { room(1); buf[count++] = b.toByte() }
    fun write(b: ByteArray) = write(b, 0, b.size)
    fun write(b: ByteArray, off: Int, len: Int) { room(len); b.copyInto(buf, count, off, off + len); count += len }
    fun toByteArray(): ByteArray = buf.copyOf(count)
    fun size(): Int = count
    fun reset() { count = 0 }
}

// ---- Concurrency ----

@OptIn(ExperimentalAtomicApi::class)
class AtomicInteger(initial: Int = 0) {
    private val v = AtomicInt(initial)
    fun get(): Int = v.load()
    fun set(value: Int) = v.store(value)
    fun incrementAndGet(): Int = v.incrementAndFetch()
}

/** java.util.IdentityHashMap: keys match by reference, not by equals. */
expect class IdentityHashMap<K, V>() : MutableMap<K, V>

/** The calls the engine makes on java.util.concurrent.ConcurrentHashMap. */
expect class ConcurrentHashMap<K, V>() : MutableMap<K, V> {
    fun putIfAbsent(key: K, value: V): V?
}

// ---- zlib ----

expect class DataFormatException : Exception

expect class Inflater {
    constructor()
    constructor(nowrap: Boolean)
    fun setInput(input: ByteArray)
    fun setInput(input: ByteArray, off: Int, len: Int)
    fun inflate(output: ByteArray, off: Int, len: Int): Int
    fun finished(): Boolean
    fun needsInput(): Boolean
    fun needsDictionary(): Boolean
    fun reset()
    fun end()
}
