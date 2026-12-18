package libri.engine.port.unicode

/**
 * java.lang.Character's classification for every code point, from the generated [UnicodeTables]. Used where the platform
 * has no Java: its answers equal Character.getType, isLetterOrDigit, isLowerCase, digit and toLowerCase on the JDK that
 * generated the tables (UnicodeBidi's sibling; parity is tested over all of 0..0x10FFFF).
 */
internal object UnicodeData {
    private const val UPPERCASE_LETTER = 1
    private const val LOWERCASE_LETTER = 2
    private const val OTHER_LETTER = 5
    private const val DECIMAL_DIGIT_NUMBER = 9
    private const val LOWER_FLAG = 32

    private val ranges = UnicodeTables.TYPE_RANGES

    /** Type and lower-case flag of each BMP char, expanded once from the ranges (64 KB), so the common case is one load. */
    private val bmp: ByteArray = ByteArray(0x10000).also { t ->
        for (r in ranges.indices) {
            val from = ranges[r] ushr 6
            if (from >= 0x10000) break
            val to = if (r + 1 < ranges.size) minOf(0x10000, ranges[r + 1] ushr 6) else 0x10000
            t.fill((ranges[r] and 63).toByte(), from, to)
        }
    }

    private fun packed(cp: Int): Int {
        if (cp < 0 || cp > 0x10FFFF) return 0
        if (cp < 0x10000) return bmp[cp].toInt()
        var lo = 0
        var hi = ranges.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if ((ranges[mid] ushr 6) <= cp) lo = mid else hi = mid - 1
        }
        return ranges[lo] and 63
    }

    /** Character.getType(cp); 0 (UNASSIGNED) outside the code space. */
    fun type(cp: Int): Int = packed(cp) and 31

    fun isLetterOrDigit(cp: Int): Boolean {
        val t = type(cp)
        return t in UPPERCASE_LETTER..OTHER_LETTER || t == DECIMAL_DIGIT_NUMBER
    }

    /** Character.isLowerCase: Ll or Other_Lowercase. */
    fun isLowerCase(cp: Int): Boolean = packed(cp) and LOWER_FLAG != 0

    /** Character.digit(cp, radix). */
    fun digit(cp: Int, radix: Int): Int {
        if (radix < 2 || radix > 36) return -1
        val v = when {
            cp in 0x30..0x39 -> cp - 0x30
            cp in 0x61..0x7A -> cp - 0x61 + 10
            cp in 0x41..0x5A -> cp - 0x41 + 10
            cp in 0xFF21..0xFF3A -> cp - 0xFF21 + 10
            cp in 0xFF41..0xFF5A -> cp - 0xFF41 + 10
            type(cp) == DECIMAL_DIGIT_NUMBER -> cp - zeroAtOrBelow(cp)
            else -> return -1
        }
        return if (v < radix) v else -1
    }

    private fun zeroAtOrBelow(cp: Int): Int {
        val z = UnicodeTables.DIGIT_ZEROS
        var lo = 0
        var hi = z.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (z[mid] <= cp) lo = mid else hi = mid - 1
        }
        return z[lo]
    }

    /** Character.toLowerCase(cp). */
    fun toLowerCase(cp: Int): Int {
        val runs = UnicodeTables.LOWER_RUNS
        var lo = 0
        var hi = runs.size / 4 - 1
        if (hi < 0 || cp < runs[0]) return cp
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (runs[mid * 4] <= cp) lo = mid else hi = mid - 1
        }
        val first = runs[lo * 4]
        val offset = cp - first
        val stride = runs[lo * 4 + 2]
        if (offset % stride != 0 || offset / stride >= runs[lo * 4 + 1]) return cp
        return cp + runs[lo * 4 + 3]
    }
}
