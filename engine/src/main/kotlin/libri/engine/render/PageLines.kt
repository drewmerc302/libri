package libri.engine.render

import libri.engine.port.*

/** A page's lines from its display list; a baseline within half the type's size of another (a superscript) joins it. */
object PageLines {
    /** The x-height as a share of the type's size: near enough for the faces Libri reads in. */
    const val X_HEIGHT = 0.5f

    /** The lines of `list` at `top`, scaled by `scale`, as (x-height top, baseline) pairs in px; null with no glyphs. */
    fun of(list: DisplayList, top: Float, scale: Float): FloatArray? {
        val m = measure(list) ?: return null
        return FloatArray(m.count * 2) { j ->
            val line = j / 2
            top + (if (j % 2 == 0) m.bases[line] - X_HEIGHT * m.sizes[line] else m.bases[line]) * scale
        }
    }

    /** The box round the page's drop cap (glyphs over [CAP] times their line's size), placed and scaled, in px; or null. */
    fun cap(list: DisplayList, left: Float, top: Float, scale: Float): FloatArray? {
        val m = measure(list) ?: return null
        var box: FloatArray? = null
        for (r in 0 until list.runCount) {
            val s = list.runSize[r]
            for (g in list.runStart[r] until list.runStart[r] + list.runLength[r]) {
                val y = list.glyphPositions[g * 2 + 1]
                if (s <= CAP * m.sizes[m.lineOf(y)]) continue
                val x = list.glyphPositions[g * 2]
                val b = box ?: floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE).also { box = it }
                b[0] = minOf(b[0], left + x * scale); b[1] = minOf(b[1], top + (y - 0.8f * s) * scale)
                b[2] = maxOf(b[2], left + (x + s) * scale); b[3] = maxOf(b[3], top + y * scale)
            }
        }
        return box
    }

    /** How many times its line's size a glyph is to be a drop cap. */
    const val CAP = 1.5f

    /** The page's lines: each one's baseline and size, top to bottom. */
    private class Measured(val bases: FloatArray, val sizes: FloatArray, val count: Int) {
        /** The line whose baseline is nearest `y`. */
        fun lineOf(y: Float): Int {
            var lo = 0
            var hi = count - 1
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (bases[mid] < y) lo = mid + 1 else hi = mid
            }
            return if (lo > 0 && y - bases[lo - 1] < bases[lo] - y) lo - 1 else lo
        }
    }

    private fun measure(list: DisplayList): Measured? {
        val n = list.glyphCount
        if (n == 0) return null
        // Each glyph as its baseline to a quarter px (high half) and its size (low half), sorted: a baseline's glyphs together.
        val keys = LongArray(n)
        var at = 0
        for (r in 0 until list.runCount) {
            val bits = list.runSize[r].toRawBits().toLong() and 0xFFFFFFFFL
            for (g in list.runStart[r] until list.runStart[r] + list.runLength[r]) {
                keys[at++] = (Math.round(list.glyphPositions[g * 2 + 1] * 4).toLong() shl 32) or bits
            }
        }
        keys.sort(0, at)
        var bases = FloatArray(16)
        var sizes = FloatArray(16)
        var most = IntArray(16)
        var lines = 0
        var i = 0
        while (i < at) {
            val k = keys[i] shr 32
            // The baseline's glyphs, and the size most of them have.
            var count = 0
            var best = 0f
            var bestRun = 0
            while (i < at && keys[i] shr 32 == k) {
                val s = keys[i] and 0xFFFFFFFFL
                var run = 0
                while (i < at && keys[i] shr 32 == k && keys[i] and 0xFFFFFFFFL == s) { run++; i++ }
                count += run
                if (run > bestRun) { bestRun = run; best = Float.fromBits(s.toInt()) }
            }
            val y = k / 4f
            val last = lines - 1
            if (last >= 0 && y - bases[last] < 0.5f * maxOf(sizes[last], best)) {
                if (count > most[last]) { bases[last] = y; sizes[last] = best; most[last] = count }
            } else {
                if (lines == bases.size) { bases = bases.copyOf(lines * 2); sizes = sizes.copyOf(lines * 2); most = most.copyOf(lines * 2) }
                bases[lines] = y; sizes[lines] = best; most[lines] = count
                lines++
            }
        }
        return Measured(bases, sizes, lines)
    }
}
