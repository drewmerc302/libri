package libri.engine.cache

import libri.engine.port.*

import libri.engine.layout.ChapterLayout

/**
 * Where every page of a book starts, for one page size and type setting: exact page numbers, and any page can be laid
 * out alone from the paragraph it starts in. Filled chapter by chapter in the background and saved.
 *
 * A page start is a paragraph of its chapter and how many rows of that paragraph came before.
 */
class PageIndex(val chapterCount: Int, val specKey: String) {
    private val pages = IntArray(chapterCount) { -1 }
    private val starts = arrayOfNulls<IntArray>(chapterCount)

    /** How many chapters are indexed so far. */
    var known = 0
        private set

    val complete: Boolean get() = known == chapterCount

    fun set(chapter: Int, l: ChapterLayout) = set(chapter, startsOf(l))

    /** Records a chapter by its page starts, as [startsOf] gives them. */
    fun set(chapter: Int, pageStarts: IntArray) {
        if (pages[chapter] < 0) known++
        pages[chapter] = pageStarts.size / 2
        starts[chapter] = pageStarts
    }

    /** Pages in a chapter, or -1 while it is not indexed. */
    fun pagesIn(chapter: Int): Int = pages[chapter]

    /** A chapter's page starts as recorded ([startsOf]), or null while it is not indexed. */
    fun startsIn(chapter: Int): IntArray? = starts[chapter]

    /** The paragraph page `page` of `chapter` starts in. */
    fun paragraphOf(chapter: Int, page: Int): Int = starts[chapter]!![page * 2]

    /** How many rows of that paragraph are on earlier pages. */
    fun rowsBefore(chapter: Int, page: Int): Int = starts[chapter]!![page * 2 + 1]

    /** The whole book's page count, or -1 while any chapter is not indexed. */
    val total: Int get() = if (complete) pages.sum() else -1

    /** The book-wide number (from 0) of a chapter's page, or -1 while an earlier chapter is not indexed. */
    fun pageNumber(chapter: Int, page: Int): Int {
        var n = 0
        for (c in 0 until chapter) {
            if (pages[c] < 0) return -1
            n += pages[c]
        }
        return n + page
    }

    /** The chapter and page for a book-wide page number, as chapter × 2^32 + page; -1 when out of range or not yet known. */
    fun locate(bookPage: Int): Long {
        var left = bookPage
        for (c in 0 until chapterCount) {
            if (pages[c] < 0) return -1
            if (left < pages[c]) return (c.toLong() shl 32) or left.toLong()
            left -= pages[c]
        }
        return -1
    }

    /** The index as bytes, for the engine's disk cache. */
    fun write(): ByteArray {
        var size = 12
        for (c in 0 until chapterCount) size += 4 + (starts[c]?.size ?: 0) * 4
        val out = ByteBuffer.allocate(size)
        out.putInt(MAGIC).putInt(VERSION).putInt(chapterCount)
        for (c in 0 until chapterCount) {
            out.putInt(pages[c])
            starts[c]?.let { for (v in it) out.putInt(v) }
        }
        return out.array()
    }

    companion object {
        /** Where each page of a fully laid out chapter starts: its paragraph and the rows of it before, two numbers a page. */
        fun startsOf(l: ChapterLayout): IntArray {
            require(l.complete) { "only a complete layout can be indexed" }
            val s = IntArray(l.pageCount * 2)
            for (p in 0 until l.pageCount) {
                val row = l.pageRow[p]
                val paragraph = l.rowParagraph[row]
                var rowsBefore = 0
                var r = row - 1
                while (r >= 0 && l.rowParagraph[r] == paragraph) { rowsBefore++; r-- }
                s[p * 2] = paragraph
                s[p * 2 + 1] = rowsBefore
            }
            return s
        }

        private const val MAGIC = 0x4C504749 // "LPGI"
        private const val VERSION = 1

        /** Reads what [write] wrote; null when the bytes are not an index for this many chapters. */
        fun read(bytes: ByteArray, chapterCount: Int, specKey: String): PageIndex? {
            if (bytes.size < 12) return null
            val b = ByteBuffer.wrap(bytes)
            if (b.getInt() != MAGIC || b.getInt() != VERSION || b.getInt() != chapterCount) return null
            val index = PageIndex(chapterCount, specKey)
            for (c in 0 until chapterCount) {
                if (b.remaining() < 4) return null
                val n = b.getInt()
                if (n < -1 || n > 1_000_000 || (n > 0 && b.remaining() < n * 8)) return null
                if (n >= 0) {
                    index.pages[c] = n
                    index.starts[c] = IntArray(n * 2) { b.getInt() }
                    index.known++
                }
            }
            return index
        }
    }
}

/** The engine's disk cache: only things the engine computed and can compute again. Thrown away for a book whose file changed. */
interface MadeStore {
    fun get(kind: String, key: String): ByteArray?
    fun put(kind: String, key: String, bytes: ByteArray)

    /** Drops everything made for one book (its file changed, or it left the library). */
    fun drop(bookId: String)
}
