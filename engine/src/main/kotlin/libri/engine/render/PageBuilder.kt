package libri.engine.render

import libri.engine.port.*

import libri.engine.css.Style
import libri.engine.layout.Bidi
import libri.engine.layout.ChapterLayout
import libri.engine.text.WordCache

/** Turns one page of a laid-out chapter into a [DisplayList]: every glyph placed, nothing left to measure. */
object PageBuilder {
    /** Where the lines drawn with text sit and how thick they are, in em of the text. */
    private const val UNDERLINE_BELOW = 0.12f
    private const val LINE_THROUGH_ABOVE = 0.3f
    private const val LINE_THICKNESS = 0.06f

    /** Builds page `page` of `l` into `into`, the page's text area starting at (`left`, `top`). */
    fun build(l: ChapterLayout, words: WordCache, page: Int, left: Float, top: Float, into: DisplayList) {
        into.clear()
        if (page < 0 || page >= l.pageCount) return
        rows(l, words, l.pageRow[page], l.pageRow[page + 1], left, top, into)
    }

    /** Adds rows `firstRow` until `endRow` of `l` to `into`, the first row's top at `top` (a page's rows; focus mode's paragraph). */
    fun rows(l: ChapterLayout, words: WordCache, firstRow: Int, endRow: Int, left: Float, top: Float, into: DisplayList) {
        if (firstRow >= endRow) return
        val pageTop = l.rowY[firstRow]
        var mark = firstMark(l, firstRow)
        for (row in firstRow until endRow) {
            val y = top + l.rowY[row] - pageTop
            val flags = l.rowFlags[row]
            // A scene break with nothing after it on the page (at its foot, or the chapter's end) is not drawn.
            if (flags and ChapterLayout.SCENE != 0 && (row + 1 until endRow).all { l.rowFlags[it] and ChapterLayout.SCENE != 0 }) {
                while (mark < l.markCount && l.markRow[mark] == row) mark++
                continue
            }
            if (flags and ChapterLayout.BOX != 0) {
                val x = left + l.rowX[row]
                if (flags and ChapterLayout.RULE != 0) {
                    val h = l.rowHeight[row]
                    if (flags and ChapterLayout.DOUBLE != 0) {
                        // Two lines, each a third of the border, a third apart.
                        val line = h / 3f
                        into.rule(x, y, x + l.rowWidth[row], y + line, l.rowColor[row])
                        into.rule(x, y + h - line, x + l.rowWidth[row], y + h, l.rowColor[row])
                    } else into.rule(x, y, x + l.rowWidth[row], y + h, l.rowColor[row])
                }
                else into.picture(l.rowNode[row], x, y, x + l.rowWidth[row], y + l.rowHeight[row])
                continue
            }
            val base = top + l.rowBase[row] - pageTop
            while (mark < l.markCount && l.markRow[mark] == row) {
                placeWord(words, l.markWord[mark], l.markFace[mark], l.markSize[mark], l.markColor[mark], left + l.markX[mark], base, 0f, into)
                mark++
            }
            text(l, words, row, left + l.rowX[row], base, into)
        }
    }

    // Where the words of a bidi row stand ([Bidi.positions]); one array per thread, reused.
    private val placedBy = perThread { FloatArray(64) }

    /** One row's words, with their underlines and lines through. */
    private fun text(l: ChapterLayout, words: WordCache, row: Int, rowX: Float, base: Float, into: DisplayList) {
        val stretch = l.rowStretch[row]
        var x = rowX
        val bidi = l.rowFlags[row] and ChapterLayout.BIDI != 0
        var placed = placedBy.get()
        if (bidi) { placed = Bidi.positions(l, words, row, placed); placedBy.set(placed) }
        val s0 = l.rowSeg0[row]
        // The line being drawn under (or through) a run of words, extended word by word while they share it.
        var lines = 0
        var lineLeft = 0f
        var lineRight = 0f
        var lineBase = 0f
        var lineSize = 0f
        var lineColor = 0
        for (s in l.rowSeg0[row] until l.rowSeg1[row]) {
            val word = l.segWord[s]
            val decor = l.segDecor[s].toInt()
            if (bidi) x = rowX + placed[s - s0]
            if (word >= 0) {
                val size = l.segSize[s]
                val color = l.segColor[s]
                val wordBase = base + l.segShift[s]
                val w = placeWord(words, word, l.segFace[s], size, color, x, wordBase, l.segSpacing[s], into)
                // A picture set in the line stands on the baseline.
                val picture = l.segPicture[s]
                if (picture > 0f) into.picture(l.segNode[s], x, wordBase - picture, x + w, wordBase)
                if (decor != lines || color != lineColor || wordBase != lineBase || (bidi && lines != 0 && x != lineRight)) {
                    if (lines != 0) drawLines(into, lines, lineLeft, lineRight, lineBase, lineSize, lineColor)
                    lines = decor; lineLeft = x; lineBase = wordBase; lineSize = size; lineColor = color
                }
                if (lines != 0) { lineRight = x + w; lineSize = maxOf(lineSize, size) }
                x += w
            } else if (decor != lines && lines != 0) {
                drawLines(into, lines, lineLeft, lineRight, lineBase, lineSize, lineColor)
                lines = 0
            }
            val space = l.segSpace[s]
            if (space > 0f) x += space + stretch
        }
        if (lines != 0) drawLines(into, lines, lineLeft, lineRight, lineBase, lineSize, lineColor)
    }

    /** Places a shaped word's glyphs with its left edge at `x` and its baseline at `base`; returns its width. */
    private fun placeWord(words: WordCache, word: Int, face: Int, size: Float, color: Int, x: Float, base: Float, spacing: Float, into: DisplayList): Float {
        var k = 0
        for (g in words.g0[word] until words.g1[word]) {
            // The glyph's own face, which is the word's unless the shaper fell back for this character.
            into.run(words.glyphFace[g], size, color)
            into.glyph(words.glyphId[g], x + words.glyphX[g] * size + spacing * k, base + words.glyphY[g] * size)
            k++
        }
        return words.advance[word] * size + spacing * k
    }

    private fun drawLines(into: DisplayList, lines: Int, left: Float, right: Float, base: Float, size: Float, color: Int) {
        val thickness = maxOf(0.5f, size * LINE_THICKNESS)
        if (lines and Style.UNDERLINE != 0) {
            val top = base + size * UNDERLINE_BELOW
            into.rule(left, top, right, top + thickness, color)
        }
        if (lines and Style.LINE_THROUGH != 0) {
            val top = base - size * LINE_THROUGH_ABOVE - thickness / 2f
            into.rule(left, top, right, top + thickness, color)
        }
    }

    /** The first list marker on row `row` or after it. */
    private fun firstMark(l: ChapterLayout, row: Int): Int {
        var lo = 0
        var hi = l.markCount
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (l.markRow[mid] < row) lo = mid + 1 else hi = mid
        }
        return lo
    }
}
