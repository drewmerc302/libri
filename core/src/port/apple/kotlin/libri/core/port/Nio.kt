// iOS port: the java.nio and java.io classes of core's port, in plain Kotlin over byte arrays.
package libri.core.port

import libri.engine.port.Closeable

actual class ByteOrder private constructor(private val name: String) {
    override fun toString(): String = name

    // Kept out of the Objective-C header, where BIG_ENDIAN and LITTLE_ENDIAN are the system's endian macros.
    @OptIn(kotlin.experimental.ExperimentalObjCRefinement::class)
    companion object {
        @kotlin.native.HiddenFromObjC val BIG_ENDIAN = ByteOrder("BIG_ENDIAN")
        @kotlin.native.HiddenFromObjC val LITTLE_ENDIAN = ByteOrder("LITTLE_ENDIAN")
    }
}

actual object ByteOrders {
    actual val BIG_ENDIAN: ByteOrder get() = ByteOrder.BIG_ENDIAN
    actual val LITTLE_ENDIAN: ByteOrder get() = ByteOrder.LITTLE_ENDIAN
}

actual abstract class ByteBuffer internal constructor(internal val bytes: ByteArray, position: Int, limit: Int) {
    private var position = position
    private var limit = limit
    private var order = ByteOrder.BIG_ENDIAN

    actual fun hasRemaining(): Boolean = position < limit
    actual fun remaining(): Int = limit - position
    actual fun position(): Int = position
    actual open fun position(newPosition: Int): ByteBuffer { require(newPosition in 0..limit); position = newPosition; return this }
    actual open fun flip(): ByteBuffer { limit = position; position = 0; return this }
    actual fun array(): ByteArray = bytes
    actual fun order(order: ByteOrder): ByteBuffer { this.order = order; return this }
    internal fun isLittleEndian(): Boolean = order == ByteOrder.LITTLE_ENDIAN

    /** Moves the position on over bytes a channel put there. */
    internal fun advance(count: Int) { position += count }

    actual abstract fun asShortBuffer(): ShortBuffer
    actual abstract fun getInt(): Int
    actual abstract fun getFloat(): Float
}

private class ArrayByteBuffer(bytes: ByteArray, position: Int, limit: Int) : ByteBuffer(bytes, position, limit) {
    override fun asShortBuffer(): ShortBuffer = ArrayShortBuffer(bytes, position(), remaining() / 2, isLittleEndian())

    override fun getInt(): Int {
        if (remaining() < 4) throw IndexOutOfBoundsException("BufferUnderflow")
        val at = position()
        advance(4)
        fun byte(i: Int) = bytes[at + i].toInt() and 0xFF
        return if (isLittleEndian()) byte(0) or (byte(1) shl 8) or (byte(2) shl 16) or (byte(3) shl 24)
            else (byte(0) shl 24) or (byte(1) shl 16) or (byte(2) shl 8) or byte(3)
    }

    override fun getFloat(): Float = Float.fromBits(getInt())
}

actual object ByteBuffers {
    actual fun allocate(capacity: Int): ByteBuffer = ArrayByteBuffer(ByteArray(capacity), 0, capacity)
    actual fun wrap(bytes: ByteArray, offset: Int, length: Int): ByteBuffer = ArrayByteBuffer(bytes, offset, offset + length)
    actual fun wrap(bytes: ByteArray): ByteBuffer = ArrayByteBuffer(bytes, 0, bytes.size)
}

actual abstract class ShortBuffer internal constructor() {
    actual fun put(x: ShortArray): ShortBuffer { putAll(x); return this }
    actual open fun get(into: ShortArray): ShortBuffer { getAll(into); return this }
    internal abstract fun putAll(x: ShortArray)
    internal abstract fun getAll(into: ShortArray)
}

private class ArrayShortBuffer(private val bytes: ByteArray, private val start: Int, private val capacity: Int, private val little: Boolean) : ShortBuffer() {
    private var index = 0

    override fun putAll(x: ShortArray) {
        if (x.size > capacity - index) throw IndexOutOfBoundsException("BufferOverflow")
        for (v in x) {
            val at = start + index * 2
            val n = v.toInt()
            if (little) { bytes[at] = n.toByte(); bytes[at + 1] = (n shr 8).toByte() } else { bytes[at] = (n shr 8).toByte(); bytes[at + 1] = n.toByte() }
            index++
        }
    }

    override fun getAll(into: ShortArray) {
        if (into.size > capacity - index) throw IndexOutOfBoundsException("BufferUnderflow")
        for (i in into.indices) {
            val at = start + index * 2
            val lo = bytes[at].toInt() and 0xFF
            val hi = bytes[at + 1].toInt() and 0xFF
            into[i] = (if (little) (hi shl 8) or lo else (lo shl 8) or hi).toShort()
            index++
        }
    }
}

actual abstract class FileChannel : Closeable {
    actual abstract fun read(dst: ByteBuffer): Int
    actual abstract fun read(dst: ByteBuffer, position: Long): Int
    actual abstract fun write(src: ByteBuffer, position: Long): Int
    actual abstract fun size(): Long
    private var closed = false
    actual final override fun close() {
        if (!closed) { closed = true; implCloseChannel() }
    }
    protected actual abstract fun implCloseChannel()
}

actual abstract class OutputStream actual constructor() : Closeable {
    actual abstract fun write(b: Int)
    actual open fun write(bytes: ByteArray) = write(bytes, 0, bytes.size)
    actual open fun write(bytes: ByteArray, offset: Int, length: Int) {
        for (i in offset until offset + length) write(bytes[i].toInt())
    }
    actual open fun flush() {}
    actual override fun close() {}
}
