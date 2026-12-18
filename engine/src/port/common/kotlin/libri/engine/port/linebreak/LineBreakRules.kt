package libri.engine.port.linebreak

/**
 * Line breaking as ICU does it (BreakIterator.getLineInstance): UAX #14 with ICU's default tailoring, run as ICU runs it.
 * ICU compiles its rules (line.txt) into a character category table and a state machine; [LineBreakTables] holds both,
 * generated from ICU4J by GenUnicode, so every pair of characters is classified and every rule applied exactly as in
 * ICU (this is the loop of RuleBasedBreakIterator.handleNext, minus the dictionaries).
 *
 * Dictionary scripts: for Thai, Lao, Khmer and Myanmar ICU runs a word dictionary (or an LSTM model) over each run of such
 * characters and breaks inside words' boundaries. That data is large and is not ported: a run of those characters is not
 * broken inside here, only at the breaks the rules give (around spaces, punctuation and other scripts). So for those
 * scripts this finds a subset of ICU's breaks, never one ICU would not find; every other script matches ICU's.
 */
internal object LineBreakRules {
    private const val ROW = LineBreakTables.ROW_LENGTH
    private const val NEXT_STATES = 3
    private const val ACCEPTING_UNCONDITIONAL = 1
    private const val START_STATE = 1

    private val table = LineBreakTables.STATE_TABLE
    private val ranges = LineBreakTables.CATEGORY_RANGES

    /** Category of each BMP char, expanded once from the ranges (64 KB). */
    private val bmp: ByteArray = ByteArray(0x10000).also { t ->
        for (r in ranges.indices) {
            val from = ranges[r] ushr 8
            if (from >= 0x10000) break
            val to = if (r + 1 < ranges.size) minOf(0x10000, ranges[r + 1] ushr 8) else 0x10000
            t.fill((ranges[r] and 255).toByte(), from, to)
        }
    }

    internal fun category(cp: Int): Int {
        if (cp < 0x10000) return bmp[cp].toInt()
        var lo = 0
        var hi = ranges.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if ((ranges[mid] ushr 8) <= cp) lo = mid else hi = mid - 1
        }
        return ranges[lo] and 255
    }

    /** The code point at i: a surrogate pair is one, a lone surrogate is itself. */
    private fun codePointAt(text: CharArray, i: Int, length: Int): Int {
        val c = text[i].code
        if (c in 0xD800..0xDBFF && i + 1 < length) {
            val d = text[i + 1].code
            if (d in 0xDC00..0xDFFF) return ((c - 0xD800) shl 10) + (d - 0xDC00) + 0x10000
        }
        return c
    }

    /** The end of the line segment that starts at `from` (< length), RuleBasedBreakIterator.handleNext. */
    private fun next(text: CharArray, length: Int, from: Int, lookahead: IntArray): Int {
        var pos = from
        var c = codePointAt(text, pos, length)
        val firstWidth = if (c >= 0x10000) 2 else 1
        var state = START_STATE
        var row = state * ROW
        var category = 3
        var atEnd = false
        var result = from
        while (state != 0) {
            if (c < 0) {
                // Past the end: run the machine once more on the end-of-text category (1), then stop.
                if (atEnd) break
                atEnd = true
                category = 1
            } else {
                category = category(c)
                pos += if (c >= 0x10000) 2 else 1
                c = if (pos < length) codePointAt(text, pos, length) else -1
            }
            state = table[row + NEXT_STATES + category]
            row = state * ROW
            val accepting = table[row]
            if (accepting == ACCEPTING_UNCONDITIONAL) {
                result = pos
            } else if (accepting > ACCEPTING_UNCONDITIONAL) {
                // A look-ahead rule completed: its break is where the rule marked it.
                val matched = lookahead[accepting]
                if (matched >= 0) return matched
            }
            val rule = table[row + 1]
            if (rule != 0) lookahead[rule] = pos
        }
        // The rules always match at least one character; if not, move one code point.
        if (result == from) result = from + firstWidth
        return result
    }

    /** Calls `found` with each index in 1 until `length` where a line may start, rising. */
    fun breaks(text: CharArray, length: Int, found: (Int) -> Unit) {
        if (length <= 1) return
        val lookahead = IntArray(LineBreakTables.LOOKAHEAD_SLOTS)
        var pos = 0
        while (pos < length) {
            val b = next(text, length, pos, lookahead)
            if (b >= length) break
            found(b)
            pos = b
        }
    }
}
