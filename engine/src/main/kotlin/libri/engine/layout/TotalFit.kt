package libri.engine.layout

import libri.engine.port.*
import kotlin.jvm.JvmField

import libri.engine.util.IntList
import libri.engine.util.grown

/**
 * Total fit: all of a paragraph's line breaks chosen together (Knuth and Plass, 1981; docs/TYPESETTING.md has the rules).
 * Each candidate carries the running width, stretch and shrink at a line's end and at the next line's start, so a line
 * is a difference of sums. The active breaks stay in the order their lines start.
 */
internal class TotalFit {
    // The candidates. A line ending at c is endW[c] - nextW[a] wide, after a line that ended at a.
    @JvmField var count = 0
    /** The segment the break is after (counted from the paragraph's first), or inside, for a hyphen. */
    @JvmField var seg = IntArray(256)
    /** -1 for a break after the segment; else the char of the segment's text the word's second part starts at. */
    @JvmField var char = IntArray(256)
    @JvmField var endW = DoubleArray(256)
    @JvmField var endY = DoubleArray(256)
    @JvmField var endZ = DoubleArray(256)
    @JvmField var nextW = DoubleArray(256)
    @JvmField var nextY = DoubleArray(256)
    @JvmField var nextZ = DoubleArray(256)
    /** [FORCED], [FINAL], [HYPHEN]. */
    @JvmField var info = IntArray(256)

    /** The candidates the last successful [run] chose, one per line, in order; the last is the paragraph's end. */
    val chosen = IntList(64)

    // The breaks found so far: candidate, previous node, looseness class, hyphens in a row, demerits; and for the line after
    // it, how far the running width may reach and the running stretch and shrink it starts from.
    private var nodes = 0
    private var nodeCand = IntArray(256)
    private var nodePrev = IntArray(256)
    private var nodeClass = IntArray(256)
    private var nodeRun = IntArray(256)
    private var nodeDemerits = DoubleArray(256)
    private var nodeReach = DoubleArray(256)
    private var nodeY = DoubleArray(256)
    private var nodeZ = DoubleArray(256)
    private var active = IntArray(64)

    // Per candidate, the cheapest way in per looseness class and hyphens in a row; a slot holds something when its bit is set.
    private val best = DoubleArray(SLOTS)
    private val bestFrom = IntArray(SLOTS)

    fun clear() { count = 0 }

    fun add(seg: Int, char: Int, endW: Double, endY: Double, endZ: Double, nextW: Double, nextY: Double, nextZ: Double, info: Int) {
        val c = count
        if (c == this.seg.size) {
            val m = c * 2
            this.seg = this.seg.copyOf(m); this.char = this.char.copyOf(m); this.endW = this.endW.copyOf(m); this.endY = this.endY.copyOf(m)
            this.endZ = this.endZ.copyOf(m); this.nextW = this.nextW.copyOf(m); this.nextY = this.nextY.copyOf(m); this.nextZ = this.nextZ.copyOf(m)
            this.info = this.info.copyOf(m)
        }
        this.seg[c] = seg; this.char[c] = char; this.endW[c] = endW; this.endY[c] = endY; this.endZ[c] = endZ
        this.nextW[c] = nextW; this.nextY[c] = nextY; this.nextZ[c] = nextZ; this.info[c] = info
        count = c + 1
    }

    /**
     * Chooses the breaks, the first line `firstRoom` px wide, the rest `room`; no line looser than `limit`, hyphenation
     * points passed over unless `hyphens`. Returns false when no set of breaks keeps to that.
     */
    fun run(firstRoom: Float, room: Float, ragged: Float, limit: Float, extra: Float, hyphens: Boolean): Boolean {
        chosen.clear()
        nodes = 0
        val loosest = limit.toDouble()
        val wide = room.toDouble()
        var actives = 1
        active[0] = node(-1, -1, FAIR, 0, 0.0, firstRoom.toDouble())
        var previous = -1 // the candidate looked at before this one: nothing this try uses lies between
        for (b in 0 until count) {
            if (!hyphens && char[b] >= 0) continue
            val inf = info[b]
            val forced = inf and FORCED != 0
            val hyphen = inf and HYPHEN != 0
            val last = inf and FINAL != 0
            val penalty = if (hyphen) HYPHEN_PENALTY else 0.0
            // A line from node a to here is over its room by need - reach[a], with ey - nodeY[a] to stretch and ez - nodeZ[a] to shrink.
            val need = endW[b]
            val ey = endY[b] + ragged + extra
            val ez = endZ[b]
            var touched = 0
            var kept = 0
            // As locals for the loop (nothing in it grows them).
            val act = active; val reach = nodeReach; val ny = nodeY; val nz = nodeZ
            val nc = nodeCand; val nr = nodeRun; val ncl = nodeClass; val nd = nodeDemerits
            for (i in 0 until actives) {
                val a = act[i]
                val excess = reach[a] - need
                var r: Double
                if (excess >= -FIT) {
                    if (forced || excess <= FIT) {
                        if (!forced) act[kept++] = a
                        r = 0.0
                    } else {
                        val stretch = ey - ny[a]
                        if (stretch <= 0.0 || excess > loosest * stretch) {
                            // Too loose, and the nodes after start later still: all are kept, none need looking at.
                            if (nc[a] >= 0) {
                                val rest = actives - i
                                if (kept != i) System.arraycopy(act, i, act, kept, rest)
                                kept += rest
                                break
                            }
                            act[kept++] = a // the paragraph's start: its first line may be wider or narrower than the rest
                            continue
                        }
                        act[kept++] = a
                        r = excess / stretch
                    }
                } else {
                    val shrink = ez - nz[a]
                    if (shrink > 0.0 && excess >= -shrink) {
                        if (!forced) act[kept++] = a
                        r = excess / shrink
                    } else {
                        // Too full, and fuller at every later candidate: this break is done, unless nothing lies between.
                        if (nc[a] != previous) continue
                        r = -1.0
                    }
                }
                val ac = nc[a]
                val before = nr[a]
                var run = if (hyphen) before + 1 else 0
                if (run > MOST_HYPHENS) {
                    // A line that is all the inside of one word (too long for two lines) has no other way to end.
                    if (ac < 0 || char[ac] < 0 || seg[ac] != seg[b]) continue
                    run = MOST_HYPHENS
                }
                var cls = FAIR
                if (r < -0.5) cls = TIGHT
                if (r > 0.5) cls = LOOSE
                if (r > 1.0) cls = VERY_LOOSE
                val cube = Math.abs(r * r * r)
                val base = 1.0 + 100.0 * cube + penalty
                var d = base * base + nd[a]
                if (before > 0 && hyphen) d += HYPHENS_IN_A_ROW
                val jump = cls - ncl[a]
                if (jump * jump > 1) d += CLASS_JUMP
                if (last && ac >= 0 && info[ac] and FORCED == 0) {
                    // The last line: not the end of a broken word, nor one short word alone.
                    if (info[ac] and HYPHEN != 0) d += HYPHENS_IN_A_ROW
                    if (ac == previous && endW[b] - nextW[ac] < wide * LONELY_PART) d += LONELY
                }
                val slot = cls * 3 + run
                val bit = 1 shl slot
                if (touched and bit == 0 || d < best[slot]) { touched = touched or bit; best[slot] = d; bestFrom[slot] = a }
            }
            actives = kept
            if (touched != 0 && touched and (touched - 1) == 0) {
                // One way in, the usual case.
                val slot = Integer.numberOfTrailingZeros(touched)
                active = active.grown(actives + 1)
                active[actives++] = node(b, bestFrom[slot], slot / 3, slot % 3, best[slot], wide)
            } else if (touched != 0) {
                // A way in dearer by more than a class jump than one with no more hyphens in a row can never win.
                var least0 = Double.MAX_VALUE
                var least1 = Double.MAX_VALUE
                var least2 = Double.MAX_VALUE
                for (slot in 0 until SLOTS step 3) {
                    if (touched and (1 shl slot) != 0 && best[slot] < least0) least0 = best[slot]
                    if (touched and (2 shl slot) != 0 && best[slot + 1] < least1) least1 = best[slot + 1]
                    if (touched and (4 shl slot) != 0 && best[slot + 2] < least2) least2 = best[slot + 2]
                }
                if (least0 < least1) least1 = least0
                if (least1 < least2) least2 = least1
                active = active.grown(actives + SLOTS)
                var bits = touched
                while (bits != 0) {
                    val slot = Integer.numberOfTrailingZeros(bits)
                    bits = bits and (bits - 1)
                    val run = slot % 3
                    if (best[slot] > (if (run == 0) least0 else if (run == 1) least1 else least2) + CLASS_JUMP) continue
                    active[actives++] = node(b, bestFrom[slot], slot / 3, run, best[slot], wide)
                }
            }
            if (actives == 0) return false
            previous = b
        }
        // The end is forced, so the active nodes now are those at the paragraph's end.
        var end = -1
        for (i in 0 until actives) { val a = active[i]; if (end < 0 || nodeDemerits[a] < nodeDemerits[end]) end = a }
        var n = end
        while (n >= 0 && nodeCand[n] >= 0) { chosen.add(nodeCand[n]); n = nodePrev[n] }
        chosen.data.reverse(0, chosen.size)
        return true
    }

    /** A break found at candidate `cand` (-1: the paragraph's start), the line after it `room` px wide. */
    private fun node(cand: Int, prev: Int, cls: Int, run: Int, demerits: Double, room: Double): Int {
        val k = nodes
        if (k == nodeCand.size) {
            val m = k * 2
            nodeCand = nodeCand.copyOf(m); nodePrev = nodePrev.copyOf(m); nodeClass = nodeClass.copyOf(m); nodeRun = nodeRun.copyOf(m)
            nodeDemerits = nodeDemerits.copyOf(m); nodeReach = nodeReach.copyOf(m); nodeY = nodeY.copyOf(m); nodeZ = nodeZ.copyOf(m)
        }
        nodeCand[k] = cand; nodePrev[k] = prev; nodeClass[k] = cls; nodeRun[k] = run; nodeDemerits[k] = demerits
        if (cand < 0) { nodeReach[k] = room; nodeY[k] = 0.0; nodeZ[k] = 0.0 }
        else { nodeReach[k] = room + nextW[cand]; nodeY[k] = nextY[cand]; nodeZ[k] = nextZ[cand] }
        nodes = k + 1
        return k
    }

    companion object {
        /** [info] bits: every line must end here (a `<br>`, the paragraph's end); this is the paragraph's end; the line ends in a hyphen. */
        const val FORCED = 1
        const val FINAL = 2
        const val HYPHEN = 4

        /** Never more than this many lines in a row end in a hyphen, but inside a word too long for two lines. */
        const val MOST_HYPHENS = 2

        /** A line's cost for ending in a hyphen. */
        const val HYPHEN_PENALTY = 50.0

        /** Added when two lines in a row end in a hyphen, and when the last line is the end of a broken word. */
        const val HYPHENS_IN_A_ROW = 3000.0

        /** Added when a line's looseness class is two or more away from the line before's. */
        const val CLASS_JUMP = 100.0

        /** Added when the last line is one word narrower than [LONELY_PART] of the line. */
        const val LONELY = 2000.0
        const val LONELY_PART = 0.2

        /** How much a line may be over or under its room and still count as full, in px (as first fit allows). */
        private const val FIT = 0.01

        private const val TIGHT = 0
        private const val FAIR = 1
        private const val LOOSE = 2
        private const val VERY_LOOSE = 3
        private const val SLOTS = 4 * (MOST_HYPHENS + 1)
    }
}
