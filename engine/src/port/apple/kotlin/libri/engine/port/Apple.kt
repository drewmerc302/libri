// iOS port: the Apple side of the port (iOS and macOS), on Foundation, CoreFoundation and the system zlib.
@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package libri.engine.port

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.free
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlin.native.identityHashCode
import libri.engine.port.linebreak.LineBreakRules
import libri.engine.port.unicode.UnicodeData
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringConvertEncodingToNSStringEncoding
import platform.CoreFoundation.CFStringConvertIANACharSetNameToEncoding
import platform.CoreFoundation.CFStringCreateWithCString
import platform.CoreFoundation.kCFStringEncodingInvalidId
import platform.CoreFoundation.kCFStringEncodingUTF8
import platform.Foundation.NSASCIIStringEncoding
import platform.Foundation.NSData
import platform.Foundation.NSISOLatin1StringEncoding
import platform.Foundation.NSLock
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSRecursiveLock
import platform.Foundation.NSString
import platform.Foundation.NSStringEncoding
import platform.Foundation.NSUTF16BigEndianStringEncoding
import platform.Foundation.NSUTF16LittleEndianStringEncoding
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import platform.Foundation.decomposedStringWithCanonicalMapping
import platform.Foundation.decomposedStringWithCompatibilityMapping
import platform.Foundation.precomposedStringWithCanonicalMapping
import platform.Foundation.precomposedStringWithCompatibilityMapping
import platform.posix.memcpy
import platform.posix.memset
import platform.zlib.Z_BUF_ERROR
import platform.zlib.Z_NEED_DICT
import platform.zlib.Z_NO_FLUSH
import platform.zlib.Z_OK
import platform.zlib.Z_STREAM_END
import platform.zlib.inflateEnd
import platform.zlib.inflateInit2_
import platform.zlib.inflateReset
import platform.zlib.z_stream
import platform.zlib.zlibVersion

// ---- Code points above the BMP ----

// ---- Character classification: Java's, from the generated tables (libri.engine.port.unicode) ----

actual fun codePointType(cp: Int): Int = UnicodeData.type(cp)
actual fun codePointIsLetterOrDigit(cp: Int): Boolean = UnicodeData.isLetterOrDigit(cp)
actual fun codePointIsLowerCase(cp: Int): Boolean = UnicodeData.isLowerCase(cp)
actual fun codePointDigit(cp: Int, radix: Int): Int = UnicodeData.digit(cp, radix)
actual fun codePointToLowerCase(cp: Int): Int = UnicodeData.toLowerCase(cp)

// ---- java.lang ----

actual open class IOException : Exception {
    actual constructor() : super()
    actual constructor(message: String?) : super(message)
    actual constructor(message: String?, cause: Throwable?) : super(message, cause)
}

actual interface Closeable : AutoCloseable {
    actual override fun close()
}

actual fun interface Runnable {
    actual fun run()
}

actual open class StackOverflowError : Error()

actual fun availableProcessors(): Int = NSProcessInfo.processInfo.activeProcessorCount.toInt()

/** A real monitor per object (Monitors.kt): reentrant, and only threads using the same object exclude each other. */
actual inline fun <R> withLock(lock: Any, block: () -> R): R {
    val m = monitorOf(lock)
    m.enter()
    try { return block() } finally { m.exit() }
}

@kotlin.native.concurrent.ThreadLocal
private object Slots { val map = HashMap<Any, Any?>() }

actual fun <T> perThread(initial: () -> T): PerThread<T> = object : PerThread<T> {
    @Suppress("UNCHECKED_CAST")
    override fun get(): T {
        val m = Slots.map
        if (!m.containsKey(this)) m[this] = initial()
        return m[this] as T
    }
    override fun set(value: T) { Slots.map[this] = value }
}

// ---- Charsets ----

actual abstract class Charset(private val canonical: String, internal val encoding: NSStringEncoding) {
    actual fun name(): String = canonical
    override fun equals(other: Any?): Boolean = other is Charset && other.canonical == canonical
    override fun hashCode(): Int = canonical.hashCode()
    override fun toString(): String = canonical
}

private class AppleCharset(canonical: String, encoding: NSStringEncoding) : Charset(canonical, encoding)

actual fun charsetForName(name: String): Charset {
    when (name.trim().uppercase().replace('_', '-')) {
        "UTF-8", "UTF8" -> return AppleCharset("UTF-8", NSUTF8StringEncoding)
        "ISO-8859-1", "ISO8859-1", "LATIN1", "ISO-LATIN-1", "L1", "8859-1", "CP819", "IBM819" -> return AppleCharset("ISO-8859-1", NSISOLatin1StringEncoding)
        "US-ASCII", "ASCII", "US", "ISO646-US" -> return AppleCharset("US-ASCII", NSASCIIStringEncoding)
        "UTF-16LE", "UTF16LE" -> return AppleCharset("UTF-16LE", NSUTF16LittleEndianStringEncoding)
        "UTF-16BE", "UTF16BE" -> return AppleCharset("UTF-16BE", NSUTF16BigEndianStringEncoding)
    }
    val ref = CFStringCreateWithCString(null, name.trim(), kCFStringEncodingUTF8) ?: throw IllegalArgumentException(name)
    val cf = try { CFStringConvertIANACharSetNameToEncoding(ref) } finally { CFRelease(ref) }
    if (cf == kCFStringEncodingInvalidId) throw IllegalArgumentException("Unsupported charset: $name")
    return AppleCharset(name.trim().lowercase(), CFStringConvertEncodingToNSStringEncoding(cf))
}

actual fun decodeBytes(bytes: ByteArray, offset: Int, length: Int, charset: Charset): String {
    if (length == 0) return ""
    return when (charset.encoding) {
        NSUTF8StringEncoding -> bytes.decodeToString(offset, offset + length)
        NSISOLatin1StringEncoding -> CharArray(length) { (bytes[offset + it].toInt() and 0xFF).toChar() }.concatToString()
        NSASCIIStringEncoding -> CharArray(length) { val b = bytes[offset + it].toInt(); if (b >= 0) b.toChar() else '\uFFFD' }.concatToString()
        NSUTF16LittleEndianStringEncoding, NSUTF16BigEndianStringEncoding -> {
            val le = charset.encoding == NSUTF16LittleEndianStringEncoding
            val n = length / 2
            val out = CharArray(n + (length and 1)) { i ->
                if (i == n) '\uFFFD' else {
                    val a = bytes[offset + 2 * i].toInt() and 0xFF
                    val b = bytes[offset + 2 * i + 1].toInt() and 0xFF
                    (if (le) (b shl 8) or a else (a shl 8) or b).toChar()
                }
            }
            out.concatToString()
        }
        else -> decodeLossy(bytes, offset, length, charset.encoding)
    }
}

private fun decodeStrict(bytes: ByteArray, offset: Int, length: Int, encoding: NSStringEncoding): String? =
    bytes.usePinned { NSString.create(bytes = it.addressOf(offset), length = length.convert(), encoding = encoding) }?.toString()

/**
 * Like Java's decoder with REPLACE: what cannot be read becomes U+FFFD and the rest is kept (Foundation refuses the whole
 * text over one bad byte). A failed range is halved until the bad bytes stand alone; a halving may cut a multibyte
 * character next to a bad byte, which then also reads as U+FFFD, so near errors the count of U+FFFD can differ from Java's.
 */
private fun decodeLossy(bytes: ByteArray, offset: Int, length: Int, encoding: NSStringEncoding): String {
    decodeStrict(bytes, offset, length, encoding)?.let { return it }
    if (length == 1) return "\uFFFD"
    val half = length / 2
    return decodeLossy(bytes, offset, half, encoding) + decodeLossy(bytes, offset + half, length - half, encoding)
}

@Suppress("CAST_NEVER_SUCCEEDS")
actual fun encodeString(s: String, charset: Charset): ByteArray = when (charset.encoding) {
    NSUTF8StringEncoding -> s.encodeToByteArray()
    NSISOLatin1StringEncoding -> ByteArray(s.length) { val c = s[it].code; (if (c <= 0xFF) c else '?'.code).toByte() }
    NSASCIIStringEncoding -> ByteArray(s.length) { val c = s[it].code; (if (c <= 0x7F) c else '?'.code).toByte() }
    else -> {
        val data: NSData? = (s as NSString).dataUsingEncoding(charset.encoding, allowLossyConversion = true)
        if (data == null) ByteArray(0) else ByteArray(data.length.toInt()).also { out ->
            if (out.isNotEmpty()) out.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) }
        }
    }
}

// ---- Unicode ----

@Suppress("CAST_NEVER_SUCCEEDS")
actual fun normalizeText(s: String, form: Normalizer.Form): String {
    val ns = s as NSString
    return when (form) {
        Normalizer.Form.NFC -> ns.precomposedStringWithCanonicalMapping
        Normalizer.Form.NFD -> ns.decomposedStringWithCanonicalMapping
        Normalizer.Form.NFKC -> ns.precomposedStringWithCompatibilityMapping
        Normalizer.Form.NFKD -> ns.decomposedStringWithCompatibilityMapping
    }
}

/** ICU's line breaking (UAX #14 with ICU's tailoring), in pure Kotlin from generated tables: what Android's BreakIterator does. */
actual class LineBreaker actual constructor() {
    actual fun breaks(text: CharArray, length: Int, found: (Int) -> Unit) = SaBreaks.breaks(text, length, found)
}

/** The Unicode bidi algorithm in pure Kotlin (UnicodeBidi); Apple has no public API for levels. Same levels as java.text.Bidi. */
actual class BidiLevels actual constructor(text: CharArray, private val length: Int, rtl: Boolean) {
    private val para = if (rtl) 1 else 0
    private val levels = libri.engine.port.bidi.UnicodeBidi.levels(text, length, para)
    actual fun levelAt(i: Int): Int = if (i < 0 || i >= length) para else levels[i].toInt()
}

/** A key that matches only itself. */
@OptIn(kotlin.experimental.ExperimentalNativeApi::class)
private class Ref<K>(val key: K) {
    override fun equals(other: Any?): Boolean = other is Ref<*> && other.key === key
    override fun hashCode(): Int = key.identityHashCode()
}

actual class IdentityHashMap<K, V> actual constructor() : AbstractMutableMap<K, V>() {
    private val map = HashMap<Ref<K>, V>()
    // Note: a copy; the engine only gets, puts and clears.
    override val entries: MutableSet<MutableMap.MutableEntry<K, V>>
        get() = map.entries.mapTo(LinkedHashSet()) { e ->
            object : MutableMap.MutableEntry<K, V> {
                override val key: K get() = e.key.key
                override val value: V get() = e.value
                override fun setValue(newValue: V): V = e.setValue(newValue)
            }
        }
    override val size: Int get() = map.size
    override fun containsKey(key: K): Boolean = map.containsKey(Ref(key))
    override fun get(key: K): V? = map[Ref(key)]
    override fun put(key: K, value: V): V? = map.put(Ref(key), value)
    override fun remove(key: K): V? = map.remove(Ref(key))
    override fun clear() = map.clear()
}

// ---- Concurrency ----

actual class ConcurrentHashMap<K, V> actual constructor() : AbstractMutableMap<K, V>() {
    private val lock = NSRecursiveLock()
    private val map = HashMap<K, V>()
    private inline fun <R> locked(f: () -> R): R { lock.lock(); try { return f() } finally { lock.unlock() } }
    // Note: iteration is over the live map, unlocked; the engine only iterates its own maps on one thread.
    override val entries: MutableSet<MutableMap.MutableEntry<K, V>> get() = map.entries
    override val size: Int get() = locked { map.size }
    override fun containsKey(key: K): Boolean = locked { map.containsKey(key) }
    override fun get(key: K): V? = locked { map[key] }
    override fun put(key: K, value: V): V? = locked { map.put(key, value) }
    override fun remove(key: K): V? = locked { map.remove(key) }
    override fun clear() = locked { map.clear() }
    actual fun putIfAbsent(key: K, value: V): V? = locked { map[key] ?: run { map[key] = value; null } }
}

actual open class QuietRuntimeException actual constructor(message: String?) : RuntimeException(message)
actual open class QuietException actual constructor(message: String?) : Exception(message)

actual fun <K, V> lruMap(capacity: Int): MutableMap<K, V> = AccessOrderMap()

// ---- zlib ----

actual class DataFormatException(message: String? = null) : Exception(message)

actual class Inflater actual constructor(nowrap: Boolean) {
    actual constructor() : this(false)

    private val strm = nativeHeap.alloc<z_stream>()
    private var input: ByteArray? = null
    private var inOff = 0
    private var inLeft = 0
    private var done = false
    private var dictionary = false
    private var ended = false

    init {
        memset(strm.ptr, 0, sizeOf<z_stream>().convert())
        val r = inflateInit2_(strm.ptr, if (nowrap) -15 else 15, zlibVersion()?.toKString(), sizeOf<z_stream>().toInt())
        check(r == Z_OK) { "inflateInit2 failed: $r" }
    }

    actual fun setInput(input: ByteArray) = setInput(input, 0, input.size)

    actual fun setInput(input: ByteArray, off: Int, len: Int) {
        this.input = input; inOff = off; inLeft = len
    }

    actual fun inflate(output: ByteArray, off: Int, len: Int): Int {
        val src = input
        // No early return when the input is used up: zlib can still hold output (a decoded literal, the rest of a match)
        // that only a call with no input lets out, as java.util.zip.Inflater always calls into zlib.
        if (len == 0 || done || src == null) return 0
        return src.usePinned { inPin ->
            output.usePinned { outPin ->
                strm.next_in = if (inLeft > 0) inPin.addressOf(inOff).reinterpret() else null
                strm.avail_in = inLeft.convert()
                strm.next_out = outPin.addressOf(off).reinterpret()
                strm.avail_out = len.convert()
                val r = platform.zlib.inflate(strm.ptr, Z_NO_FLUSH)
                val used = inLeft - strm.avail_in.toInt()
                inOff += used
                inLeft -= used
                strm.next_in = null
                strm.next_out = null
                when (r) {
                    Z_STREAM_END -> done = true
                    Z_NEED_DICT -> dictionary = true
                    Z_OK, Z_BUF_ERROR -> {}
                    else -> throw DataFormatException(strm.msg?.toKString() ?: "inflate error $r")
                }
                len - strm.avail_out.toInt()
            }
        }
    }

    actual fun finished(): Boolean = done
    actual fun needsInput(): Boolean = inLeft <= 0
    actual fun needsDictionary(): Boolean = dictionary

    actual fun reset() {
        inflateReset(strm.ptr)
        input = null; inOff = 0; inLeft = 0; done = false; dictionary = false
    }

    actual fun end() {
        if (ended) return
        ended = true
        inflateEnd(strm.ptr)
        nativeHeap.free(strm)
    }
}
