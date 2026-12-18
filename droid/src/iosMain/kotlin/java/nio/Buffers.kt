package java.nio

/** A view of a ByteBuffer's bytes as 32-bit ints, in the order the buffer had when it was made: absolute and relative get, `limit()`. */
class IntBuffer internal constructor(private val bytes: ByteBuffer, private val start: Int, private val cap: Int) {
    private val order = bytes.order()
    private var pos = 0

    fun capacity(): Int = cap
    fun limit(): Int = cap
    fun position(): Int = pos
    fun remaining(): Int = cap - pos
    fun hasRemaining(): Boolean = pos < cap
    fun get(): Int { if (pos >= cap) throw BufferUnderflowException(); return get(pos++) }
    fun get(index: Int): Int {
        if (index < 0 || index >= cap) throw IndexOutOfBoundsException("index $index, limit $cap")
        return bytes.intAt(start + index * 4, order)
    }

    fun put(index: Int, v: Int): IntBuffer { bytes.putIntAt(start + index * 4, v, order); return this }
}

class ShortBuffer internal constructor(private val bytes: ByteBuffer, private val start: Int, private val cap: Int) {
    private val order = bytes.order()
    private var pos = 0

    fun capacity(): Int = cap
    fun limit(): Int = cap
    fun position(): Int = pos
    fun remaining(): Int = cap - pos
    fun get(): Short { if (pos >= cap) throw BufferUnderflowException(); return get(pos++) }
    fun get(index: Int): Short {
        if (index < 0 || index >= cap) throw IndexOutOfBoundsException("index $index, limit $cap")
        return bytes.shortAt(start + index * 2, order)
    }

    fun put(index: Int, v: Short): ShortBuffer { bytes.putShortAt(start + index * 2, v, order); return this }
}

class FloatBuffer internal constructor(private val bytes: ByteBuffer, private val start: Int, private val cap: Int) {
    private val order = bytes.order()
    private var pos = 0

    fun capacity(): Int = cap
    fun limit(): Int = cap
    fun position(): Int = pos
    fun remaining(): Int = cap - pos
    fun get(): Float { if (pos >= cap) throw BufferUnderflowException(); return get(pos++) }
    fun get(index: Int): Float {
        if (index < 0 || index >= cap) throw IndexOutOfBoundsException("index $index, limit $cap")
        return Float.fromBits(bytes.intAt(start + index * 4, order))
    }

    fun put(index: Int, v: Float): FloatBuffer { bytes.putIntAt(start + index * 4, v.toRawBits(), order); return this }
}
