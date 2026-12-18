package libri.engine.layout

import libri.engine.port.*

import libri.engine.css.Key

/** A list item's number as its marker shows it: `3.`, `03.`, `c.`, `C.`, `iii.`, `III.`, `γ.`. */
internal object ListNumbers {
    /** Writes the marker for `number` in list type `type` into `into`; returns how many chars. */
    fun write(type: Int, number: Int, into: CharArray): Int {
        var n = when (type) {
            Key.LOWER_ALPHA, Key.UPPER_ALPHA -> if (number >= 1) alpha(number, type == Key.UPPER_ALPHA, into) else decimal(number, into)
            Key.LOWER_ROMAN, Key.UPPER_ROMAN -> if (number in 1..3999) roman(number, type == Key.UPPER_ROMAN, into) else decimal(number, into)
            Key.LOWER_GREEK -> if (number >= 1) greek(number, into) else decimal(number, into)
            Key.LEADING_ZERO -> if (number in 0..9) { into[0] = '0'; into[1] = '0' + number; 2 } else decimal(number, into)
            else -> decimal(number, into)
        }
        into[n++] = '.'
        return n
    }

    private fun decimal(number: Int, into: CharArray): Int {
        var n = 0
        var v = number
        if (v < 0) { into[n++] = '-'; v = -v }
        val start = n
        do { into[n++] = '0' + v % 10; v /= 10 } while (v > 0)
        into.reverse(start, n)
        return n
    }

    /** a … z, then aa, ab …: counting with letters and no zero. */
    private fun alpha(number: Int, upper: Boolean, into: CharArray): Int {
        var n = 0
        var v = number
        while (v > 0 && n < 8) { v--; into[n++] = (if (upper) 'A' else 'a') + v % 26; v /= 26 }
        into.reverse(0, n)
        return n
    }

    /** α … ω (24 letters, the final sigma left out), then αα, αβ …. */
    private fun greek(number: Int, into: CharArray): Int {
        var n = 0
        var v = number
        while (v > 0 && n < 8) { v--; into[n++] = GREEK[v % 24]; v /= 24 }
        into.reverse(0, n)
        return n
    }

    private fun roman(number: Int, upper: Boolean, into: CharArray): Int {
        var n = 0
        var v = number
        for (k in VALUES.indices) {
            while (v >= VALUES[k]) {
                for (c in SYMBOLS[k]) into[n++] = if (upper) c else c.lowercaseChar()
                v -= VALUES[k]
            }
        }
        return n
    }

    private val GREEK = "αβγδεζηθικλμνξοπρστυφχψω".toCharArray()
    private val VALUES = intArrayOf(1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1)
    private val SYMBOLS = arrayOf("M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I")
}
