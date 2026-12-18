package libri.engine.util

import libri.engine.port.*

/**
 * Natural order for names: "page9.jpg" before "page10.jpg". Letters compare by code point after lower-casing, whatever
 * the locale; a run of digits by its value, as text, so any length works. Ties are broken by leading zeros ("1" before
 * "01"), then by case, so the answer is 0 only for the same text.
 */
object NaturalOrder : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        if (a == b) return 0
        val x = a.lowercase()
        val y = b.lowercase()
        var i = 0
        var j = 0
        var zeros = 0 // the first difference in leading zeros, used only if all else is equal
        while (i < x.length && j < y.length) {
            val cx = x.codePointAt(i)
            val cy = y.codePointAt(j)
            if (isDigit(cx) && isDigit(cy)) {
                val startX = pastZeros(x, i)
                val startY = pastZeros(y, j)
                val endX = pastDigits(x, startX)
                val endY = pastDigits(y, startY)
                val lengthX = endX - startX
                val lengthY = endY - startY
                if (lengthX != lengthY) return if (lengthX < lengthY) -1 else 1
                for (k in 0 until lengthX) {
                    val dx = x[startX + k]
                    val dy = y[startY + k]
                    if (dx != dy) return if (dx < dy) -1 else 1
                }
                if (zeros == 0) zeros = Integer.signum((startX - i) - (startY - j))
                i = endX
                j = endY
                continue
            }
            if (cx != cy) return if (cx < cy) -1 else 1
            val width = if (cx > 0xFFFF) 2 else 1
            i += width
            j += width
        }
        val restX = x.length - i
        val restY = y.length - j
        if (restX != restY) return if (restX < restY) -1 else 1 // a prefix sorts first
        if (zeros != 0) return zeros
        return if (a < b) -1 else 1
    }

    private fun isDigit(code: Int): Boolean = code in 0x30..0x39

    private fun pastZeros(s: String, from: Int): Int {
        var i = from
        while (i < s.length && s[i] == '0') i++
        return i
    }

    private fun pastDigits(s: String, from: Int): Int {
        var i = from
        while (i < s.length && s[i] in '0'..'9') i++
        return i
    }
}
