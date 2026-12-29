// iOS port: the java.io and java.util.zip streams, the task and the bundled files core's pairing uses, same names as
// Java's. On the JVM each is the JDK's own class (port/jvm); on Apple they are plain Kotlin, and gzip is the system's zlib.
package libri.core.port

import libri.engine.port.ByteArrayOutputStream as EngineByteArrayOutputStream
import libri.engine.port.Closeable
import libri.engine.port.IOException
import libri.engine.port.Runnable

/** java.io.InputStream; the JDK's own on the JVM. */
expect abstract class InputStream() : Closeable {
    abstract fun read(): Int
    open fun read(b: ByteArray): Int
    open fun read(b: ByteArray, off: Int, len: Int): Int
    override fun close()
}

expect open class BufferedInputStream(from: InputStream) : InputStream {
    override fun read(): Int
}

expect open class BufferedOutputStream(to: OutputStream) : OutputStream {
    override fun write(b: Int)
}

/** Numbers as Java writes them, the highest byte first. A read past the end throws [EOFException]. */
expect open class DataInputStream(from: InputStream) : InputStream {
    override fun read(): Int
    final override fun read(b: ByteArray): Int
    final override fun read(b: ByteArray, off: Int, len: Int): Int
    final fun readBoolean(): Boolean
    final fun readUnsignedByte(): Int
    final fun readInt(): Int
    final fun readLong(): Long
    final fun readFloat(): Float
    final fun readFully(b: ByteArray)
    final fun readFully(b: ByteArray, off: Int, len: Int)
}

expect open class DataOutputStream(to: OutputStream) : OutputStream {
    override fun write(b: Int)
    final fun writeBoolean(v: Boolean)
    final fun writeByte(v: Int)
    final fun writeInt(v: Int)
    final fun writeLong(v: Long)
    final fun writeFloat(v: Float)
}

/** A damaged stream throws an [IOException], its sum of itself looked at as its end is read. */
expect open class GZIPInputStream(from: InputStream) : InputStream {
    override fun read(): Int
}

expect open class GZIPOutputStream(to: OutputStream) : OutputStream {
    override fun write(b: Int)
    /** Ends the gzip stream and leaves `to` open. */
    open fun finish()
}

expect open class EOFException() : IOException

/** The rest of the stream, into `out`. (On the JVM kotlin.io's own takes a java.io.OutputStream, which the engine's is not.) */
fun InputStream.copyTo(out: EngineByteArrayOutputStream): Long {
    val buffer = ByteArray(8192)
    var all = 0L
    while (true) {
        val n = read(buffer, 0, buffer.size)
        if (n < 0) return all
        out.write(buffer, 0, n)
        all += n
    }
}

// ---- Tasks ----

expect fun interface Callable<V> {
    fun call(): V
}

/** A task that runs once on the thread that runs it, and keeps what it gave, or threw ([ExecutionException]), for [get]. */
expect open class FutureTask<V>(callable: Callable<V>) : Runnable {
    override fun run()
    open fun get(): V
}

expect open class ExecutionException : Exception

// ---- java.util.Arrays ----

object Arrays {
    /** Lexicographic; a prefix comes first, and null before anything. */
    fun compare(a: IntArray?, b: IntArray?): Int {
        if (a === b) return 0
        if (a == null) return -1
        if (b == null) return 1
        for (i in 0 until minOf(a.size, b.size)) if (a[i] != b[i]) return a[i].compareTo(b[i])
        return a.size - b.size
    }
}

// ---- Files that ship with core ----

/** A file of core's own (src/main/resources) by its path, "/libri/core/...": null when it is not there. */
expect fun coreResource(path: String): InputStream?
