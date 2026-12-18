package java.util

import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970
import kotlin.math.ln
import kotlin.math.sqrt

/** java.util.Random: the same linear congruential generator, so a seed gives the sequence Java gives. */
open class Random(seed: Long) {
    constructor() : this((NSDate().timeIntervalSince1970 * 1e9).toLong() xor 0x5DEECE66DL)

    private var state: Long = (seed xor MULTIPLIER) and MASK
    private var nextNextGaussian = 0.0
    private var haveNextNextGaussian = false

    fun setSeed(seed: Long) {
        state = (seed xor MULTIPLIER) and MASK
        haveNextNextGaussian = false
    }

    protected open fun next(bits: Int): Int {
        state = (state * MULTIPLIER + 0xBL) and MASK
        return (state ushr (48 - bits)).toInt()
    }

    open fun nextInt(): Int = next(32)

    open fun nextInt(bound: Int): Int {
        if (bound <= 0) throw IllegalArgumentException("bound must be positive")
        var r = next(31)
        val m = bound - 1
        if (bound and m == 0) return ((bound.toLong() * r.toLong()) shr 31).toInt()
        var u = r
        while (true) {
            r = u % bound
            if (u - r + m >= 0) break
            u = next(31)
        }
        return r
    }

    open fun nextLong(): Long = (next(32).toLong() shl 32) + next(32)
    open fun nextBoolean(): Boolean = next(1) != 0
    open fun nextFloat(): Float = next(24) / (1 shl 24).toFloat()
    open fun nextDouble(): Double = ((next(26).toLong() shl 27) + next(27)) * (1.0 / (1L shl 53))

    fun nextBytes(bytes: ByteArray) {
        var i = 0
        while (i < bytes.size) {
            var rnd = nextInt()
            var n = minOf(bytes.size - i, 4)
            while (n-- > 0) { bytes[i++] = rnd.toByte(); rnd = rnd shr 8 }
        }
    }

    open fun nextGaussian(): Double {
        if (haveNextNextGaussian) { haveNextNextGaussian = false; return nextNextGaussian }
        var v1: Double
        var v2: Double
        var s: Double
        do {
            v1 = 2 * nextDouble() - 1
            v2 = 2 * nextDouble() - 1
            s = v1 * v1 + v2 * v2
        } while (s >= 1 || s == 0.0)
        val multiplier = sqrt(-2 * ln(s) / s)
        nextNextGaussian = v2 * multiplier
        haveNextNextGaussian = true
        return v1 * multiplier
    }

    private companion object {
        const val MULTIPLIER = 0x5DEECE66DL
        const val MASK = (1L shl 48) - 1
    }
}
