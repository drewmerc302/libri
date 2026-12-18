package libri.engine.util

import libri.engine.port.*
import kotlin.jvm.JvmField

/** A growing list of ints with no boxing. `data` is open on purpose: hot loops read it directly, up to `size`. */
class IntList(capacity: Int = 16) {
    @JvmField var data = IntArray(capacity)
    @JvmField var size = 0

    fun add(value: Int) {
        if (size == data.size) data = data.copyOf(size * 2)
        data[size++] = value
    }

    operator fun get(index: Int): Int = data[index]
    fun clear() { size = 0 }
}

/** A growing list of floats with no boxing. */
class FloatList(capacity: Int = 16) {
    @JvmField var data = FloatArray(capacity)
    @JvmField var size = 0

    fun add(value: Float) {
        if (size == data.size) data = data.copyOf(size * 2)
        data[size++] = value
    }

    operator fun get(index: Int): Float = data[index]
    fun clear() { size = 0 }
}

/** Room for at least `needed` items, growing by doubling. */
fun IntArray.grown(needed: Int): IntArray = if (needed <= size) this else copyOf(maxOf(size * 2, needed))
fun FloatArray.grown(needed: Int): FloatArray = if (needed <= size) this else copyOf(maxOf(size * 2, needed))
fun ByteArray.grown(needed: Int): ByteArray = if (needed <= size) this else copyOf(maxOf(size * 2, needed))
fun CharArray.grown(needed: Int): CharArray = if (needed <= size) this else copyOf(maxOf(size * 2, needed))
fun DoubleArray.grown(needed: Int): DoubleArray = if (needed <= size) this else copyOf(maxOf(size * 2, needed))
