package libri.engine.book

import libri.engine.port.*

import libri.engine.layout.ChapterLayout
import libri.engine.util.FloatList

/* A laid-out page read from its rows: how far down it goes, where its rows start and end, its first and last nodes. */

/** The foot of page `page`'s last row, in the page's px from its first row's top; -1 for a page with no rows. */
internal fun bottomOf(l: ChapterLayout, page: Int): Float {
    if (page < 0 || page >= l.pageCount) return -1f
    val first = l.pageRow[page]
    val end = l.pageRow[page + 1]
    if (end <= first) return -1f
    var bottom = 0f
    for (row in first until end) bottom = maxOf(bottom, l.rowY[row] + l.rowHeight[row])
    return bottom - l.rowY[first]
}

/** Where each of the `count` rows [rowTopsOf] gave ends (of rows side by side, the lowest), from the page's first row's top. */
internal fun rowBottomsOf(l: ChapterLayout, page: Int, count: Int): FloatArray {
    val feet = FloatArray(count)
    if (count == 0) return feet
    val first = l.pageRow[page]
    var i = -1
    var lastTop = 0f
    for (row in first until l.pageRow[page + 1]) {
        val top = l.rowY[row] - l.rowY[first]
        val foot = top + l.rowHeight[row]
        if (i < 0 || top > lastTop + 0.5f) { i++; lastTop = top; feet[i] = foot } else if (foot > feet[i]) feet[i] = foot
    }
    return feet
}

/** The tops of page `page`'s rows from its first row's top, each once (rows side by side share one). */
internal fun rowTopsOf(l: ChapterLayout, page: Int): FloatArray {
    if (page < 0 || page >= l.pageCount) return FloatArray(0)
    val first = l.pageRow[page]
    val end = l.pageRow[page + 1]
    val tops = FloatList()
    for (row in first until end) {
        val top = l.rowY[row] - l.rowY[first]
        if (tops.size == 0 || top > tops[tops.size - 1] + 0.5f) tops.add(top)
    }
    return tops.data.copyOf(tops.size)
}

/** The first node a page draws: its first word's, or a picture's (rules and empty rows are passed over). */
internal fun firstNodeOn(l: ChapterLayout, page: Int): Int {
    val first = l.pageRow[page]
    for (row in first until l.pageRow[page + 1]) {
        if (l.rowSeg1[row] > l.rowSeg0[row]) return l.segNode[l.rowSeg0[row]]
        val flags = l.rowFlags[row]
        if (flags and ChapterLayout.BOX != 0 && flags and ChapterLayout.RULE == 0) return l.rowNode[row]
    }
    return l.rowNode[first]
}

internal fun lastNodeOn(l: ChapterLayout, page: Int): Int {
    var last = 0
    for (row in l.pageRow[page] until l.pageRow[page + 1]) {
        if (l.rowSeg1[row] > l.rowSeg0[row]) for (seg in l.rowSeg0[row] until l.rowSeg1[row]) last = maxOf(last, l.segNode[seg])
        else last = maxOf(last, l.rowNode[row])
    }
    return last
}
