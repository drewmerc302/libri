package libri.engine.text

import libri.engine.port.*

import libri.engine.util.IntList

/**
 * Where a line may end. A few plain rules (after spaces, after a zero-width space, after a hyphen between letters,
 * after a long dash, after a slash between letters) set every paragraph but those of the scripts written without spaces
 * between words: a paragraph holding Chinese, Japanese, Korean, Thai, Lao, Khmer, Burmese or Tibetan goes to the
 * platform's line breaker, whose rules and dictionaries those need. So no Unicode tables ship, and one odd character
 * (a ligature, a numero sign, an arrow) does not set its paragraph by other rules than its neighbors.
 */
class BreakFinder {
    private var breaker: LineBreaker? = null

    /**
     * Finds the breaks in text[0, length). Adds to `at` each index a line may start at (so a break lies just
     * before it), rising, and to `kind` one of [ALLOWED] or [MUST] for each. The end of the text is not added.
     */
    fun find(text: CharArray, length: Int, at: IntList, kind: IntList) {
        var plain = true
        for (i in 0 until length) if (text[i] >= '\u0E00' && needsPlatform(text[i])) { plain = false; break }
        if (plain) simpleBreaks(text, length, at, kind) else platformBreaks(text, length, at, kind)
    }

    private fun simpleBreaks(text: CharArray, length: Int, at: IntList, kind: IntList) {
        var i = 0
        while (i < length) {
            val c = text[i]
            when {
                c == '\n' -> { if (i + 1 < length) { at.add(i + 1); kind.add(MUST) } }
                c == ' ' -> {
                    var j = i + 1
                    while (j < length && text[j] == ' ') j++
                    if (j < length && text[j] != '\n') { at.add(j); kind.add(ALLOWED) }
                    i = j - 1
                }
                // A zero-width space is a book's own mark that a line may break there (in a long address, say).
                c == ZERO_WIDTH_SPACE -> if (i + 1 < length && text[i + 1] > ' ') { at.add(i + 1); kind.add(ALLOWED) }
                (c == '-' || c == '‐') && i > 0 && i + 1 < length && text[i - 1].isLetter() && text[i + 1].isLetter() -> { at.add(i + 1); kind.add(ALLOWED) }
                c == '—' || c == '–' -> if (i + 1 < length && text[i + 1] > ' ' && !isClosing(text[i + 1])) { at.add(i + 1); kind.add(ALLOWED) }
                c == '/' && i > 0 && i + 1 < length && text[i + 1].isLetter() && text[i - 1].isLetter() -> { at.add(i + 1); kind.add(ALLOWED) }
            }
            i++
        }
    }

    private fun platformBreaks(text: CharArray, length: Int, at: IntList, kind: IntList) {
        val it = breaker ?: LineBreaker().also { breaker = it }
        it.breaks(text, length) { b ->
            // Not after a soft hyphen: the paragraph draws a hyphen only at its own hyphenation points.
            if (text[b - 1] != '­') {
                at.add(b)
                kind.add(if (text[b - 1] == '\n') MUST else ALLOWED)
            }
        }
    }

    private fun isClosing(c: Char): Boolean = c == ',' || c == '.' || c == ';' || c == ':' || c == '!' || c == '?' || c == ')' || c == '”' || c == '’' || c == '"' || c == '\''

    /**
     * Chars of the scripts the plain rules are wrong for, written without spaces between words: Thai, Lao, Tibetan,
     * Burmese, Khmer, and Chinese, Japanese and Korean with their punctuation and full-width forms (a high surrogate of
     * planes 2 and 3 stands for the ideographs there).
     */
    private fun needsPlatform(c: Char): Boolean {
        val code = c.code
        return code in 0x0E00..0x0FFF || code in 0x1000..0x109F || code in 0x1100..0x11FF || code in 0x1780..0x17FF ||
            code in 0x19E0..0x19FF || code in 0x2E80..0x9FFF || code in 0xA960..0xA97F || code in 0xA9E0..0xA9FF ||
            code in 0xAA60..0xAA7F || code in 0xAC00..0xD7FF || code in 0xD840..0xD8BF || code in 0xF900..0xFAFF ||
            code in 0xFE30..0xFE4F || code in 0xFF00..0xFFEF
    }

    companion object {
        const val ALLOWED = 1
        const val MUST = 2
        private const val ZERO_WIDTH_SPACE = '\u200B'
    }
}
