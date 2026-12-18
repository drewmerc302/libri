package libri.engine.render

import libri.engine.port.*
import kotlin.jvm.JvmField

import libri.engine.util.grown

/**
 * What to draw for one page, as plain data: runs of glyphs (one face, size and color each), pictures and rules. Built
 * off the main thread; drawing it does no text work. Positions are in CSS px from the page's top left.
 */
class DisplayList {
    @JvmField var runCount = 0
    @JvmField var runFace = IntArray(16)
    @JvmField var runSize = FloatArray(16)

    /** ARGB, or 0 for the page's own text color. */
    @JvmField var runColor = IntArray(16)
    @JvmField var runStart = IntArray(16)
    @JvmField var runLength = IntArray(16)

    @JvmField var glyphCount = 0
    @JvmField var glyphIds = IntArray(2048)

    /** x and y of each glyph, side by side (x0, y0, x1, y1, …): the form Android's drawGlyphs takes as it is. */
    @JvmField var glyphPositions = FloatArray(4096)

    @JvmField var pictureCount = 0

    /** The element of each picture (the book resolves it to a file), and its rectangle: left, top, right, bottom. */
    @JvmField var pictureNode = IntArray(4)
    @JvmField var pictureRect = FloatArray(16)

    /** Filled rectangles: underlines, lines through, horizontal rules. Left, top, right, bottom each. */
    @JvmField var ruleCount = 0
    @JvmField var ruleRect = FloatArray(16)

    /** ARGB, or 0 for the page's own text color. */
    @JvmField var ruleColor = IntArray(4)

    fun clear() { runCount = 0; glyphCount = 0; pictureCount = 0; ruleCount = 0 }

    /** Starts a run unless the last one has this face, size and color already. */
    fun run(face: Int, size: Float, color: Int) {
        val last = runCount - 1
        if (last >= 0 && runFace[last] == face && runSize[last] == size && runColor[last] == color) return
        runFace = runFace.grown(runCount + 1); runSize = runSize.grown(runCount + 1); runColor = runColor.grown(runCount + 1)
        runStart = runStart.grown(runCount + 1); runLength = runLength.grown(runCount + 1)
        runFace[runCount] = face; runSize[runCount] = size; runColor[runCount] = color
        runStart[runCount] = glyphCount; runLength[runCount] = 0
        runCount++
    }

    /** Adds a glyph to the run started last. */
    fun glyph(id: Int, x: Float, y: Float) {
        if (glyphCount == glyphIds.size) {
            glyphIds = glyphIds.copyOf(glyphCount * 2)
            glyphPositions = glyphPositions.copyOf(glyphCount * 4)
        }
        glyphIds[glyphCount] = id
        glyphPositions[glyphCount * 2] = x
        glyphPositions[glyphCount * 2 + 1] = y
        glyphCount++
        runLength[runCount - 1]++
    }

    fun picture(node: Int, left: Float, top: Float, right: Float, bottom: Float) {
        pictureNode = pictureNode.grown(pictureCount + 1)
        pictureRect = pictureRect.grown(pictureCount * 4 + 4)
        pictureNode[pictureCount] = node
        pictureRect[pictureCount * 4] = left; pictureRect[pictureCount * 4 + 1] = top
        pictureRect[pictureCount * 4 + 2] = right; pictureRect[pictureCount * 4 + 3] = bottom
        pictureCount++
    }

    fun rule(left: Float, top: Float, right: Float, bottom: Float, color: Int) {
        ruleColor = ruleColor.grown(ruleCount + 1)
        ruleRect = ruleRect.grown(ruleCount * 4 + 4)
        ruleColor[ruleCount] = color
        ruleRect[ruleCount * 4] = left; ruleRect[ruleCount * 4 + 1] = top
        ruleRect[ruleCount * 4 + 2] = right; ruleRect[ruleCount * 4 + 3] = bottom
        ruleCount++
    }

    /** Draws everything with `pen`: pictures, then rules, then the text over them. */
    fun draw(pen: Pen) {
        for (p in 0 until pictureCount) pen.picture(pictureNode[p], pictureRect[p * 4], pictureRect[p * 4 + 1], pictureRect[p * 4 + 2], pictureRect[p * 4 + 3])
        for (r in 0 until ruleCount) pen.rule(ruleRect[r * 4], ruleRect[r * 4 + 1], ruleRect[r * 4 + 2], ruleRect[r * 4 + 3], ruleColor[r])
        for (r in 0 until runCount) pen.glyphs(runFace[r], runSize[r], runColor[r], glyphIds, glyphPositions, runStart[r], runLength[r])
    }
}

/** What draws a [DisplayList]: Android's canvas in the app, Java's in the desk tool, a counter in tests. */
interface Pen {
    /** Draws `count` glyphs of `face` at `size` px from index `start` of `ids` and `positions`. `color` 0 is the page's text color. */
    fun glyphs(face: Int, size: Float, color: Int, ids: IntArray, positions: FloatArray, start: Int, count: Int)

    fun picture(node: Int, left: Float, top: Float, right: Float, bottom: Float)

    /** Fills a rectangle: an underline, a line through, a rule. `color` 0 is the page's text color. */
    fun rule(left: Float, top: Float, right: Float, bottom: Float, color: Int) {}
}
