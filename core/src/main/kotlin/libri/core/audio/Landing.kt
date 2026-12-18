package libri.core.audio

import libri.core.port.*
import libri.engine.port.*

/**
 * Resamples decoded sound to mono into `into[from until to]` at `outRate`, output sample k at `fromS` + k / outRate s of
 * the file, interpolated linearly. Each buffer is placed by its own time, so decoding may start early (a seek lands on
 * the frame before) and buffers may overlap.
 */
class Landing(private val into: ShortArray, private val from: Int, private val to: Int, private val fromS: Double, private val outRate: Int) {
    /** The next place in `into` to be written. */
    var n = from
        private set

    val full: Boolean get() = n >= to

    // The previous decoded sample (mono) and its index among the file's samples; -1 before the first.
    private var prev = 0.0
    private var prevAt = -1L

    /** A buffer of `values` interleaved samples at `rate` frames a second, its first frame at `timeUs` of the file. */
    fun take(pcm: ShortArray, values: Int, rate: Int, channels: Int, timeUs: Long) {
        val frames = values / channels
        val base = Math.round(timeUs * rate / 1_000_000.0)
        val start = fromS * rate
        val step = rate.toDouble() / outRate
        var k = 0
        for (frame in 0 until frames) {
            var mono = 0
            for (c in 0 until channels) mono += pcm[k++]
            val v = mono.toDouble() / channels
            val j = base + frame
            if (j <= prevAt) continue
            if (prevAt >= 0) {
                while (n < to) {
                    val pos = start + (n - from) * step
                    if (pos >= j) break
                    val f = ((pos - prevAt) / (j - prevAt)).coerceIn(0.0, 1.0)
                    into[n++] = Math.rint(prev + f * (v - prev)).toInt().coerceIn(-32768, 32767).toShort()
                }
                if (n >= to) return
            }
            prev = v
            prevAt = j
        }
    }
}
