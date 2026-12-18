package libri.core.sync

import kotlin.math.sqrt
import libri.core.port.*
import libri.engine.port.*
import kotlin.jvm.JvmField

/**
 * Where a stretch of real speech lies in a longer stretch of synthetic speech (docs/sync/reference/dtw.c and voice.py lay):
 * subsequence DTW, free start and end in the reading. Steps are (1,1), (1,2) and (2,1), so the voices keep within twice
 * each other's speed; only silence may be stretched, (1,0) when the speech's frame is quiet and (0,1) when the reading's
 * is. The fit is the cost's mean weighted by the frames each step passes. In 32-bit floats as the C is, so the paths are
 * the reference's. One laying at a time per instance; it keeps its buffers (about 5 MB for a full laying) for the next.
 */
class Laying {
    /** For each frame of the speech, the frame of the reading it meets; and the fit. */
    class Result(@JvmField val path: IntArray, @JvmField val fit: Double)

    private var cost = FloatArray(0)
    private var back = ByteArray(0)

    /**
     * Lays `q` over `r` (raw features, each normalized alone): voice.py lay. With a voice `map`, q's normalized numbers
     * are taken through it and normalized again, its quiet frames as they were.
     */
    fun lay(q: Frames, r: Frames, quietCost: Float = 1f, map: FloatArray? = null): Result {
        val qq = Features.quiet(q)
        val rq = Features.quiet(r)
        val path = IntArray(q.n)
        if (q.n == 0 || r.n == 0) return Result(path, Double.MAX_VALUE)
        val qn = if (map == null) Features.norm(q) else Features.norm(VoiceMap.apply(Features.norm(q), map))
        val fit = dtw(qn, Features.norm(r), qq, rq, quietCost, path)
        return Result(path, fit)
    }

    private fun dtw(q: Frames, r: Frames, qq: BooleanArray, rq: BooleanArray, quietCost: Float, out: IntArray): Double {
        val n = q.n
        val m = r.n
        require(q.d == Features.NCEP && r.d == Features.NCEP) { "a laying is of nine numbers a frame" }
        val d = q.d
        val qv = q.v
        val rv = r.v
        if (cost.size < 3 * m) cost = FloatArray(3 * m)
        if (back.size < n * m) back = ByteArray(n * m)
        val c3 = cost
        val bp = back
        var p2 = 0
        var p1 = m
        var cur = 2 * m
        // The hot loop: the speech frame's own values are read once a row. Every float operation is the reference's, in
        // its order, so the paths are too.
        for (i in 0 until n) {
            val a = i * d
            val q0 = qv[a]; val q1 = qv[a + 1]; val q2 = qv[a + 2]; val q3 = qv[a + 3]; val q4 = qv[a + 4]
            val q5 = qv[a + 5]; val q6 = qv[a + 6]; val q7 = qv[a + 7]; val q8 = qv[a + 8]
            val first = i == 0
            val third = i >= 2
            val quiet = qq[i]
            val row = i * m
            var b = 0
            for (j in 0 until m) {
                var x = q0 - rv[b]; var c = x * x
                x = q1 - rv[b + 1]; c += x * x
                x = q2 - rv[b + 2]; c += x * x
                x = q3 - rv[b + 3]; c += x * x
                x = q4 - rv[b + 4]; c += x * x
                x = q5 - rv[b + 5]; c += x * x
                x = q6 - rv[b + 6]; c += x * x
                x = q7 - rv[b + 7]; c += x * x
                x = q8 - rv[b + 8]; c += x * x
                b += d
                c = sqrt(c)
                if (first) {
                    // A path may begin at any frame of the reading.
                    c3[cur + j] = c
                    bp[j] = 9
                    continue
                }
                var best = BIG
                var s = 9
                if (j >= 1) {
                    val v = c3[p1 + j - 1] + 2 * c
                    if (v < best) { best = v; s = 0 }
                    if (j >= 2) { val w = c3[p1 + j - 2] + 3 * c; if (w < best) { best = w; s = 1 } }
                    if (third) { val w = c3[p2 + j - 1] + 3 * c; if (w < best) { best = w; s = 2 } }
                }
                if (quiet) { val v = c3[p1 + j] + quietCost; if (v < best) { best = v; s = 3 } }
                if (j >= 1 && rq[j]) { val v = c3[cur + j - 1] + quietCost; if (v < best) { best = v; s = 4 } }
                c3[cur + j] = best
                bp[row + j] = s.toByte()
            }
            val t = p2; p2 = p1; p1 = cur; cur = t
        }
        var j = 0
        var best = Float.MAX_VALUE
        for (k in 0 until m) if (c3[p1 + k] < best) { best = c3[p1 + k]; j = k }
        var i = n - 1
        var w = 0.0
        for (k in 0 until n) out[k] = -1
        while (i >= 0 && j >= 0) {
            if (out[i] < 0) out[i] = j
            val s = bp[i * m + j].toInt()
            if (s == 9) { w += 1; break }
            when (s) {
                0 -> { i--; j--; w += 2 }
                1 -> { i--; j -= 2; w += 3 }
                2 -> { out[i - 1] = j; i -= 2; j--; w += 3 }
                3 -> { i--; w += 1 }
                else -> { j--; w += 1 }
            }
        }
        for (k in n - 2 downTo 0) if (out[k] < 0) out[k] = out[k + 1]
        return best / (if (w > 0) w else 1.0)
    }

    private companion object {
        const val BIG = 1e30f
    }
}
