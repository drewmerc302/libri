package libri.core.stats

import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt
import libri.core.port.*
import libri.engine.port.*

/*
 * The Wall as a mosaic: big and small covers fitted over the whole box, each at its own shape, none cropped, one gap
 * between any two.
 *
 * The box is cut in two, side by side or stacked, and each part again, down to single covers: a tree of cuts. A part's
 * width is always `alpha * height + beta` (side by side add up with a gap; stacked share one width), so the covers'
 * shapes fix every size exactly. Many trees are tried, each cutting the covers in two by weight with small seeded random
 * changes (the same covers always give the same wall); the one that fills the box best with every cover near its share
 * wins. Covers of one shape then trade boxes, so the better rated never stands smaller.
 */

private const val MOSAIC_TRIES = 300

/**
 * A cover's area by its stars against an unrated cover's 1 (five stars 4.5), evened out as the covers grow in number so
 * the small ones still read.
 */
fun mosaicWeight(stars: Double, count: Int): Double {
    val base = when {
        stars >= 5.0 -> 4.5
        stars >= 4.5 -> 3.2
        stars >= 4.0 -> 2.2
        stars >= 3.5 -> 1.5
        else -> 1.0
    }
    val even = when {
        count <= 24 -> 1.0
        count <= 40 -> 0.75
        count <= 70 -> 0.5
        else -> 0.3
    }
    return base.pow(even)
}

/** Xorshift: the same numbers everywhere for one seed. */
private class MadeRandom(seed: Long) {
    private var s = (seed * 2862933555777941757L + 3037000493L).let { if (it == 0L) 88172645463325252L else it }

    /** In [0, 1). */
    fun next(): Double {
        s = s xor (s shl 13)
        s = s xor (s ushr 7)
        s = s xor (s shl 17)
        return (s ushr 11).toDouble() / (1L shl 53).toDouble()
    }

    fun below(n: Int): Int = (next() * n).toInt().coerceIn(0, maxOf(0, n - 1))

    fun between(a: Double, b: Double): Double = a + (b - a) * next()
}

/** One tree of cuts over `n` covers, in flat arrays: a node is a cover (a leaf) or a cut with two parts. */
private class Cuts(n: Int) {
    val side = BooleanArray(2 * n)
    val first = IntArray(2 * n)
    val second = IntArray(2 * n)
    /** A leaf's cover (its place in the list given); -1 for a cut. */
    val cover = IntArray(2 * n)
    val alpha = DoubleArray(2 * n)
    val beta = DoubleArray(2 * n)
    var size = 0
}

/** Each cover's box (by its place in the list given), and the narrowest. */
private class Mosaic(val item: IntArray, val x: DoubleArray, val y: DoubleArray, val w: DoubleArray, val h: DoubleArray, val smallest: Double, val score: Double)

/** The best tree found, centered in the box when its own shape leaves room at two sides. */
private fun mosaic(tall: DoubleArray, weight: DoubleArray, width: Double, height: Double, gap: Double): Mosaic {
    val n = tall.size
    val random = MadeRandom(n.toLong() * 1000 + 7)
    var best: Mosaic? = null
    val order = IntArray(n)
    val cuts = Cuts(n)
    val leafX = DoubleArray(n)
    val leafY = DoubleArray(n)
    val leafW = DoubleArray(n)
    val leafH = DoubleArray(n)
    val leafItem = IntArray(n)
    val total = weight.sum()

    /** Cuts `order[from until to]`, planned for a box `bw` by `bh`. */
    fun build(from: Int, to: Int, bw: Double, bh: Double, loose: Double): Int {
        val node = cuts.size++
        if (to - from == 1) {
            val i = order[from]
            cuts.cover[node] = i
            cuts.alpha[node] = 1.0 / tall[i]
            cuts.beta[node] = 0.0
            return node
        }
        var sum = 0.0
        var wide = 0.0
        for (k in from until to) { sum += weight[order[k]]; wide += weight[order[k]] / tall[order[k]] }
        // Side by side when the box is wider than its covers' own shape, give or take.
        val side = bw / bh > wide / sum * Math.exp(random.between(-loose, loose))
        val half = sum * random.between(0.5 - loose / 2, 0.5 + loose / 2)
        var acc = 0.0
        var cut = from + 1
        var nearest = Double.MAX_VALUE
        var accAtCut = 0.0
        for (k in from + 1 until to) {
            acc += weight[order[k - 1]]
            val d = Math.abs(acc - half)
            if (d < nearest) { nearest = d; cut = k; accAtCut = acc }
        }
        val share = accAtCut / sum
        val a: Int
        val b: Int
        if (side) {
            a = build(from, cut, bw * share, bh, loose)
            b = build(cut, to, bw * (1 - share), bh, loose)
            cuts.alpha[node] = cuts.alpha[a] + cuts.alpha[b]
            cuts.beta[node] = cuts.beta[a] + cuts.beta[b] + gap
        } else {
            a = build(from, cut, bw, bh * share, loose)
            b = build(cut, to, bw, bh * (1 - share), loose)
            val alpha = 1.0 / (1.0 / cuts.alpha[a] + 1.0 / cuts.alpha[b])
            cuts.alpha[node] = alpha
            cuts.beta[node] = alpha * (cuts.beta[a] / cuts.alpha[a] + cuts.beta[b] / cuts.alpha[b] - gap)
        }
        cuts.cover[node] = -1
        cuts.side[node] = side
        cuts.first[node] = a
        cuts.second[node] = b
        return node
    }

    var leaves = 0
    fun place(node: Int, x: Double, y: Double, h: Double) {
        val w = cuts.alpha[node] * h + cuts.beta[node]
        if (cuts.cover[node] >= 0) {
            leafItem[leaves] = cuts.cover[node]
            leafX[leaves] = x; leafY[leaves] = y; leafW[leaves] = w; leafH[leaves] = h
            leaves++
            return
        }
        val a = cuts.first[node]
        val b = cuts.second[node]
        if (cuts.side[node]) {
            val wa = cuts.alpha[a] * h + cuts.beta[a]
            place(a, x, y, h)
            place(b, x + wa + gap, y, h)
        } else {
            val ha = (w - cuts.beta[a]) / cuts.alpha[a]
            place(a, x, y, ha)
            place(b, x, y + ha + gap, h - ha - gap)
        }
    }

    val heavy = (0 until n).filter { weight[it] > 1.0 }
    val light = (0 until n).filter { weight[it] <= 1.0 }
    for (t in 0 until MOSAIC_TRIES) {
        val loose = 0.05 + 0.5 * t / MOSAIC_TRIES
        spread(heavy, light, random, order)
        cuts.size = 0
        val root = build(0, n, width, height, loose)
        var h = (width - cuts.beta[root]) / cuts.alpha[root]
        if (h > height) h = height
        val w = cuts.alpha[root] * h + cuts.beta[root]
        if (h <= 0 || w <= 0) continue
        leaves = 0
        place(root, (width - w) / 2, (height - h) / 2, h)
        // Covers of one shape trade boxes (no box changes): the biggest boxes to the heaviest, the earlier of two alike.
        val slots = (0 until n).sortedWith(compareBy<Int> { tall[leafItem[it]] }.thenByDescending { leafW[it] * leafH[it] })
        val items = (0 until n).map { leafItem[it] }.sortedWith(compareBy<Int> { tall[it] }.thenByDescending { weight[it] }.thenBy { it })
        for (k in 0 until n) leafItem[slots[k]] = items[k]
        var area = 0.0
        var smallest = Double.MAX_VALUE
        for (k in 0 until n) { area += leafW[k] * leafH[k]; if (leafW[k] < smallest) smallest = leafW[k] }
        if (leafH.take(n).any { it <= 0 } || smallest <= 0) continue
        // How far each cover stands from its share of the room.
        var off = 0.0
        for (k in 0 until n) off += ln((leafW[k] * leafH[k] / area) / (weight[leafItem[k]] / total)).let { it * it }
        off = sqrt(off / n)
        // A lighter cover standing bigger than a heavier one, by how much.
        val byWeight = (0 until n).sortedBy { weight[leafItem[it]] }
        var wrong = 0.0
        var top = 0.0
        var k = 0
        while (k < n) {
            var j = k
            var least = Double.MAX_VALUE
            var most = 0.0
            while (j < n && weight[leafItem[byWeight[j]]] == weight[leafItem[byWeight[k]]]) {
                val a = leafW[byWeight[j]] * leafH[byWeight[j]]
                if (a < least) least = a
                if (a > most) most = a
                j++
            }
            if (top > least) wrong += ln(top / least)
            if (most > top) top = most
            k = j
        }
        val fill = w * h / (width * height)
        val score = fill - 0.45 * off - 0.25 * wrong - (if (smallest < MIN_COVER) 0.02 * (MIN_COVER - smallest) else 0.0)
        if (best == null || score > best.score) best = Mosaic(leafItem.copyOf(n), leafX.copyOf(n), leafY.copyOf(n), leafW.copyOf(n), leafH.copyOf(n), smallest, score)
    }
    return best ?: Mosaic(IntArray(0), DoubleArray(0), DoubleArray(0), DoubleArray(0), DoubleArray(0), 0.0, 0.0)
}

/** The covers in an order for cutting: the heavy ones dealt out among the light ones, so big covers stand apart. */
private fun spread(heavy: List<Int>, light: List<Int>, random: MadeRandom, into: IntArray) {
    val h = heavy.toIntArray()
    val l = light.toIntArray()
    shuffle(h, random)
    shuffle(l, random)
    var at = 0
    var s = 0
    val each = if (h.isEmpty()) 0.0 else l.size.toDouble() / h.size
    var due = 0.0
    for (b in h) {
        due += each
        val until = minOf(l.size, Math.round(due).toInt())
        val before = if (until > s) s + random.below(until - s + 1) else s
        while (s < before) into[at++] = l[s++]
        into[at++] = b
        while (s < until) into[at++] = l[s++]
    }
    while (s < l.size) into[at++] = l[s++]
}

private fun shuffle(a: IntArray, random: MadeRandom) {
    for (i in a.size - 1 downTo 1) {
        val j = random.below(i + 1)
        val t = a[i]; a[i] = a[j]; a[j] = t
    }
}

/**
 * The Wall's covers as a mosaic: `tall[i]` each cover's height per unit of width, `stars[i]` its rating (0 unrated).
 * When the smallest cover would not read, the favorites give up their extra room, by half and then all of it. Null when
 * even then a cover is too small: the Wall then stands in rows (wallLayout).
 */
fun wallMosaic(tall: List<Double>, stars: List<Double>, width: Double, height: Double, gap: Double = 4.0): WallLayout? {
    val count = tall.size
    if (count == 0 || width <= 0 || height <= 0) return WallLayout(emptyList(), 0, null)
    val shapes = DoubleArray(count) { tall[it] }
    for (even in doubleArrayOf(1.0, 0.5, 0.0)) {
        val made = mosaic(shapes, DoubleArray(count) { mosaicWeight(stars.getOrElse(it) { 0.0 }, count).pow(even) }, width, height, gap)
        if (made.smallest >= MIN_COVER || (count == 1 && made.item.isNotEmpty())) {
            return WallLayout(made.item.indices.map { WallTile(made.item[it], made.x[it], made.y[it], made.w[it], made.h[it]) }, 0, null)
        }
    }
    return null
}
