package libri.engine.text

import libri.engine.port.*

import libri.engine.util.IntList

/**
 * Where a line may end. Latin, Greek and Cyrillic text is handled here by a few plain rules (after spaces, after a
 * hyphen between letters, after a long dash, after a slash); anything else goes to the platform's line breaker, so no
 * Unicode tables ship.
 */
class BreakFinder {
    private var breaker: LineBreaker? = null

    /**
     * Finds the breaks in text[0, length). Adds to `at` each index a line may start at (so a break lies just
     * before it), rising, and to `kind` one of [ALLOWED] or [MUST] for each. The end of the text is not added.
     */
    fun find(text: CharArray, length: Int, at: IntList, kind: IntList) {
        var simple = true
        for (i in 0 until length) if (!isSimple(text[i])) { simple = false; break }
        if (simple) simpleBreaks(text, length, at, kind) else platformBreaks(text, length, at, kind)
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

    /** Chars the plain rules are right for: Latin, Greek and Cyrillic letters, digits, the usual marks, spaces. */
    private fun isSimple(c: Char): Boolean {
        val code = c.code
        return code < 0x0530 || (code in 0x1E00..0x1FFF) || (code in 0x2010..0x203A) || code == 0x20AC || code == 0x2122
    }

    companion object {
        const val ALLOWED = 1
        const val MUST = 2
    }
}
