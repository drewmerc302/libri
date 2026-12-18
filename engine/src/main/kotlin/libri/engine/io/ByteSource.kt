package libri.engine.io

import libri.engine.port.*


/** Bytes that can be read at any position. The engine reads books only through this, so a book is never copied or unpacked. */
interface ByteSource : Closeable {
    val size: Long

    /** Reads up to `length` bytes at `position` into `into`; returns how many were read, 0 at the end. */
    fun read(position: Long, into: ByteArray, offset: Int, length: Int): Int

    override fun close() {}
}

/** Exactly `length` bytes at `position`; a Damaged [BookError] when the source is shorter or cannot be read (its cause the IOException). */
fun ByteSource.bytes(position: Long, length: Int): ByteArray {
    if (position < 0 || length < 0 || position + length > size) throw BookError(BookError.Kind.Damaged, "read past the end of the file")
    val out = ByteArray(length)
    var done = 0
    while (done < length) {
        val n = try {
            read(position + done, out, done, length - done)
        } catch (e: IOException) {
            throw BookError(BookError.Kind.Damaged, "the file could not be read: $e").also { it.initCause(e) }
        }
        if (n <= 0) throw BookError(BookError.Kind.Damaged, "the file ended early")
        done += n
    }
    return out
}

class ArraySource(private val data: ByteArray) : ByteSource {
    override val size: Long get() = data.size.toLong()

    override fun read(position: Long, into: ByteArray, offset: Int, length: Int): Int {
        if (position >= data.size) return 0
        val n = minOf(length, data.size - position.toInt())
        System.arraycopy(data, position.toInt(), into, offset, n)
        return n
    }
}

// iOS port: ChannelSource moved to src/port/jvm (FileChannel is JVM only); FileSource is the Apple one.
