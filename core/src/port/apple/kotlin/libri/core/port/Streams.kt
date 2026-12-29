// iOS port: core's streams and task on Apple: plain Kotlin, gzip by the system's zlib, core's own files from the app's bundle.
@file:OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)

package libri.core.port

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import libri.engine.port.Closeable
import libri.engine.port.IOException
import libri.engine.port.Runnable
import platform.Foundation.NSBundle
import platform.posix.memset
import platform.zlib.Z_BUF_ERROR
import platform.zlib.Z_DEFAULT_COMPRESSION
import platform.zlib.Z_DEFAULT_STRATEGY
import platform.zlib.Z_DEFLATED
import platform.zlib.Z_FINISH
import platform.zlib.Z_NO_FLUSH
import platform.zlib.Z_OK
import platform.zlib.Z_STREAM_END
import platform.zlib.deflate
import platform.zlib.deflateEnd
import platform.zlib.deflateInit2_
import platform.zlib.inflate
import platform.zlib.inflateEnd
import platform.zlib.inflateInit2_
import platform.zlib.z_stream
import platform.zlib.zlibVersion
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.createCleaner

actual abstract class InputStream actual constructor() : Closeable {
    actual abstract fun read(): Int
    actual open fun read(b: ByteArray): Int = read(b, 0, b.size)
    actual open fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        var n = 0
        while (n < len) {
            val c = read()
            if (c < 0) break
            b[off + n++] = c.toByte()
        }
        return if (n == 0) -1 else n
    }
    actual override fun close() {}
}

actual open class BufferedInputStream actual constructor(private val from: InputStream) : InputStream() {
    private val held = ByteArray(8192)
    private var at = 0
    private var end = 0

    private fun filled(): Boolean {
        if (at < end) return true
        at = 0
        end = maxOf(0, from.read(held, 0, held.size))
        return end > 0
    }

    actual override fun read(): Int = if (filled()) held[at++].toInt() and 0xFF else -1

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        // As much as was asked for goes straight through.
        if (at == end && len >= held.size) return from.read(b, off, len)
        if (!filled()) return -1
        val n = minOf(len, end - at)
        held.copyInto(b, off, at, at + n)
        at += n
        return n
    }

    override fun close() = from.close()
}

actual open class BufferedOutputStream actual constructor(private val to: OutputStream) : OutputStream() {
    private val held = ByteArray(8192)
    private var n = 0

    private fun drain() { if (n > 0) { to.write(held, 0, n); n = 0 } }

    actual override fun write(b: Int) {
        if (n == held.size) drain()
        held[n++] = b.toByte()
    }

    override fun write(bytes: ByteArray, offset: Int, length: Int) {
        if (length > held.size - n) drain()
        if (length >= held.size) { to.write(bytes, offset, length); return }
        bytes.copyInto(held, n, offset, offset + length)
        n += length
    }

    override fun flush() { drain(); to.flush() }
    override fun close() { try { flush() } finally { to.close() } }
}

actual open class DataInputStream actual constructor(private val from: InputStream) : InputStream() {
    private val eight = ByteArray(8)

    actual override fun read(): Int = from.read()
    actual final override fun read(b: ByteArray): Int = from.read(b, 0, b.size)
    actual final override fun read(b: ByteArray, off: Int, len: Int): Int = from.read(b, off, len)
    override fun close() = from.close()

    actual final fun readFully(b: ByteArray) = readFully(b, 0, b.size)
    actual final fun readFully(b: ByteArray, off: Int, len: Int) {
        if (off < 0 || len < 0 || len > b.size - off) throw IndexOutOfBoundsException()
        var n = 0
        while (n < len) {
            val got = from.read(b, off + n, len - n)
            if (got < 0) throw EOFException()
            n += got
        }
    }

    private fun number(bytes: Int): Long {
        readFully(eight, 0, bytes)
        var v = 0L
        for (i in 0 until bytes) v = (v shl 8) or (eight[i].toLong() and 0xFF)
        return v
    }

    actual final fun readUnsignedByte(): Int = from.read().also { if (it < 0) throw EOFException() }
    actual final fun readBoolean(): Boolean = readUnsignedByte() != 0
    actual final fun readInt(): Int = number(4).toInt()
    actual final fun readLong(): Long = number(8)
    actual final fun readFloat(): Float = Float.fromBits(readInt())
}

actual open class DataOutputStream actual constructor(private val to: OutputStream) : OutputStream() {
    private val eight = ByteArray(8)

    actual override fun write(b: Int) = to.write(b)
    override fun write(bytes: ByteArray, offset: Int, length: Int) = to.write(bytes, offset, length)
    override fun flush() = to.flush()
    override fun close() { try { flush() } finally { to.close() } }

    private fun number(v: Long, bytes: Int) {
        for (i in 0 until bytes) eight[i] = (v ushr (8 * (bytes - 1 - i))).toByte()
        to.write(eight, 0, bytes)
    }

    actual final fun writeBoolean(v: Boolean) = to.write(if (v) 1 else 0)
    actual final fun writeByte(v: Int) = to.write(v)
    actual final fun writeInt(v: Int) = number(v.toLong(), 4)
    actual final fun writeLong(v: Long) = number(v, 8)
    actual final fun writeFloat(v: Float) = writeInt(v.toBits())
}

actual open class EOFException actual constructor() : IOException()

// ---- gzip ----

/** 15 bits of window, and 16 for a gzip stream: zlib reads and writes its head and its sum. */
private const val GZIP = 15 + 16

private fun stream(): CPointer<z_stream> = nativeHeap.alloc<z_stream>().ptr.also { memset(it, 0, sizeOf<z_stream>().convert()) }

actual open class GZIPInputStream actual constructor(private val from: InputStream) : InputStream() {
    private val z = stream()
    // Let go of with the object: core leaves some of these open and closes the file under them.
    private val cleaner = createCleaner(z) { inflateEnd(it); nativeHeap.free(it.rawValue) }
    private val held = ByteArray(8192)
    private var at = 0
    private var end = 0
    private var done = false
    private val one = ByteArray(1)

    init { check(inflateInit2_(z, GZIP, zlibVersion()?.toKString(), sizeOf<z_stream>().toInt()) == Z_OK) { "inflateInit2 failed" } }

    actual override fun read(): Int = if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        while (!done) {
            if (at == end) {
                at = 0
                end = maxOf(0, from.read(held, 0, held.size))
                if (end == 0) throw EOFException()
            }
            val given = end - at
            val r = held.usePinned { input ->
                b.usePinned { output ->
                    z.pointed.next_in = input.addressOf(at).reinterpret()
                    z.pointed.avail_in = given.convert()
                    z.pointed.next_out = output.addressOf(off).reinterpret()
                    z.pointed.avail_out = len.convert()
                    inflate(z, Z_NO_FLUSH).also { z.pointed.next_in = null; z.pointed.next_out = null }
                }
            }
            at += given - z.pointed.avail_in.toInt()
            if (r == Z_STREAM_END) done = true
            else if (r != Z_OK && r != Z_BUF_ERROR) throw IOException(z.pointed.msg?.toKString() ?: "not a gzip stream")
            val n = len - z.pointed.avail_out.toInt()
            if (n > 0) return n
        }
        return -1
    }

    override fun close() = from.close()
}

actual open class GZIPOutputStream actual constructor(private val to: OutputStream) : OutputStream() {
    private val z = stream()
    private val cleaner = createCleaner(z) { deflateEnd(it); nativeHeap.free(it.rawValue) }
    private val held = ByteArray(8192)
    private var finished = false

    init {
        check(deflateInit2_(z, Z_DEFAULT_COMPRESSION, Z_DEFLATED, GZIP, 8, Z_DEFAULT_STRATEGY, zlibVersion()?.toKString(), sizeOf<z_stream>().toInt()) == Z_OK) { "deflateInit2 failed" }
    }

    actual override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

    override fun write(bytes: ByteArray, offset: Int, length: Int) {
        if (finished) throw IOException("write beyond end of stream")
        if (length > 0) bytes.usePinned { input ->
            z.pointed.next_in = input.addressOf(offset).reinterpret()
            z.pointed.avail_in = length.convert()
            while (z.pointed.avail_in > 0u) step(Z_NO_FLUSH)
            z.pointed.next_in = null
        }
    }

    /** One call into zlib, and what it gave handed on. */
    private fun step(how: Int): Int {
        val r = held.usePinned { output ->
            z.pointed.next_out = output.addressOf(0).reinterpret()
            z.pointed.avail_out = held.size.convert()
            deflate(z, how).also { z.pointed.next_out = null }
        }
        if (r != Z_OK && r != Z_STREAM_END && r != Z_BUF_ERROR) throw IOException("deflate error $r")
        val n = held.size - z.pointed.avail_out.toInt()
        if (n > 0) to.write(held, 0, n)
        return r
    }

    actual open fun finish() {
        if (finished) return
        while (step(Z_FINISH) != Z_STREAM_END) Unit
        finished = true
    }

    override fun flush() = to.flush()
    override fun close() { try { finish() } finally { to.close() } }
}

// ---- Tasks ----

actual fun interface Callable<V> {
    actual fun call(): V
}

actual open class ExecutionException(cause: Throwable) : Exception(cause.toString(), cause)

actual open class FutureTask<V> actual constructor(private val callable: Callable<V>) : Runnable {
    private val over = CountDownLatch(1)
    private var result: Result<V>? = null

    actual override fun run() {
        result = runCatching { callable.call() }
        over.countDown()
    }

    actual open fun get(): V {
        over.await()
        return result!!.getOrElse { throw ExecutionException(it) }
    }
}

// ---- Files that ship with core ----

/** Where [coreResource] looks for `/libri/core/...`: the app's bundle, which has that `core` folder at its top. Tests, which have no bundle, set their own. */
object CoreResources {
    var root: String = NSBundle.mainBundle.resourcePath ?: "."
}

actual fun coreResource(path: String): InputStream? {
    val file = File(CoreResources.root + path.removePrefix("/libri"))
    return if (file.isFile()) BytesIn(file.readBytes()) else null
}

private class BytesIn(private val bytes: ByteArray) : InputStream() {
    private var at = 0
    override fun read(): Int = if (at < bytes.size) bytes[at++].toInt() and 0xFF else -1
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (at >= bytes.size) return -1
        val n = minOf(len, bytes.size - at)
        bytes.copyInto(b, off, at, at + n)
        at += n
        return n
    }
}
