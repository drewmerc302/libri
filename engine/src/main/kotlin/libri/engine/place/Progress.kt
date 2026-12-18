package libri.engine.place

import libri.engine.port.*

import libri.engine.book.TextBook

/**
 * How far through a book a place is, 0 to 1, counted in the stored size of the chapters before it: known without a
 * layout, and unmoved by the type size. Chapters outside the reading order count nothing.
 */
class Progress(sizes: DoubleArray) {
    constructor(book: TextBook) : this(DoubleArray(book.chapterCount) { if (book.chapterIsLinear(it)) book.chapterSize(it).toDouble() else 0.0 })

    private val before: DoubleArray
    private val size: DoubleArray
    private val total: Double

    init {
        val n = sizes.size
        before = DoubleArray(n)
        size = DoubleArray(n)
        var sum = 0.0
        for (i in 0 until n) {
            before[i] = sum
            size[i] = sizes[i]
            sum += size[i]
        }
        total = sum
    }

    /** The fraction for a spot `within` (0 to 1) chapter `chapter`. */
    fun fraction(chapter: Int, within: Double): Double =
        if (total <= 0.0) 0.0 else ((before[chapter] + within.coerceIn(0.0, 1.0) * size[chapter]) / total).coerceIn(0.0, 1.0)

    /** The chapter holding a fraction of the book. */
    fun chapterAt(fraction: Double): Int {
        val target = fraction.coerceIn(0.0, 1.0) * total
        var chapter = 0
        // A hair of slack: (before / total) * total can come out just under `before` in doubles.
        val slack = total * 1e-12
        for (i in before.indices) if (size[i] > 0.0 && before[i] <= target + slack) chapter = i
        return chapter
    }

    /** How far into its chapter (0 to 1) a fraction of the book falls. */
    fun within(fraction: Double, chapter: Int): Double =
        if (size[chapter] <= 0.0) 0.0 else ((fraction.coerceIn(0.0, 1.0) * total - before[chapter]) / size[chapter]).coerceIn(0.0, 1.0)
}
