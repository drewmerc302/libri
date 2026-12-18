package libri.core.reader

import libri.core.port.*
import libri.engine.port.*

/**
 * A highlight's place on a PDF page, which has no text tree for a CFI: the page's CFI, then the words' boxes as
 * fractions of the page, `epubcfi(/6/N)!pdf:l,t,r,b;l,t,r,b`. The boxes draw it; the page lists and counts it.
 */
object PdfMark {
    private const val MARK = "!pdf:"

    /** The place of words on page `page` (from 0), `boxes` four fractions of the page each: left, top, right, bottom. */
    fun place(page: Int, boxes: FloatArray): String {
        val out = StringBuilder("epubcfi(/6/").append((page + 1) * 2).append(')').append(MARK)
        for (i in 0 until boxes.size / 4) {
            if (i > 0) out.append(';')
            for (k in 0 until 4) {
                if (k > 0) out.append(',')
                out.append(round(boxes[i * 4 + k]))
            }
        }
        return out.toString()
    }

    /** The page a PDF highlight's place is on, or -1 when it is no such place. */
    fun pageOf(place: String): Int {
        if (!place.contains(MARK)) return -1
        val open = place.indexOf("/6/")
        if (!place.startsWith("epubcfi(") || open < 0) return -1
        var i = open + 3
        var n = 0
        while (i < place.length && place[i].isDigit()) { n = n * 10 + (place[i] - '0'); i++ }
        return if (n >= 2 && n % 2 == 0) n / 2 - 1 else -1
    }

    /** A PDF highlight's boxes, four fractions each; empty when the place has none or is not one. */
    fun boxesOf(place: String): FloatArray {
        val at = place.indexOf(MARK)
        if (at < 0) return FloatArray(0)
        val out = ArrayList<Float>()
        for (box in place.substring(at + MARK.length).split(';')) {
            val parts = box.split(',').mapNotNull { it.trim().toFloatOrNull() }
            if (parts.size != 4 || parts.any { it.isNaN() || it < -0.01f || it > 1.01f }) continue
            out.addAll(parts)
        }
        return out.toFloatArray()
    }

    /** Four decimals: a tenth of a point on a page a thousand points high, and a short place. */
    private fun round(v: Float): String {
        val r = Math.round(v.coerceIn(0f, 1f) * 10000) / 10000.0
        return if (r == Math.floor(r)) r.toLong().toString() else r.toString()
    }
}
