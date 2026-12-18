package libri.engine.layout

import libri.engine.port.*
import kotlin.jvm.JvmField

import libri.engine.text.BreakFinder
import libri.engine.util.grown
import libri.engine.xml.Dom

/**
 * One chapter laid out in flat arrays: a strip of rows, cut into pages. A row is a line of text (segments seg0 until
 * seg1) or a box; a segment is one shaped word with the space after it. Positions in CSS px from the strip's top left.
 */
class ChapterLayout {
    /** The chapter's tree this was laid out from: places and pictures here are its node numbers. */
    @JvmField var dom: Dom? = null

    @JvmField var rowCount = 0
    @JvmField var rowY = FloatArray(256)
    @JvmField var rowHeight = FloatArray(256)

    /** A text row's baseline, from the strip's top. */
    @JvmField var rowBase = FloatArray(256)
    @JvmField var rowX = FloatArray(256)

    /** Added to every space of a justified row; below 0 when the line's spaces were closed up a little. */
    @JvmField var rowStretch = FloatArray(256)
    @JvmField var rowSeg0 = IntArray(256)
    @JvmField var rowSeg1 = IntArray(256)
    @JvmField var rowFlags = IntArray(256)

    /** Which paragraph of the chapter the row belongs to (counted from 0 in reading order). */
    @JvmField var rowParagraph = IntArray(256)

    /** A box row's node (the picture's element, the rule's); a text row's block element. */
    @JvmField var rowNode = IntArray(256)

    /** A box row's width (its height is the row's). */
    @JvmField var rowWidth = FloatArray(256)

    /** A rule row's color as ARGB, 0 for the text's (a table's borders and cell backgrounds have their own). */
    @JvmField var rowColor = IntArray(256)

    @JvmField var segCount = 0
    @JvmField var segWord = IntArray(2048)
    @JvmField var segFace = IntArray(2048)
    @JvmField var segSize = FloatArray(2048)

    /** The space after the word, in px; 0 when none follows. */
    @JvmField var segSpace = FloatArray(2048)

    /** The word's color as ARGB, or 0 for the page's own text color (so a new theme needs no new layout). */
    @JvmField var segColor = IntArray(2048)
    @JvmField var segNode = IntArray(2048)
    @JvmField var segFrom = IntArray(2048)
    @JvmField var segTo = IntArray(2048)
    @JvmField var segBreak = ByteArray(2048)

    /** Letter spacing: px added after each of the word's glyphs, so its width is advance × size + spacing × glyphs. */
    @JvmField var segSpacing = FloatArray(2048)

    /** How far the word's baseline sits below the row's, in px (negative is up: a superscript). */
    @JvmField var segShift = FloatArray(2048)

    /** The lines drawn with the word (Style.UNDERLINE, Style.LINE_THROUGH). */
    @JvmField var segDecor = ByteArray(2048)

    /** 1 when the word runs right to left (its bidi level is odd), else 0. Read only on rows flagged BIDI. */
    @JvmField var segLevel = ByteArray(2048)

    /** A picture set in the line: its height in px, standing on the baseline (its width is its blank word's). 0 for a word. */
    @JvmField var segPicture = FloatArray(2048)

    /** List markers and scene-break marks, in row order: word markWord[i] at markSize[i] px, its left edge at markX[i]. */
    @JvmField var markCount = 0
    @JvmField var markRow = IntArray(16)
    @JvmField var markWord = IntArray(16)
    @JvmField var markFace = IntArray(16)
    @JvmField var markSize = FloatArray(16)
    @JvmField var markColor = IntArray(16)
    @JvmField var markX = FloatArray(16)

    /** Page p holds rows pageRow[p] until pageRow[p + 1]. */
    @JvmField var pageCount = 0
    @JvmField var pageRow = IntArray(64)

    @JvmField var height = 0f
    @JvmField var paragraphs = 0

    /** False when the layout was told to stop early (a first page shown before the rest is ready). */
    @JvmField var complete = true

    fun clear() {
        rowCount = 0; segCount = 0; markCount = 0; pageCount = 0; height = 0f; paragraphs = 0; complete = true; dom = null
    }

    fun addSeg(word: Int, face: Int, size: Float, space: Float, color: Int, node: Int, from: Int, to: Int, breakKind: Int, spacing: Float, shift: Float, decor: Int): Int {
        val i = segCount
        if (i == segWord.size) growSegs()
        segWord[i] = word; segFace[i] = face; segSize[i] = size; segSpace[i] = space; segColor[i] = color
        segNode[i] = node; segFrom[i] = from; segTo[i] = to; segBreak[i] = breakKind.toByte()
        segSpacing[i] = spacing; segShift[i] = shift; segDecor[i] = decor.toByte(); segLevel[i] = 0; segPicture[i] = 0f
        segCount = i + 1
        return i
    }

    /** Splits segment `i` in two, i + 1 a copy of it; only while no row holds a segment after i. */
    fun splitSeg(i: Int) {
        val n = segCount
        if (n == segWord.size) growSegs()
        val tail = n - i
        System.arraycopy(segWord, i, segWord, i + 1, tail); System.arraycopy(segFace, i, segFace, i + 1, tail)
        System.arraycopy(segSize, i, segSize, i + 1, tail); System.arraycopy(segSpace, i, segSpace, i + 1, tail)
        System.arraycopy(segColor, i, segColor, i + 1, tail); System.arraycopy(segNode, i, segNode, i + 1, tail)
        System.arraycopy(segFrom, i, segFrom, i + 1, tail); System.arraycopy(segTo, i, segTo, i + 1, tail)
        System.arraycopy(segBreak, i, segBreak, i + 1, tail); System.arraycopy(segSpacing, i, segSpacing, i + 1, tail)
        System.arraycopy(segShift, i, segShift, i + 1, tail); System.arraycopy(segDecor, i, segDecor, i + 1, tail)
        System.arraycopy(segLevel, i, segLevel, i + 1, tail); System.arraycopy(segPicture, i, segPicture, i + 1, tail)
        segCount = n + 1
    }

    private fun growSegs() {
        val n = segWord.size * 2
        segWord = segWord.copyOf(n); segFace = segFace.copyOf(n); segSize = segSize.copyOf(n); segSpace = segSpace.copyOf(n)
        segColor = segColor.copyOf(n); segNode = segNode.copyOf(n); segFrom = segFrom.copyOf(n); segTo = segTo.copyOf(n); segBreak = segBreak.copyOf(n)
        segSpacing = segSpacing.copyOf(n); segShift = segShift.copyOf(n); segDecor = segDecor.copyOf(n); segLevel = segLevel.copyOf(n)
        segPicture = segPicture.copyOf(n)
    }

    fun addRow(y: Float, height: Float, base: Float, x: Float, stretch: Float, seg0: Int, seg1: Int, flags: Int, paragraph: Int, node: Int, width: Float): Int {
        val i = rowCount
        if (i == rowY.size) {
            val n = i * 2
            rowY = rowY.copyOf(n); rowHeight = rowHeight.copyOf(n); rowBase = rowBase.copyOf(n); rowX = rowX.copyOf(n); rowStretch = rowStretch.copyOf(n)
            rowSeg0 = rowSeg0.copyOf(n); rowSeg1 = rowSeg1.copyOf(n); rowFlags = rowFlags.copyOf(n); rowParagraph = rowParagraph.copyOf(n)
            rowNode = rowNode.copyOf(n); rowWidth = rowWidth.copyOf(n); rowColor = rowColor.copyOf(n)
        }
        rowY[i] = y; rowHeight[i] = height; rowBase[i] = base; rowX[i] = x; rowStretch[i] = stretch
        rowSeg0[i] = seg0; rowSeg1[i] = seg1; rowFlags[i] = flags; rowParagraph[i] = paragraph; rowNode[i] = node; rowWidth[i] = width; rowColor[i] = 0
        rowCount = i + 1
        return i
    }

    /** Copies rows `r0` until `r1` of `from` here, `dy` px lower, as paragraph `paragraph`, flags masked by `keep` plus `add`. */
    fun copyRows(from: ChapterLayout, r0: Int, r1: Int, dy: Float, paragraph: Int, keep: Int, add: Int) {
        var mark = 0
        while (mark < from.markCount && from.markRow[mark] < r0) mark++
        for (r in r0 until r1) {
            val s0 = segCount
            for (s in from.rowSeg0[r] until from.rowSeg1[r]) {
                val k = addSeg(from.segWord[s], from.segFace[s], from.segSize[s], from.segSpace[s], from.segColor[s], from.segNode[s], from.segFrom[s], from.segTo[s],
                    from.segBreak[s].toInt(), from.segSpacing[s], from.segShift[s], from.segDecor[s].toInt())
                segLevel[k] = from.segLevel[s]; segPicture[k] = from.segPicture[s]
            }
            // Copied, a table's rows are one paragraph: a cell's last word ends with a line break, so cells' text does not run on.
            if (from.rowFlags[r] and LAST != 0 && segCount > s0) segBreak[segCount - 1] = BreakFinder.MUST.toByte()
            // A band's start or a forced break belongs to the first row copied alone.
            val added = if (r == r0) add else add and (BAND_START or BREAK_BEFORE).inv()
            val row = addRow(from.rowY[r] + dy, from.rowHeight[r], from.rowBase[r] + dy, from.rowX[r], from.rowStretch[r], s0, segCount,
                (from.rowFlags[r] and keep) or added, paragraph, from.rowNode[r], from.rowWidth[r])
            rowColor[row] = from.rowColor[r]
            while (mark < from.markCount && from.markRow[mark] == r) {
                addMark(row, from.markWord[mark], from.markFace[mark], from.markSize[mark], from.markColor[mark], from.markX[mark])
                mark++
            }
        }
    }

    fun addMark(row: Int, word: Int, face: Int, size: Float, color: Int, x: Float) {
        val i = markCount
        markRow = markRow.grown(i + 1); markWord = markWord.grown(i + 1); markFace = markFace.grown(i + 1)
        markSize = markSize.grown(i + 1); markColor = markColor.grown(i + 1); markX = markX.grown(i + 1)
        markRow[i] = row; markWord[i] = word; markFace[i] = face; markSize[i] = size; markColor[i] = color; markX[i] = x
        markCount = i + 1
    }

    fun addPage(firstRow: Int) {
        pageRow = pageRow.grown(pageCount + 2)
        pageRow[pageCount++] = firstRow
        pageRow[pageCount] = rowCount
    }

    fun pageOfRow(row: Int): Int {
        var lo = 0
        var hi = pageCount - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (pageRow[mid] <= row) lo = mid else hi = mid - 1
        }
        return lo
    }

    companion object {
        /** Row flags. */
        const val FIRST = 1
        const val LAST = 2
        const val BREAK_BEFORE = 4

        /** The row's last word ends in a hyphen the engine added: drawn, but not the book's text. */
        const val HYPHEN = 8
        const val BOX = 16
        const val KEEP_WITH_NEXT = 32

        /** With BOX: a rule (`<hr>`, a border, a cell's background), a rectangle the row's size in [rowColor]. */
        const val RULE = 64

        /** The row's words run right to left: its start is at its right edge. */
        const val RTL = 128

        /** Its words are not all one way: they are placed by [Bidi.positions]. */
        const val BIDI = 256

        /** Part of a table row, its rows side by side: a page is never cut inside one. BAND_START marks each one's first row. */
        const val BAND = 512
        const val BAND_START = 1024

        /** A RULE row drawn as two lines, a third of its height each (a `double` border). */
        const val DOUBLE = 2048

        /** Libri's scene break: never opens a page, and not drawn at a page's foot (a page break is a break already). */
        const val SCENE = 4096
    }
}
