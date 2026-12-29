package java.io

// java.io on the ports :engine and :core already stand in with, plus the stream classes droid's own signatures name
// (AssetManager.open, BitmapFactory.decodeStream, Bitmap.compress) and the app uses (FileOutputStream, StringWriter...).
// See docs/ios/droid-jvm.md.

/** The engine's IOException: the one core and the engine throw, so a `catch (e: IOException)` in the app catches theirs. */
typealias IOException = libri.engine.port.IOException

/** The engine's Closeable (an AutoCloseable, so `use {}` works). */
typealias Closeable = libri.engine.port.Closeable

open class FileNotFoundException(message: String? = null) : IOException(message)

/** java.io.InputStream, as a subclass of core's (the JDK's own on the JVM), so what the app opens can be read by core. */
abstract class InputStream : libri.core.port.InputStream(), Closeable {

    open fun available(): Int = 0
    open fun skip(n: Long): Long {
        var s = 0L
        while (s < n && read() >= 0) s++
        return s
    }

    override fun close() {}

    /** Every byte left in the stream (Kotlin's `readBytes` on a JVM InputStream, `readAllBytes` since Java 9). */
    open fun readBytes(): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = read(buf, 0, buf.size)
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    open fun readAllBytes(): ByteArray = readBytes()
}

class ByteArrayInputStream(private val buf: ByteArray, private var pos: Int = 0, private val end: Int = buf.size) : InputStream() {
    override fun read(): Int = if (pos < end) buf[pos++].toInt() and 0xFF else -1
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (pos >= end) return -1
        val n = minOf(len, end - pos)
        buf.copyInto(b, off, pos, pos + n)
        pos += n
        return n
    }

    override fun available(): Int = end - pos
    override fun readBytes(): ByteArray = buf.copyOfRange(pos, end).also { pos = end }
}

/**
 * java.io.OutputStream, as a subclass of core's [libri.core.port.OutputStream] (which is the JDK's own on the JVM): a stream
 * the app makes can be handed to core's `exportLibraryTo`, and it adds the one-array write the app calls.
 */
abstract class OutputStream : libri.core.port.OutputStream(), Closeable {
    abstract override fun write(b: Int)
    override fun write(bytes: ByteArray, offset: Int, length: Int) {
        for (i in 0 until length) write(bytes[offset + i].toInt())
    }

    override fun flush() {}
    override fun close() {}
}

class ByteArrayOutputStream(initial: Int = 32) : OutputStream() {
    private var buf = ByteArray(maxOf(initial, 16))
    private var count = 0

    override fun write(b: Int) {
        ensure(1)
        buf[count++] = b.toByte()
    }

    override fun write(bytes: ByteArray, offset: Int, length: Int) {
        ensure(length)
        bytes.copyInto(buf, count, offset, offset + length)
        count += length
    }

    private fun ensure(more: Int) {
        if (count + more > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, count + more))
    }

    fun size(): Int = count
    fun reset() { count = 0 }
    fun toByteArray(): ByteArray = buf.copyOf(count)
    override fun toString(): String = buf.decodeToString(0, count)
}

abstract class Writer : Closeable {
    abstract fun write(text: String)
    open fun write(c: Int) = write(c.toChar().toString())
    open fun append(text: CharSequence?): Writer { write(text.toString()); return this }
    open fun flush() {}
    override fun close() {}
}

class StringWriter : Writer() {
    private val sb = StringBuilder()
    override fun write(text: String) { sb.append(text) }
    fun getBuffer(): StringBuilder = sb
    override fun toString(): String = sb.toString()
}

class PrintWriter(private val out: Writer) : Writer() {
    override fun write(text: String) = out.write(text)
    fun print(text: String?) = out.write(text.toString())
    fun print(x: Any?) = out.write(x.toString())
    fun println() = out.write("\n")
    fun println(text: String?) { out.write(text.toString()); out.write("\n") }
    fun println(x: Any?) { out.write(x.toString()); out.write("\n") }
    override fun flush() = out.flush()
    override fun close() = out.close()
}

// Core's own, on any of its streams.
typealias DataInputStream = libri.core.port.DataInputStream
typealias DataOutputStream = libri.core.port.DataOutputStream
typealias BufferedInputStream = libri.core.port.BufferedInputStream
typealias BufferedOutputStream = libri.core.port.BufferedOutputStream
typealias EOFException = libri.core.port.EOFException
typealias RandomAccessFile = libri.core.port.RandomAccessFile
