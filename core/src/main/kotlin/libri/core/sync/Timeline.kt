package libri.core.sync

import libri.core.port.*
import libri.engine.port.*

/**
 * An audiobook's files laid end to end as one stretch of sound, from their lengths in ms as the record holds them. The
 * search counts the same stretch in 16 kHz samples, 16 a millisecond, so the two never disagree.
 *
 * An unknown length (0 or less) counts as nothing, and is said: [whole] is false and [unknown] names the files. Every
 * place after such a file would be early by its length, so pairing and jumps ask before they begin.
 */
class Timeline(lengthsMs: List<Long>) {
    /** A place as the player takes it: the file, and the time into it. */
    class At(val index: Int, val ms: Long)

    val files: Int = lengthsMs.size

    /** Where each file begins, in ms; the last, the whole's length. */
    private val begins = LongArray(files + 1).also { for (i in 0 until files) it[i + 1] = it[i] + maxOf(0L, lengthsMs[i]) }

    val unknown: List<Int> = (0 until files).filter { lengthsMs[it] <= 0 }

    val whole: Boolean get() = unknown.isEmpty()

    val ms: Long get() = begins[files]

    val samples: Long get() = ms * SAMPLES_A_MS

    fun beginMs(index: Int): Long = begins[index.coerceIn(0, files)]

    fun beginSample(index: Int): Long = beginMs(index) * SAMPLES_A_MS

    fun secondOf(index: Int, ms: Long): Double = (beginMs(index) + ms) / 1000.0

    /** The last file that begins at or before `ms`, and the time into it. */
    fun at(ms: Long): At {
        val index = fileAtMs(ms)
        return At(index, ms - begins[index])
    }

    fun fileAt(sample: Long): Int = fileAtMs(Math.floorDiv(sample, SAMPLES_A_MS.toLong()))

    private fun fileAtMs(ms: Long): Int {
        var index = 0
        for (i in 0 until files) if (begins[i] <= ms) index = i
        return index
    }

    private companion object {
        const val SAMPLES_A_MS = 16
    }
}
