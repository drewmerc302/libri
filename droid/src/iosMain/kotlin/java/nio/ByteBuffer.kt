package java.nio

// java.nio.ByteBuffer over a ByteArray with the members the app and droid use: relative and absolute get/put of bytes
// and of 16/32/64-bit numbers in either byte order, position/limit/mark, duplicate, and views as ints, shorts and floats.
// Core's own ByteBuffer (libri.core.port) has only what core calls, so this is a class of its own; a core FileChannel
// reads into it through the bridge in kotlin/NioExt.kt. See docs/ios/droid-jvm.md.

/** Core's byte order (BIG_ENDIAN, LITTLE_ENDIAN). */
typealias ByteOrder = libri.core.port.ByteOrder

open class BufferUnderflowException : RuntimeException()
open class BufferOverflowException : RuntimeException()

class ByteBuffer private constructor(private val data: ByteArray, private val cap: Int) {
    private var pos = 0
    private var lim = cap
    private var mark = -1
    private var order = ByteOrder.BIG_ENDIAN

    companion object {
        fun allocate(capacity: Int): ByteBuffer = ByteBuffer(ByteArray(capacity), capacity)
        fun allocateDirect(capacity: Int): ByteBuffer = allocate(capacity)
        fun wrap(array: ByteArray): ByteBuffer = ByteBuffer(array, array.size)

        /** The whole array is the buffer; position `offset`, limit `offset + length`. */
        fun wrap(array: ByteArray, offset: Int, length: Int): ByteBuffer {
            if (offset < 0 || length < 0 || offset + length > array.size) throw IndexOutOfBoundsException()
            return ByteBuffer(array, array.size).also { it.pos = offset; it.lim = offset + length }
        }
    }

    // ---- state ----

    fun capacity(): Int = cap
    fun position(): Int = pos
    fun position(p: Int): ByteBuffer {
        if (p < 0 || p > lim) throw IllegalArgumentException("position $p, limit $lim")
        pos = p
        if (mark > p) mark = -1
        return this
    }

    fun limit(): Int = lim
    fun limit(l: Int): ByteBuffer {
        if (l < 0 || l > cap) throw IllegalArgumentException("limit $l, capacity $cap")
        lim = l
        if (pos > l) pos = l
        if (mark > l) mark = -1
        return this
    }

    fun remaining(): Int = lim - pos
    fun hasRemaining(): Boolean = pos < lim
    fun hasArray(): Boolean = true
    fun isDirect(): Boolean = false
    fun isReadOnly(): Boolean = false
    fun array(): ByteArray = data
    fun arrayOffset(): Int = 0
    fun flip(): ByteBuffer { lim = pos; pos = 0; mark = -1; return this }
    fun clear(): ByteBuffer { pos = 0; lim = cap; mark = -1; return this }
    fun rewind(): ByteBuffer { pos = 0; mark = -1; return this }
    fun mark(): ByteBuffer { mark = pos; return this }
    fun reset(): ByteBuffer { if (mark < 0) throw IllegalStateException("no mark"); pos = mark; return this }

    fun order(): ByteOrder = order
    fun order(order: ByteOrder): ByteBuffer { this.order = order; return this }

    /** The bytes between position and limit moved to the start; the position after them. */
    fun compact(): ByteBuffer {
        val n = remaining()
        data.copyInto(data, 0, pos, lim)
        pos = n
        lim = cap
        mark = -1
        return this
    }

    /** A buffer over the same bytes with its own position, limit, mark and order (the order is big-endian again, as Java's). */
    fun duplicate(): ByteBuffer = ByteBuffer(data, cap).also { it.pos = pos; it.lim = lim; it.mark = mark; it.order = ByteOrder.BIG_ENDIAN }

    // ---- bytes ----

    private fun next(n: Int): Int {
        if (lim - pos < n) throw BufferUnderflowException()
        val at = pos
        pos += n
        return at
    }

    private fun room(n: Int): Int {
        if (lim - pos < n) throw BufferOverflowException()
        val at = pos
        pos += n
        return at
    }

    private fun check(index: Int, n: Int): Int {
        if (index < 0 || n > lim - index) throw IndexOutOfBoundsException("index $index, limit $lim")
        return index
    }

    fun get(): Byte = data[next(1)]
    fun get(index: Int): Byte = data[check(index, 1)]
    fun get(dst: ByteArray): ByteBuffer = get(dst, 0, dst.size)
    fun get(dst: ByteArray, off: Int, len: Int): ByteBuffer {
        val at = next(len)
        data.copyInto(dst, off, at, at + len)
        return this
    }

    fun put(b: Byte): ByteBuffer { data[room(1)] = b; return this }
    fun put(index: Int, b: Byte): ByteBuffer { data[check(index, 1)] = b; return this }
    fun put(src: ByteArray): ByteBuffer = put(src, 0, src.size)
    fun put(src: ByteArray, off: Int, len: Int): ByteBuffer {
        val at = room(len)
        src.copyInto(data, at, off, off + len)
        return this
    }

    fun put(src: ByteBuffer): ByteBuffer {
        val n = src.remaining()
        val at = room(n)
        src.data.copyInto(data, at, src.pos, src.pos + n)
        src.pos += n
        return this
    }

    // ---- numbers ----

    private fun read(at: Int, n: Int, order: ByteOrder = this.order): Long {
        var v = 0L
        if (order == ByteOrder.BIG_ENDIAN) for (i in 0 until n) v = (v shl 8) or (data[at + i].toLong() and 0xFF)
        else for (i in n - 1 downTo 0) v = (v shl 8) or (data[at + i].toLong() and 0xFF)
        return v
    }

    private fun write(at: Int, n: Int, value: Long, order: ByteOrder = this.order) {
        var v = value
        if (order == ByteOrder.BIG_ENDIAN) for (i in n - 1 downTo 0) { data[at + i] = v.toByte(); v = v shr 8 }
        else for (i in 0 until n) { data[at + i] = v.toByte(); v = v shr 8 }
    }

    fun getShort(): Short = read(next(2), 2).toShort()
    fun getShort(index: Int): Short = read(check(index, 2), 2).toShort()
    fun getInt(): Int = read(next(4), 4).toInt()
    fun getInt(index: Int): Int = read(check(index, 4), 4).toInt()
    fun getLong(): Long = read(next(8), 8)
    fun getLong(index: Int): Long = read(check(index, 8), 8)
    fun getFloat(): Float = Float.fromBits(getInt())
    fun getFloat(index: Int): Float = Float.fromBits(getInt(index))
    fun getDouble(): Double = Double.fromBits(getLong())
    fun getDouble(index: Int): Double = Double.fromBits(getLong(index))
    fun getChar(): Char = read(next(2), 2).toInt().toChar()
    fun getChar(index: Int): Char = read(check(index, 2), 2).toInt().toChar()

    /** The synthetic properties Kotlin gives Java's getters: `buffer.int`, `buffer.float`. */
    val short: Short get() = getShort()
    val int: Int get() = getInt()
    val long: Long get() = getLong()
    val float: Float get() = getFloat()
    val double: Double get() = getDouble()
    val char: Char get() = getChar()

    fun putShort(v: Short): ByteBuffer { write(room(2), 2, v.toLong()); return this }
    fun putShort(index: Int, v: Short): ByteBuffer { write(check(index, 2), 2, v.toLong()); return this }
    fun putInt(v: Int): ByteBuffer { write(room(4), 4, v.toLong()); return this }
    fun putInt(index: Int, v: Int): ByteBuffer { write(check(index, 4), 4, v.toLong()); return this }
    fun putLong(v: Long): ByteBuffer { write(room(8), 8, v); return this }
    fun putLong(index: Int, v: Long): ByteBuffer { write(check(index, 8), 8, v); return this }
    fun putFloat(v: Float): ByteBuffer = putInt(v.toRawBits())
    fun putFloat(index: Int, v: Float): ByteBuffer = putInt(index, v.toRawBits())
    fun putDouble(v: Double): ByteBuffer = putLong(v.toRawBits())
    fun putDouble(index: Int, v: Double): ByteBuffer = putLong(index, v.toRawBits())
    fun putChar(v: Char): ByteBuffer { write(room(2), 2, v.code.toLong()); return this }

    // ---- views (from the position to the limit, in the buffer's order at the time; their own position) ----

    fun asIntBuffer(): IntBuffer = IntBuffer(this, pos, remaining() / 4)
    fun asShortBuffer(): ShortBuffer = ShortBuffer(this, pos, remaining() / 2)
    fun asFloatBuffer(): FloatBuffer = FloatBuffer(this, pos, remaining() / 4)

    internal fun intAt(index: Int, o: ByteOrder): Int = read(index, 4, o).toInt()
    internal fun shortAt(index: Int, o: ByteOrder): Short = read(index, 2, o).toShort()
    internal fun putIntAt(index: Int, v: Int, o: ByteOrder) = write(index, 4, v.toLong(), o)
    internal fun putShortAt(index: Int, v: Short, o: ByteOrder) = write(index, 2, v.toLong(), o)

    /** The bytes between position and limit, copied (droid's own use). */
    internal fun toByteArray(): ByteArray = data.copyOfRange(pos, lim)

    override fun toString(): String = "java.nio.ByteBuffer[pos=$pos lim=$lim cap=$cap]"
}
